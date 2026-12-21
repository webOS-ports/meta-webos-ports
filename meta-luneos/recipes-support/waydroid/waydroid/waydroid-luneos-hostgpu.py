#!/usr/bin/env python3
"""Let a Waydroid HALIUM vendor image draw with a newer host's GPU driver.

    waydroid-luneos-hostgpu setup     (container stopped, before its config)
    waydroid-luneos-hostgpu teardown

A HALIUM vendor image runs Android on the host's own graphics blobs: Waydroid
binds the host's /vendor into the container as /vendor_extra and its EGL
directory over the image's. That works while the host vendor is as old as the
image's Android or older, and stops working on a host whose vendor is newer,
such as an Android 16 vendor under Waydroid's Android 13. Such a vendor has no
VNDK any more: it ships its own libbase, libhidlbase, libc++ and the rest in
/vendor/lib64. The container's vendor linker namespace searches /vendor_extra
before the VNDK, so the image's own services load those newer copies and die,
and the GPU driver, given Android 13's copies instead, misses symbols.

So the container gets a prepared view of the host's /vendor in place of the
real one: a read-only overlay whose top layer

  - hides every host library whose name the container already has (a VNDK or
    LLNDK library, or one the vendor image ships), so the image's services
    resolve them as they would on any other host; and
  - holds the GPU driver's dependency tree (the EGL, Vulkan and gralloc mapper
    libraries and everything they load from /vendor) with each of those
    clashing dependencies given a private name of the same length, rewritten
    in DT_NEEDED, DT_SONAME and the verneed entries. The driver keeps exactly
    the libraries it was built against.

The patched gralloc mapper goes into Waydroid's vendor overlay, with a VINTF
fragment: the driver asks for the mapper through its own libhidlbase, which
only searches /vendor and needs the mapper declared. The host's media profiles
are hidden as well, as Android 13 reads vendor_extra/etc first and aborts on a
newer file. A 64-bit-only host gets the image's 32-bit ANGLE under its EGL
name, so 32-bit processes still have GLES (in software). An image as new as
the host's vendor needs no view, but it gets that ANGLE all the same.

Everything is built from the host's files on the device: nothing of the host's
is shipped. A key over the host vendor build and the images says when it has
to be done again. Exit status 0 when the view is in place or not wanted, 1 on
an error.
"""
import argparse
import configparser
import hashlib
import json
import os
import re
import shutil
import stat
import struct
import subprocess
import sys

VERSION = 2
HOST = "/vendor"
WORK = "/var/lib/waydroid"
LAYER = WORK + "/host-vendor.d"
VIEW = WORK + "/host-vendor"
STATE = WORK + "/host-vendor.json"
OVERLAY = WORK + "/overlay"
MAPPER_RE = re.compile(r"^android\.hardware\.graphics\.mapper@(\d+\.\d+)-impl.*\.so$")

DT_NULL, DT_NEEDED, DT_STRTAB, DT_STRSZ, DT_SONAME = 0, 1, 5, 10, 14
DT_VERNEED, DT_VERNEEDNUM = 0x6ffffffe, 0x6fffffff
PT_LOAD, PT_DYNAMIC = 1, 2


class Error(Exception):
    """Something that keeps the host vendor view from being set up."""


def log(msg):
    print("waydroid-hostgpu: " + msg, flush=True)


# ------------------------------------------------------------------ ELF


class Elf:
    """The dynamic-section strings of a little-endian ELF64 file."""

    def __init__(self, path):
        self.path = path
        with open(path, "rb") as f:
            self.data = bytearray(f.read())
        d = self.data
        if d[:4] != b"\x7fELF" or d[4] != 2 or d[5] != 1:
            raise Error("%s: not a little-endian ELF64 file" % path)
        phoff, = struct.unpack_from("<Q", d, 0x20)
        phentsize, phnum = struct.unpack_from("<HH", d, 0x36)
        self.loads, dyn = [], None
        for i in range(phnum):
            p_type, _, p_offset, p_vaddr, _, p_filesz, _, _ = struct.unpack_from(
                "<IIQQQQQQ", d, phoff + i * phentsize)
            if p_type == PT_LOAD:
                self.loads.append((p_vaddr, p_offset, p_filesz))
            elif p_type == PT_DYNAMIC:
                dyn = (p_offset, p_filesz)
        if dyn is None:
            raise Error("%s: no dynamic section" % path)
        self.entries = []
        for pos in range(dyn[0], dyn[0] + dyn[1], 16):
            tag, val = struct.unpack_from("<qQ", d, pos)
            if tag == DT_NULL:
                break
            self.entries.append((tag, val))
        tags = dict(self.entries)
        if DT_STRTAB not in tags or DT_STRSZ not in tags:
            raise Error("%s: no dynamic string table" % path)
        self.strtab = self.offset(tags[DT_STRTAB])
        self.strsz = tags[DT_STRSZ]
        self.verneed = []
        if DT_VERNEED in tags:
            pos = self.offset(tags[DT_VERNEED])
            for _ in range(tags.get(DT_VERNEEDNUM, 0)):
                _, _, vn_file, _, vn_next = struct.unpack_from("<HHIII", d, pos)
                self.verneed.append(vn_file)
                if not vn_next:
                    break
                pos += vn_next

    def offset(self, vaddr):
        for v, o, size in self.loads:
            if v <= vaddr < v + size:
                return o + vaddr - v
        raise Error("%s: address 0x%x is in no loaded segment" % (self.path, vaddr))

    def string(self, off):
        if off >= self.strsz:
            raise Error("%s: string offset %d out of range" % (self.path, off))
        start = self.strtab + off
        return self.data[start:self.data.index(b"\0", start)].decode()

    def needed(self):
        return [self.string(v) for t, v in self.entries if t == DT_NEEDED]

    def rename(self, mapping):
        """Rewrite every library name the loader reads; return those changed."""
        refs = {v for t, v in self.entries if t in (DT_NEEDED, DT_SONAME)}
        refs.update(self.verneed)
        changed = []
        for off in sorted(refs):
            old = self.string(off)
            if old not in mapping:
                continue
            start = self.strtab + off
            # A name that starts inside a longer string shares its bytes with
            # it; rewriting it would change that string too.
            if off and self.data[start - 1] != 0:
                raise Error("%s: %s shares its bytes with another string"
                            % (self.path, old))
            new = mapping[old].encode()
            self.data[start:start + len(new)] = new
            changed.append(old)
        return changed


# ------------------------------------------------------------- the images


def debugfs(image, request):
    r = subprocess.run(["debugfs", "-R", request, image], stdout=subprocess.PIPE,
                       stderr=subprocess.DEVNULL, check=False)
    return r.stdout.decode("utf-8", "replace")


def image_list(image, path):
    """Names in a directory of an ext4 image: {name: is_regular_file}."""
    names = {}
    for line in debugfs(image, "ls -p " + path).splitlines():
        f = line.split("/")
        # /inode/mode/uid/gid/name/size/
        if len(f) >= 7 and f[5] not in (".", ".."):
            names[f[5]] = f[2].startswith("10")
    return names


def image_read(image, path):
    return debugfs(image, "cat " + path)


def container_names(system_img, vendor_img):
    """What the container has of its own.

    Returns every library name it has (VNDK, LLNDK, the vendor image's own),
    the LLNDK alone - what the system shares with the vendor's EGL namespace -
    and the names in the vendor image's lib64/hw.
    """
    names, llndk = set(), set()
    etc = "/system/apex/com.android.vndk.current/etc"
    lists = [n for n in image_list(system_img, etc)
             if re.match(r"^(llndk|vndkcore|vndksp|vndkprivate|vndkproduct)"
                         r"\.libraries\..*\.txt$", n)]
    if not any(n.startswith("vndkcore.") for n in lists) or \
            not any(n.startswith("llndk.") for n in lists):
        raise Error("no VNDK library lists in %s%s" % (system_img, etc))
    for n in lists:
        listed = {l.strip() for l in image_read(system_img, etc + "/" + n).splitlines()
                  if l.strip()}
        names |= listed
        if n.startswith("llndk."):
            llndk |= listed
    lib64 = image_list(vendor_img, "/lib64")
    if not lib64:
        raise Error("no /lib64 in %s" % vendor_img)
    names.update(n for n, regular in lib64.items() if regular)
    hw = {n for n, regular in image_list(vendor_img, "/lib64/hw").items() if regular}
    return names, llndk, hw


# ----------------------------------------------------------------- host


def getprop(name):
    try:
        r = subprocess.run(["getprop", name], stdout=subprocess.PIPE,
                           stderr=subprocess.DEVNULL, check=False)
    except OSError:
        return ""
    return r.stdout.decode("utf-8", "replace").strip()


def gpu_roots(host):
    """The libraries Android opens by name for EGL, Vulkan and the mapper."""
    roots = []
    egl = os.path.join(host, "lib64/egl")
    roots += [os.path.join(egl, n) for n in sorted(os.listdir(egl)) if n.endswith(".so")]
    hw = os.path.join(host, "lib64/hw")
    if os.path.isdir(hw):
        roots += [os.path.join(hw, n) for n in sorted(os.listdir(hw))
                  if MAPPER_RE.match(n) or re.match(r"^vulkan\..+\.so$", n)]
    return [r for r in roots if os.path.isfile(r)]


def closure(host, roots, foreign):
    """Every host library the roots load, by name: {name: path}."""
    dirs = [os.path.join(host, d) for d in ("lib64/egl", "lib64/hw", "lib64")]
    found = {}
    queue = [(os.path.basename(r), r) for r in roots]
    while queue:
        name, path = queue.pop()
        if name in found:
            continue
        found[name] = path
        for dep in Elf(path).needed():
            if dep in found or dep in foreign:
                continue
            for d in dirs:
                p = os.path.join(d, dep)
                if os.path.isfile(p):
                    queue.append((dep, p))
                    break
    return found


def private_name(name):
    """A name of the same length that no Android or host library has."""
    if name.startswith("android."):
        return "hostvnd." + name[8:]
    if name.startswith("lib"):
        return "lhv" + name[3:]
    raise Error("no private name for %s" % name)


# ---------------------------------------------------------------- build


def whiteout(path):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    os.mknod(path, stat.S_IFCHR | 0o600, os.makedev(0, 0))


def build(host, layer, overlay_new, names, llndk, image_hw):
    """Write the layer, and the files for Waydroid's overlay, from scratch."""
    roots = gpu_roots(host)
    if not any(r.startswith(os.path.join(host, "lib64/egl/")) for r in roots):
        raise Error("no EGL libraries in %s/lib64/egl" % host)
    # The LLNDK is the container's: its system shares it with the EGL namespace.
    libs = closure(host, roots, llndk)
    host_lib64 = os.listdir(os.path.join(host, "lib64"))
    clash = sorted(n for n in libs if n in names)
    mapping = {n: private_name(n) for n in clash}
    taken = set(host_lib64) | names
    bad = [m for m in mapping.values() if m in taken]
    if bad or len(set(mapping.values())) != len(mapping):
        raise Error("private names clash: %s" % " ".join(bad))

    mappers = []
    for name, path in sorted(libs.items()):
        elf = Elf(path)
        changed = elf.rename(mapping)
        rel = os.path.relpath(os.path.dirname(path), host)
        if MAPPER_RE.match(name) and rel == "lib64/hw":
            # Moved, changed or not: see the module docstring.
            dest = os.path.join(overlay_new, "vendor/lib64/hw", name)
            mappers.append(name)
        elif changed or name in mapping:
            dest = os.path.join(layer, rel, mapping.get(name, name))
        else:
            continue
        os.makedirs(os.path.dirname(dest), exist_ok=True)
        with open(dest, "wb") as f:
            f.write(elf.data)
        os.chmod(dest, 0o644)

    hidden = 0
    for n in host_lib64:
        p = os.path.join(host, "lib64", n)
        if n in names and not os.path.isdir(p):
            whiteout(os.path.join(layer, "lib64", n))
            hidden += 1
    hw = os.path.join(host, "lib64/hw")
    for n in sorted(os.listdir(hw)) if os.path.isdir(hw) else []:
        if (n in image_hw or n in mappers) and os.path.isfile(os.path.join(hw, n)):
            whiteout(os.path.join(layer, "lib64/hw", n))
            hidden += 1
    etc = os.path.join(host, "etc")
    for n in sorted(os.listdir(etc)) if os.path.isdir(etc) else []:
        if re.match(r"^media_profiles.*\.xml$", n):
            whiteout(os.path.join(layer, "etc", n))
            hidden += 1

    for name in mappers:
        version = MAPPER_RE.match(name).group(1)
        frag = os.path.join(overlay_new, "vendor/etc/vintf/manifest",
                            "luneos-host-mapper@%s.xml" % version)
        os.makedirs(os.path.dirname(frag), exist_ok=True)
        with open(frag, "w") as f:
            f.write('<manifest version="1.0" type="device">\n'
                    '    <hal format="hidl">\n'
                    '        <name>android.hardware.graphics.mapper</name>\n'
                    '        <transport arch="32+64">passthrough</transport>\n'
                    '        <version>%s</version>\n'
                    '        <interface>\n'
                    '            <name>IMapper</name>\n'
                    '            <instance>default</instance>\n'
                    '        </interface>\n'
                    '    </hal>\n'
                    '</manifest>\n' % version)
    log("%d host libraries for the GPU, %d renamed, %d host files hidden, mapper %s"
        % (len(libs), len(mapping), hidden, " ".join(mappers) or "none"))
    return mappers


def angle_for_32bit(overlay_new, system_img, vendor_img, egl, vulkan):
    """32-bit GLES for a host with no 32-bit driver: the image's ANGLE.

    An Android 13 vendor image has ANGLE in its own lib/egl. Android 17 keeps
    it in the system image's /system/lib instead, where the EGL loader, which
    looks in the vendor's lib/egl, does not find it: those copies go into the
    vendor overlay's lib, which the vendor's EGL namespace searches, and the
    links in lib/egl point there. Their dependencies are all LLNDK.
    """
    if not egl:
        return
    gles = ("EGL", "GLESv1_CM", "GLESv2")
    lib_egl = image_list(vendor_img, "/lib/egl")
    lib_hw = image_list(vendor_img, "/lib/hw")
    links = {}
    if all("lib%s_angle.so" % g in lib_egl for g in gles):
        for g in gles:
            links["vendor/lib/egl/lib%s_%s.so" % (g, egl)] = "lib%s_angle.so" % g
    elif all(image_list(system_img, "/system/lib").get("lib%s_angle.so" % g) for g in gles):
        os.makedirs(os.path.join(overlay_new, "vendor/lib"), exist_ok=True)
        for g in gles:
            name = "lib%s_angle.so" % g
            dest = os.path.join(overlay_new, "vendor/lib", name)
            debugfs(system_img, "dump /system/lib/%s %s" % (name, dest))
            if not os.path.isfile(dest) or os.path.getsize(dest) == 0:
                raise Error("could not copy %s out of %s" % (name, system_img))
            os.chmod(dest, 0o644)
            links["vendor/lib/egl/lib%s_%s.so" % (g, egl)] = "../" + name
    if vulkan and "vulkan.pastel.so" in lib_hw:
        links["vendor/lib/hw/vulkan.%s.so" % vulkan] = "vulkan.pastel.so"
    for rel, target in links.items():
        p = os.path.join(overlay_new, rel)
        os.makedirs(os.path.dirname(p), exist_ok=True)
        os.symlink(target, p)
    if links:
        log("32-bit processes get the image's ANGLE as %s" % egl)


# ------------------------------------------------------------ the state


def file_key(path):
    st = os.stat(path)
    return "%s:%d:%d" % (path, st.st_size, int(st.st_mtime))


def mounted(path):
    return os.path.ismount(path)


def run(*cmd):
    r = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, check=False)
    if r.returncode:
        raise Error("%s: %s" % (" ".join(cmd), r.stdout.decode("utf-8", "replace").strip()))


def load_state(path):
    try:
        with open(path) as f:
            return json.load(f)
    except (OSError, ValueError):
        return {}


def save_state(path, state):
    tmp = path + ".tmp"
    with open(tmp, "w") as f:
        json.dump(state, f, indent=1)
    os.replace(tmp, path)


def ours(overlay):
    """Overlay files that can only have come from here, state or no state."""
    found = []
    frag = os.path.join(overlay, "vendor/etc/vintf/manifest")
    if os.path.isdir(frag):
        found += [os.path.join("vendor/etc/vintf/manifest", n) for n in os.listdir(frag)
                  if re.match(r"^luneos-host-mapper@.*\.xml$", n)]
    for d in ("vendor/lib/egl", "vendor/lib/hw"):
        full = os.path.join(overlay, d)
        if not os.path.isdir(full):
            continue
        for n in os.listdir(full):
            p = os.path.join(full, n)
            if os.path.islink(p) and re.match(r"^(\.\./)?(lib(EGL|GLESv1_CM|GLESv2)_angle"
                                              r"|vulkan\.pastel)\.so$", os.readlink(p)):
                found.append(os.path.join(d, n))
    # The copies the links above point at, when the image keeps ANGLE in
    # /system/lib: nothing else puts an ANGLE library into the vendor's lib.
    lib = os.path.join(overlay, "vendor/lib")
    for n in os.listdir(lib) if os.path.isdir(lib) else []:
        if re.match(r"^lib(EGL|GLESv1_CM|GLESv2)_angle\.so$", n) and \
                os.path.isfile(os.path.join(lib, n)):
            found.append(os.path.join("vendor/lib", n))
    hw = os.path.join(overlay, "vendor/lib64/hw")
    for n in os.listdir(hw) if os.path.isdir(hw) else []:
        p = os.path.join(hw, n)
        if MAPPER_RE.match(n) and os.path.isfile(p):
            try:
                needed = Elf(p).needed()
            except Error:
                continue
            if any(x.startswith(("lhv", "hostvnd.")) for x in needed):
                found.append(os.path.join("vendor/lib64/hw", n))
    return found


def remove_overlay_files(overlay, files):
    for rel in set(files) | set(ours(overlay)):
        p = os.path.join(overlay, rel)
        if os.path.islink(p) or os.path.isfile(p):
            os.unlink(p)


def list_files(root):
    """Files and symlinks under root (the 32-bit links dangle there)."""
    out = []
    for d, _, files in os.walk(root):
        out += [os.path.relpath(os.path.join(d, f), root) for f in files]
    return sorted(out)


def teardown(a):
    if mounted(a.view):
        run("umount", a.view)
    state = load_state(a.state)
    remove_overlay_files(a.overlay, state.get("overlay", []))
    for d in (a.layer, a.layer + ".new", a.layer + ".overlay"):
        if os.path.isdir(d):
            shutil.rmtree(d)
    if os.path.exists(a.state):
        os.unlink(a.state)


def setup(a):
    cfg = configparser.ConfigParser()
    cfg.read(os.path.join(a.work, "waydroid.cfg"))
    vendor_type = cfg.get("waydroid", "vendor_type", fallback="")
    if not vendor_type.startswith("HALIUM"):
        if os.path.exists(a.state) or mounted(a.view):
            teardown(a)
            log("vendor type %s: host vendor view taken away" % (vendor_type or "unset"))
        return 0
    images = cfg.get("waydroid", "images_path", fallback=a.work + "/images")
    system_img = os.path.join(images, "system.img")
    vendor_img = os.path.join(images, "vendor.img")
    for p in (system_img, vendor_img):
        if not os.path.isfile(p):
            raise Error("%s is missing" % p)
    # An image as new as the host's vendor has no VNDK either and resolves the
    # host's libraries as the host does: it takes the real /vendor, with no
    # view. Its 32-bit processes still need GLES on a 64-bit-only host: the
    # image's ANGLE as below. Without it the BraX3 (Android 16 vendor, no
    # 32-bit EGL) ran Waydroid's Android 17 with a 32-bit zygote that aborted
    # at every start ("couldn't find an OpenGL ES implementation") and took
    # system_server down with it, every 30 s.
    image_sdk = re.search(r"^ro\.build\.version\.sdk=(\d+)$",
                          image_read(system_img, "/system/build.prop"), re.M)
    host_sdk = getprop("ro.vendor.build.version.sdk")
    view = not (image_sdk and host_sdk.isdigit() and
                int(image_sdk.group(1)) >= int(host_sdk))
    if os.path.isdir(os.path.join(a.host, "lib/egl")):
        if view:
            raise Error("the host has a 32-bit EGL; only 64-bit hosts are handled")
        if os.path.exists(a.state) or mounted(a.view):
            teardown(a)
            log("Android %s image on a %s vendor: host vendor view taken away"
                % (image_sdk.group(1), host_sdk))
        return 0
    egl, vulkan = getprop("ro.hardware.egl"), getprop("ro.hardware.vulkan")

    key = hashlib.sha256("\n".join([
        str(VERSION), "view" if view else "angle",
        getprop("ro.vendor.build.fingerprint"),
        file_key(system_img), file_key(vendor_img),
        file_key(os.path.join(a.host, "lib64/egl"))]).encode()).hexdigest()
    state = load_state(a.state)
    if state.get("key") != key or (view and not os.path.isdir(a.layer)):
        layer_new, overlay_new = a.layer + ".new", a.layer + ".overlay"
        for d in (layer_new, overlay_new):
            if os.path.isdir(d):
                shutil.rmtree(d)
            os.makedirs(d)
        if view:
            names, llndk, image_hw = container_names(system_img, vendor_img)
            build(a.host, layer_new, overlay_new, names, llndk, image_hw)
        angle_for_32bit(overlay_new, system_img, vendor_img, egl, vulkan)

        if mounted(a.view):
            run("umount", a.view)
            if not view:
                log("Android %s image on a %s vendor: host vendor view taken away"
                    % (image_sdk.group(1), host_sdk))
        remove_overlay_files(a.overlay, state.get("overlay", []))
        if os.path.isdir(a.layer):
            shutil.rmtree(a.layer)
        if view:
            os.rename(layer_new, a.layer)
        else:
            shutil.rmtree(layer_new)
        files = list_files(overlay_new)
        # Recorded before they are put in place, so that an interrupted run
        # still knows what to take away.
        save_state(a.state, {"key": None, "overlay": files})
        for rel in files:
            src, dest = os.path.join(overlay_new, rel), os.path.join(a.overlay, rel)
            os.makedirs(os.path.dirname(dest), exist_ok=True)
            if os.path.lexists(dest):
                os.unlink(dest)
            os.rename(src, dest)
        shutil.rmtree(overlay_new)
        save_state(a.state, {"key": key, "overlay": files})
    if view and not mounted(a.view):
        os.makedirs(a.view, exist_ok=True)
        run("mount", "-t", "overlay", "overlay", "-o",
            "ro,lowerdir=%s:%s" % (a.layer, a.host), a.view)
        log("host vendor view mounted on %s" % a.view)
    return 0


def main():
    p = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    p.add_argument("action", choices=("setup", "teardown"))
    p.add_argument("--host", default=HOST)
    p.add_argument("--work", default=WORK)
    a = p.parse_args()
    a.layer = os.path.join(a.work, os.path.basename(LAYER))
    a.view = os.path.join(a.work, os.path.basename(VIEW))
    a.state = os.path.join(a.work, os.path.basename(STATE))
    a.overlay = os.path.join(a.work, os.path.basename(OVERLAY))
    try:
        return setup(a) if a.action == "setup" else (teardown(a) or 0)
    except (Error, OSError) as e:
        log("no GPU for Android: %s" % e)
        return 1


if __name__ == "__main__":
    sys.exit(main())
