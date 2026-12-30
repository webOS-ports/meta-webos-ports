#!/bin/sh
# Prepare the host for the Waydroid container.
#
# Everything here is state that does not survive a reboot but is not Waydroid's
# own job to create. It runs before waydroid-container.service.
#
# Device specifics come from /etc/default/waydroid-luneos, which is optional; a
# machine that needs none of them ships no file and every step below no-ops.
set -u

CONF=/etc/default/waydroid-luneos
[ -r "$CONF" ] && . "$CONF"

WAYDROID_IMAGES_DIR="${WAYDROID_IMAGES_DIR:-}"
WAYDROID_HOST_HAL_LIBS="${WAYDROID_HOST_HAL_LIBS:-}"
WAYDROID_HOST_GPU="${WAYDROID_HOST_GPU:-}"
WAYDROID_VENDOR_TYPE="${WAYDROID_VENDOR_TYPE:-}"
# Remove the host (Halium) binder bind from the container, closing an app's
# direct path to the host's TEE HALs. Off unless a machine opts in, and only
# where graphics does not use it. See restrict_host_binder() below.
WAYDROID_DROP_HOST_BINDER="${WAYDROID_DROP_HOST_BINDER:-0}"
# How many apps Android keeps in memory while nobody uses them; empty leaves it
# to Android. See limit_cached_apps() below.
WAYDROID_MAX_CACHED_APPS="${WAYDROID_MAX_CACHED_APPS:-}"
# Real FBE (fscrypt) for the Android /data - off unless a machine opts in. See
# setup_fbe() below for what each of these does.
WAYDROID_FBE="${WAYDROID_FBE:-0}"
WAYDROID_FBE_POLICY_VERSION="${WAYDROID_FBE_POLICY_VERSION:-2}"
WAYDROID_FBE_MKFS_CONSERVATIVE="${WAYDROID_FBE_MKFS_CONSERVATIVE:-0}"
WAYDROID_FBE_SIZE_MB="${WAYDROID_FBE_SIZE_MB:-4096}"
WAYDROID_FBE_DATADIR="${WAYDROID_FBE_DATADIR:-/home/root/.local/share/waydroid/data}"
WAYDROID_FBE_IMAGE="${WAYDROID_FBE_IMAGE:-/var/lib/waydroid/luneos/data.img}"
# SELinux for the Android container - off unless a machine opts in. See
# setup_selinux() below. WAYDROID_SELINUX loads the image's policy on the host
# and gives the container selinuxfs; WAYDROID_SELINUX_ENFORCE additionally flips
# to enforcing after boot (waydroid-selinux-enforce.service).
#
# The policy is NOT device-specific in this recipe: by default setup_selinux
# reads /vendor/etc/selinux/precompiled_sepolicy straight out of the device's own
# Waydroid vendor.img (with debugfs, as serve_gnss reads hosthals.xml), so every
# device that opts in loads exactly the policy its image was built with. The one
# shared piece is the source - system/sepolicy's and vendor/extra/sepolicy's
# waydroid_enforcing.te in the lineage tree, compiled into every waydroid image
# (arm and arm64). WAYDROID_SELINUX_POLICY overrides with an explicit file, for a
# device whose deployed image predates the fragment (load a rebuilt policy until
# the image itself is rebuilt).
WAYDROID_SELINUX="${WAYDROID_SELINUX:-0}"
WAYDROID_SELINUX_ENFORCE="${WAYDROID_SELINUX_ENFORCE:-0}"
WAYDROID_SELINUX_POLICY="${WAYDROID_SELINUX_POLICY:-}"

# WAYDROID_MOUNT_PRIVATE=1 makes waydroid-mount-private.service strip shared mount
# propagation from the zygotes after boot_completed, so apps forked afterwards see
# a mountinfo with no peer-group ("master:") entries (an on-device detector flags
# the container's peer-group spread as an "original environment" anomaly). OFF by
# default; existing mounts are kept so /storage and media stay working.
WAYDROID_MOUNT_PRIVATE="${WAYDROID_MOUNT_PRIVATE:-0}"

# WAYDROID_HIDE_ROM_PROFILE=1 shadows build.prop in the system overlay so Android
# reports a production "user" build (not "userdebug") with release-keys and no
# ro.lineage.version - clearing an on-device profile detector's build-profile and
# custom-ROM signals. OFF by default. See hide_rom_profile(). A "user" build runs
# the VINTF build-consistency check that "userdebug" skips, so validate the first
# boot for the "internal problem" dialog; clearing the flag reverts it.
WAYDROID_HIDE_ROM_PROFILE="${WAYDROID_HIDE_ROM_PROFILE:-0}"

# WAYDROID_CPUSET pins the whole container to a CPU set (e.g. "6-7" or "0-3"),
# written into the generated LXC config as lxc.cgroup2.cpuset.cpus. Empty = off.
# Why: an on-device native-root probe times two back-to-back syscall loops
# (faccessat vs fchownat) and flags a large sorted-quantile gap as a "KernelSU
# timing anomaly". On a big.LITTLE SoC the gap is an artifact of the scheduler
# migrating the two loops onto different-speed clusters between them, not a real
# per-syscall cost; confining the container to ONE homogeneous cluster removes the
# migration and the gap (measured on bluejay/Tensor-G1: unpinned 0..9550 random,
# pinned to the big cluster 6-7 = 0..102, well under the ~7000 threshold). Pick a
# cluster that is homogeneous on the device - a mixed set (e.g. mid+big) re-opens
# the gap. The big cluster is fastest but has the fewest cores, so this is a
# per-device performance trade-off; OFF by default. See pin_cpuset().
WAYDROID_CPUSET="${WAYDROID_CPUSET:-}"

log() { echo "waydroid-prepare: $*"; }

# Wait for a path, bounded. Ordering alone is not enough: the Halium mounts this
# script depends on - binderfs and /vendor - are brought up by units that are
# not part of this service's transaction, so After= on them does nothing. Rather
# than name units that differ from port to port, wait for the thing itself.
WAIT_SECS="${WAYDROID_PREPARE_WAIT:-60}"
wait_for() {
    _p=$1
    [ -e "$_p" ] && return 0
    _n=0
    while [ "$_n" -lt "$WAIT_SECS" ]; do
        sleep 1
        _n=$((_n + 1))
        [ -e "$_p" ] && { log "waited ${_n}s for $_p"; return 0; }
    done
    return 1
}

# ---------------------------------------------------------------- binder nodes
#
# Does anything other than this script mount binderfs on this machine? On a
# Halium port mount-android.sh does, out of android-system.service, which is
# not part of this transaction - that is what the bounded wait below is for.
# A port with no Halium side has no such unit, and then nothing mounts it at
# all: the wait can only ever run out the clock. Measured on qemux86-64, this
# service spent 60.3s of a 63.4s userspace boot waiting for a mount nobody was
# going to make, and then failed - which is also why Waydroid could not start
# there, on a kernel that has CONFIG_ANDROID_BINDERFS and could run it fine.
binderfs_has_other_owner() {
    for _f in /usr/lib/systemd/system/android-system.service \
              /lib/systemd/system/android-system.service \
              /etc/systemd/system/dev-binderfs.mount \
              /run/systemd/system/dev-binderfs.mount \
              /usr/lib/systemd/system/dev-binderfs.mount \
              /lib/systemd/system/dev-binderfs.mount; do
        [ -e "$_f" ] && return 0
    done
    grep -qs '[[:space:]]/dev/binderfs[[:space:]]' /etc/fstab && return 0
    return 1
}

# Mount binderfs here. Deliberately the same shape as the block in
# mount-android.sh - both guard on the mount being absent, so a Halium host
# that runs both still ends up with exactly one binderfs, whichever got there
# first. A kernel without CONFIG_ANDROID_BINDERFS has to name the nodes in
# CONFIG_ANDROID_BINDER_DEVICES instead, and the caller reports that.
mount_binderfs() {
    mountpoint -q /dev/binderfs 2>/dev/null && return 0
    grep -qw binder /proc/filesystems 2>/dev/null || return 1
    mkdir -p /dev/binderfs || return 1
    mount -t binder binder /dev/binderfs 2>/dev/null || return 1
    log "mounted binderfs at /dev/binderfs"
}

# On a Halium host Waydroid will not share the host HAL's /dev/binder: it looks
# for anbox-binder, puddlejumper or bonder and raises when none exist. It never
# probes for them on that path, so something else has to create them.
#
# Where the kernel names them in CONFIG_ANDROID_BINDER_DEVICES they are already
# present and this is a no-op. Where the kernel has binderfs instead they can be
# allocated at runtime, which is what this does - no kernel change, but also no
# persistence, hence doing it on every boot.
alloc_binder_nodes() {
    have_all=1
    for n in anbox-binder anbox-hwbinder anbox-vndbinder; do
        [ -e "/dev/$n" ] || have_all=0
    done
    [ "$have_all" = 1 ] && { log "binder nodes already present"; return 0; }

    # Wait only where there is something to wait for. Where the wait does run
    # and still times out, fall through to mounting it here rather than giving
    # up: a Halium host whose android-system.service failed is exactly the case
    # that used to cost 60s and then leave Waydroid unable to start.
    if binderfs_has_other_owner; then
        wait_for /dev/binderfs/binder-control ||
            log "binderfs did not appear after ${WAIT_SECS}s, mounting it here"
    fi
    mount_binderfs

    [ -e /dev/binderfs/binder-control ] || {
        log "no binder nodes and no binderfs: the kernel needs CONFIG_ANDROID_BINDERFS, or must name the nodes in CONFIG_ANDROID_BINDER_DEVICES"
        return 1
    }

    python3 - <<'PY' || return 1
import ctypes, fcntl, os, struct, sys

# sizeof(struct binderfs_device). The original binderfs ABI declared major and
# minor as __u8, giving 258; they became __u32 later, giving 264. Waydroid
# hardcodes 264, which is why its own allocator returns EINVAL on a kernel
# carrying the older definition. Try both rather than guessing.
NAME = 256
def ioc(size):
    return (3 << 30) | (size << 16) | (98 << 8) | 1

nodes = ("anbox-binder", "anbox-hwbinder", "anbox-vndbinder")
with open("/dev/binderfs/binder-control", "rb") as f:
    for size, fmt in ((NAME + 2, "256sBB"), (NAME + 8, "256sII")):
        try:
            for n in nodes:
                if os.path.exists("/dev/binderfs/" + n):
                    continue
                fcntl.ioctl(f.fileno(), ioc(size), struct.pack(fmt, n.encode(), 0, 0))
            break
        except OSError as e:
            if size == NAME + 8:
                print("binderfs allocation failed:", e, file=sys.stderr)
                raise SystemExit(1)
PY

    for n in anbox-binder anbox-hwbinder anbox-vndbinder; do
        [ -e "/dev/binderfs/$n" ] || { log "binderfs did not create $n"; return 1; }
        chmod 666 "/dev/binderfs/$n"
        ln -sfn "/dev/binderfs/$n" "/dev/$n"
    done
    log "allocated binder nodes via binderfs"
}

# ----------------------------------------------------------------- image store
#
# Waydroid treats /etc/waydroid-extra/images as pre-installed and skips the OTA
# channel when it finds images there. On a machine whose rootfs has no room for
# them - mindphone's is a 2.4G loop image - the images live on userdata and the
# directory is bind mounted over the path Waydroid looks at.
# The bind exists to put the images somewhere with room for them, not to make
# Waydroid believe they were pre-installed. It mounts over
# /var/lib/waydroid/images - the path Waydroid downloads into - rather than
# /etc/waydroid-extra/images, which is one of its preinstalled_images_paths:
# choosing that one makes setup_config set system_ota and vendor_ota to "None"
# and the machine never sees an image update again. On the path below the
# bytes still land on the roomy filesystem, and the OTA channel still applies.
WAYDROID_IMAGES_TARGET=${WAYDROID_IMAGES_TARGET:-/var/lib/waydroid/images}

bind_images() {
    [ -n "$WAYDROID_IMAGES_DIR" ] || return 0
    [ -d "$WAYDROID_IMAGES_DIR" ] || { log "WAYDROID_IMAGES_DIR $WAYDROID_IMAGES_DIR does not exist"; return 1; }
    mkdir -p "$WAYDROID_IMAGES_TARGET"
    mountpoint -q "$WAYDROID_IMAGES_TARGET" && { log "image store already mounted"; return 0; }
    mount --bind "$WAYDROID_IMAGES_DIR" "$WAYDROID_IMAGES_TARGET" || return 1
    log "bind mounted $WAYDROID_IMAGES_DIR over $WAYDROID_IMAGES_TARGET"
}

# -------------------------------------------------------------- host HAL libs
#
# Waydroid bind mounts the host's /vendor/lib/egl into the container but not
# /vendor/lib/hw, and some GPU stacks need both: MTK's PowerVR libEGL_mtk.so
# dlopens /vendor/lib/hw/gralloc.rogue.so, and without it SurfaceFlinger fails
# eglInitialize and crash-loops, so Android never reaches sys.boot_completed.
#
# /var/lib/waydroid/overlay/vendor is Waydroid's own lower layer over the vendor
# image, so dropping the host's copy there is the supported way to add it.
# Listed per machine rather than copied wholesale: shadowing a module the vendor
# image supplies correctly would break a working device.
copy_host_hal_libs() {
    [ -n "$WAYDROID_HOST_HAL_LIBS" ] || return 0
    wait_for /vendor/lib/hw || { log "/vendor/lib/hw absent after ${WAIT_SECS}s"; return 1; }
    dest=/var/lib/waydroid/overlay/vendor/lib/hw
    mkdir -p "$dest"
    for lib in $WAYDROID_HOST_HAL_LIBS; do
        src="/vendor/lib/hw/$lib"
        [ -f "$src" ] || { log "host HAL $lib not present, skipping"; continue; }
        [ -f "$dest/$lib" ] && continue
        cp "$src" "$dest/$lib" && log "bridged host HAL $lib into the vendor overlay"
    done
}

# ---------------------------------------------------- NetworkStats bpf fix
#
# LuneOS hardening sets kernel.unprivileged_bpf_disabled=1, and this LineageOS
# image's system_server and netd use unprivileged BPF (no CAP_BPF - adding bpf
# to the container's lxc.cap.keep does not help, the image never asks for the
# capability), so every bpf() on the network stats maps returns EPERM and the
# IBpfMap handles come back null. That is only a logged am_wtf until an app is
# uninstalled: NetworkStatsService.deleteKernelTagData then calls forEach on a
# null map, the NPE is uncaught, and system_server restarts - taking every
# running Android app down with it, and often leaving waydroidplatform
# unregistered so the next launch wedges. Relaxing the sysctl would be a
# host-wide security downgrade, so instead we shadow one framework jar through
# Waydroid's system overlay with a build whose deleteKernelTagData returns early
# when the map is null. The com.android.tethering APEX is flattened and
# unverified on this image, so the jar is swapped with no repack or resign.
#
# Gated on the jar the image itself carries, not on which image it is. The
# shipped jar is that build's own dex with one method changed, and shadowing a
# different build could stop system_server booting. So every patched jar is
# filed under the sha256 of the original it replaces, and the original is read
# straight out of system.img with debugfs, without mounting anything.
#
# One jar can cover several images: the GAPPS image of the same day carries a
# service-connectivity.jar identical to the VANILLA one (both 4cdd8de6... on
# arm64, 20260927), so the microG and Google choices get the fix as well. An
# image whose jar matches none of them - a newer OTA, or images the user brought
# - runs unpatched, and a shadow left over from the previous image is removed,
# since it would no longer match what is under it.
#
# The same is done for org.lineageos.platform.jar, whose WayDroidService
# forwards Android's notifications to the host. It read their title and text
# with Bundle.getString(), which gives "" for styled text, as many apps send,
# so those notifications arrived with no text; and it forwarded group
# summaries, which repeat their children and arrived as the bare app name.
# Its fix reads both as CharSequence, falls back to the big text, and skips
# group summaries.

# shadow_jar <fix dir> <jar in system.img> <what the fix does> <what goes
# wrong without it>
#
# The Android 17 images are built from a source that has these fixes (the
# base-patches-37 set of android_vendor_waydroid), so nothing is shadowed in an
# image of SDK 37 or newer; a shadow left from an older image is taken away.
image_sdk() {
    cfg=/var/lib/waydroid/waydroid.cfg
    [ -f "$cfg" ] || return 0
    img=$(sed -n 's/^images_path[[:space:]]*=[[:space:]]*//p' "$cfg")/system.img
    [ -e "$img" ] || return 0
    debugfs -R "cat /system/build.prop" "$img" 2>/dev/null |
        sed -n 's/^ro\.build\.version\.sdk=//p' | head -n 1
}

image_has_fixes() {
    _sdk=$(image_sdk)
    case $_sdk in ''|*[!0-9]*) return 1 ;; esac
    [ "$_sdk" -ge 37 ]
}

# Only a shadow this script put there is taken away.
drop_shadow() {
    _dir=$1 _jar=$2 _what=$3
    target=/var/lib/waydroid/overlay$_jar
    [ -f "$target" ] || return 0
    cur=$(sha256sum "$target" | cut -d' ' -f1)
    for f in "$_dir"/*.jar; do
        [ -f "$f" ] || continue
        if [ "$(sha256sum "$f" | cut -d' ' -f1)" = "$cur" ]; then
            rm -f "$target"
            log "removed $_what: it does not match this image"
            break
        fi
    done
}

shadow_jar() {
    _dir=$1 _jar=$2 _what=$3 _without=$4
    [ -d "$_dir" ] || return 0
    cfg=/var/lib/waydroid/waydroid.cfg
    [ -f "$cfg" ] || return 0
    img=$(sed -n 's/^images_path[[:space:]]*=[[:space:]]*//p' "$cfg")/system.img
    target=/var/lib/waydroid/overlay$_jar

    if image_has_fixes; then
        drop_shadow "$_dir" "$_jar" "$_what"
        return 0
    fi

    orig=""
    [ -e "$img" ] &&
        orig=$(debugfs -R "cat $_jar" "$img" 2>/dev/null | sha256sum | cut -d' ' -f1)
    fix="$_dir/$orig.jar"
    if [ -z "$orig" ] || [ ! -f "$fix" ]; then
        drop_shadow "$_dir" "$_jar" "$_what"
        log "$_what does not fit this image's ${_jar##*/} (${orig:-unreadable}); $_without"
        return 0
    fi
    if [ -f "$target" ] && cmp -s "$fix" "$target"; then
        return 0
    fi
    mkdir -p "${target%/*}" || return 1
    cp "$fix" "$target" || return 1
    chmod 0644 "$target"
    log "shadowed ${_jar##*/} with $_what"
}

apply_netstats_fix() {
    shadow_jar /usr/share/waydroid-luneos/netstats-fix \
        /system/apex/com.android.tethering/javalib/service-connectivity.jar \
        "the NetworkStats bpf-null fix" "uninstalling an app will restart Android"
}

apply_notification_fix() {
    shadow_jar /usr/share/waydroid-luneos/notification-fix \
        /system/framework/org.lineageos.platform.jar \
        "the notification text fix" "styled notification text arrives empty"
}

# Opt-in with WAYDROID_HCE, because it is a security trade-off, not a pure bug
# fix like the two above. Banking and payment apps (and DRM video) set
# FLAG_SECURE on their windows; Waydroid's compositor cannot back the protected
# buffer that forces, so the surface collapses to 0x0 (blank) and the next
# transition over the null buffer aborts hwcomposer, restarting the whole
# session. The fix is one method in services.jar: WindowState.isSecureLocked()
# patched to always return false, so no window is treated as secure and every
# surface gets an ordinary buffer. Trade-off: secure screens become
# screenshot-able in the container - acceptable because they cannot be shown at
# all otherwise. Keyed, like the jars above, on the sha256 of the image's own
# services.jar, since the shipped jar is that build's dex with the one change.
#
# Android 17 has a switch for this (the "disable screen share protections"
# developer option), which the images' WindowManagerService also takes from
# ro.waydroid.disable_secure_windows; set_no_secure_windows sets that.
apply_flagsecure_fix() {
    [ "${WAYDROID_HCE:-0}" = 1 ] || return 0
    shadow_jar /usr/share/waydroid-luneos/flagsecure-fix \
        /system/framework/services.jar \
        "the FLAG_SECURE fix (WAYDROID_HCE)" \
        "banking and DRM apps show a black screen and restart Android"
}

# ------------------------------------------------ physical keyboard layout
#
# The characters printed on a phone keyboard's keys reach LuneOS apps through
# the input method, which reads a profile per keyboard; Android never sees it
# and types through its Generic key map, so Alt does nothing in Android apps
# (reported on the Titan Pocket). waydroid-luneos-keymap writes Android a map
# for its Wayland keyboard from the same profile and Android's own Generic
# files. The Wayland keyboard is "wayland_keyboard" to Android, and a map of
# that name takes precedence over Generic.kcm. Without a matching profile,
# a map an earlier run wrote is taken away again.
KEYMAP_OUT=/var/lib/waydroid/overlay/system/usr/keychars/wayland_keyboard.kcm
apply_keyboard_layout() {
    cfg=/var/lib/waydroid/waydroid.cfg
    [ -f "$cfg" ] || return 0
    img=$(sed -n 's/^images_path[[:space:]]*=[[:space:]]*//p' "$cfg")/system.img
    [ -e "$img" ] || return 0
    tmp=$(mktemp -d) || return 1
    _rc=0
    if debugfs -R "dump /system/usr/keylayout/Generic.kl $tmp/Generic.kl" "$img" >/dev/null 2>&1 &&
       debugfs -R "dump /system/usr/keychars/Generic.kcm $tmp/Generic.kcm" "$img" >/dev/null 2>&1 &&
       [ -s "$tmp/Generic.kl" ] && [ -s "$tmp/Generic.kcm" ]; then
        mkdir -p "${KEYMAP_OUT%/*}"
        name=$(python3 -I /usr/libexec/waydroid-luneos-keymap \
            --generic-kl "$tmp/Generic.kl" --generic-kcm "$tmp/Generic.kcm" \
            --out "$KEYMAP_OUT")
        case $? in
            0) log "keyboard: the $name layout for Android" ;;
            3) [ -f "$KEYMAP_OUT" ] && rm -f "$KEYMAP_OUT" &&
                   log "keyboard: no profile for this keyboard any more, Generic again" ;;
            *) log "keyboard: could not write Android's key map"; _rc=1 ;;
        esac
    else
        log "keyboard: could not read Android's Generic key maps from $img"
    fi
    rm -rf "$tmp"
    return $_rc
}

# ----------------------------------------------------------------- no RIL
#
# On a Halium host the modem belongs to the host - ofono owns it - so the
# container has no radio to claim. com.android.phone does not discover that
# gracefully: PhoneFactory.makeDefaultPhone throws
#
#   java.lang.RuntimeException: PhoneFactory probably already running
#
# and system_server restarts it, forever. Measured on mindphone: a crash every
# six seconds and the container's process count climbing from 77 to 182 with
# stale launcher instances piling up behind it. Android still reports
# sys.boot_completed=1 throughout, so nothing in "waydroid status" shows it.
#
# ro.radio.noril stops telephony coming up at all. Do not reach for
# "pm disable com.android.phone" instead: it strips the package's permission
# grants and the loop returns as a SecurityException about
# BIND_TELECOM_CONNECTION_SERVICE, several times faster.
#
# waydroid_base.prop is read by make_prop() at session start, and only exists
# once waydroid init has run, so this is best effort.
set_no_ril() {
    [ "${WAYDROID_NO_RIL:-1}" = 1 ] || return 0
    base=/var/lib/waydroid/waydroid_base.prop
    [ -f "$base" ] || return 0
    grep -q "^ro.radio.noril" "$base" && return 0
    echo "ro.radio.noril=1" >> "$base" && log "disabled container telephony (ro.radio.noril=1)"
}

# Read once by WindowManagerService when it starts. See apply_flagsecure_fix.
set_no_secure_windows() {
    [ "${WAYDROID_HCE:-0}" = 1 ] || return 0
    image_has_fixes || return 0
    base=/var/lib/waydroid/waydroid_base.prop
    [ -f "$base" ] || return 0
    grep -q "^ro.waydroid.disable_secure_windows" "$base" && return 0
    echo "ro.waydroid.disable_secure_windows=true" >> "$base" \
        && log "secure windows are shown as ordinary ones (WAYDROID_HCE)"
}

# ------------------------------------------------- no GL preload in zygote
#
# Android reserves the register x18 since Android 10; hardened code keeps its
# shadow call stack there. A GPU driver of an older vendor still uses x18 as a
# scratch register. Zygote loads the driver before it forks, so every app
# started with a clobbered x18, and the first hardened function then wrote
# into the driver's code: com.android.bluetooth crashed in a loop on tissot
# (Android 9 vendor, Adreno 506), every 45 s, each with a core dump on the
# host. Without the preload only the threads that draw call the driver.
set_no_gl_preload() {
    base=/var/lib/waydroid/waydroid_base.prop
    [ -f "$base" ] || return 0
    sdk=$(sed -n 's/^ro\.vendor\.build\.version\.sdk=//p' /vendor/build.prop 2>/dev/null | head -n 1)
    case $sdk in ''|*[!0-9]*) return 0 ;; esac
    [ "$sdk" -lt 29 ] || return 0
    grep -q "^ro.zygote.disable_gl_preload" "$base" && return 0
    echo "ro.zygote.disable_gl_preload=true" >> "$base" \
        && log "zygote does not preload the GL driver (vendor SDK $sdk keeps x18 for itself)"
}

# Properties only this machine needs, as "name=value" words in WAYDROID_PROPS
# of its /etc/default/waydroid-luneos. They take the place of the same name in
# the generated file.
set_machine_props() {
    [ -n "${WAYDROID_PROPS:-}" ] || return 0
    base=/var/lib/waydroid/waydroid_base.prop
    [ -f "$base" ] || return 0
    for prop in $WAYDROID_PROPS; do
        case $prop in *=*) ;; *) log "WAYDROID_PROPS: no value in '$prop'"; continue ;; esac
        grep -qxF "$prop" "$base" && continue
        awk -v name="${prop%%=*}=" 'index($0, name) != 1' "$base" > "$base.new" &&
            echo "$prop" >> "$base.new" && mv "$base.new" "$base" ||
            { rm -f "$base.new"; return 1; }
        log "set $prop"
    done
}

# --------------------------------------------------- no background subsurface
#
# When the compositor offers both wl_subcompositor and wp_viewporter, Waydroid's
# hwcomposer gives every window a "dedicated background surface": the
# xdg_toplevel's own wl_surface carries a 1x1 buffer stretched over the screen
# by a viewport, and Android's content is rendered into a wl_subsurface on top.
#
# luna-surfacemanager renders that correctly - QWaylandQuickItem draws a
# subsurface as a child item of the parent surface's item - but only at full
# size. The card shell shows a card by resizing its WebOSSurfaceItem, and a
# surface is scaled to fit its item; a subsurface child item keeps the size of
# its own surface instead, so the Android content stayed at full resolution and
# was clipped by the card rather than scaled down with it. Every Android card
# preview showed a corner of the app.
#
# persist.waydroid.no_background_subsurface makes hwcomposer put the window
# surface in layers[0] and render Android straight onto it. One surface per
# window, which the card shell can then scale like any other.
#
# Read by hwcomposer at window creation, so it must be set before the session
# starts. Like set_no_ril this is best effort - waydroid_base.prop only exists
# once "waydroid init" has run.
set_no_background_subsurface() {
    [ "${WAYDROID_NO_BG_SUBSURFACE:-1}" = 1 ] || return 0
    base=/var/lib/waydroid/waydroid_base.prop
    [ -f "$base" ] || return 0
    grep -q "^persist.waydroid.no_background_subsurface" "$base" && return 0
    echo "persist.waydroid.no_background_subsurface=true" >> "$base" \
        && log "rendering Android on the window surface (no background subsurface)"
}

# --------------------------------------------------------- no external camera
#
# Waydroid's only camera path is the external one: it hands Android the host's
# V4L2 nodes and runs android.hardware.camera.provider@2.7-external-service,
# which is written for USB webcams. sargo's /dev/video0..2 and 32..33 are CAMSS
# nodes, not webcams, so the provider enumerates a camera it cannot drive - and
# then shadows the real one. Opening it gives
#
#   camera_metadata: validate_camera_metadata_structure: metadata is null!
#   Camera3-Device: Camera 0: disconnectImpl: Shutting down in an error state
#
# and the camera app dies on it, over and over. A crash loop is what the NFC
# stack was doing until 0008, and that one degraded every app launch on the
# device; this is the same shape and worth heading off for the same reason.
#
# The real camera is not reachable from in here anyway. It belongs to the host,
# where the vendor's android.hardware.camera.provider@2.4-service drives it for
# com.webos.service.camera2 and minimediaservice, and nothing bridges an
# ICameraProvider into the container. Setting ro.hardware.camera=<hal> does not
# help either: it names a legacy in-process HAL, and the container has no
# provider service left that would load one - tried on sargo, no effect.
#
# So tell the external HAL to leave the internal nodes alone. The list is
# generated from what the host actually has rather than hardcoded, since the
# node numbering is per device. With every node ignored the provider reports
# zero cameras, and apps say "no camera" instead of crashing.
#
# Overriding /vendor/etc/external_camera_config.xml is done through the overlay
# Waydroid already mounts (mount_overlays = True). Only the Provider section is
# written: ExternalCameraUtils.cpp supplies defaults for everything in Device.
disable_external_camera() {
    [ "${WAYDROID_NO_EXTERNAL_CAMERA:-1}" = 1 ] || return 0

    ids=""
    for node in /dev/video*; do
        [ -e "$node" ] || continue
        n=${node#/dev/video}
        case "$n" in
            ''|*[!0-9]*) continue ;;
        esac
        ids="$ids            <id>$n</id>
"
    done
    [ -n "$ids" ] || return 0

    dir=/var/lib/waydroid/overlay/vendor/etc
    out=$dir/external_camera_config.xml
    mkdir -p "$dir" || return 1

    tmp=$out.new
    {
        echo '<!-- Written by waydroid-luneos-prepare. The host owns the camera;'
        echo '     see disable_external_camera() there for why none is offered. -->'
        echo '<ExternalCamera>'
        echo '    <Provider>'
        echo '        <ignore>'
        printf '%s' "$ids"
        echo '        </ignore>'
        echo '    </Provider>'
        echo '</ExternalCamera>'
    } > "$tmp" || return 1

    if [ -f "$out" ] && cmp -s "$tmp" "$out"; then
        rm -f "$tmp"
        return 0
    fi
    mv -f "$tmp" "$out" || return 1
    log "no external camera (ignoring the host's V4L2 nodes)"
}

# ------------------------------------------------------- no camera provider
#
# Ignoring the nodes above answers the external provider. The mindphone's
# HALIUM_11 vendor image has the other one, android.hardware.camera.provider@2.4-service
# with its legacy/0 instance, and with no camera HAL module in the image to load
#
#   CamPrvdr@2.4-legacy: Could not load camera HAL module: -2
#
# that exits with status 1 about 130 ms after every start. init restarts it every
# 5 s for as long as the container runs, some 17,000 times a day, each one with
# its share of cgroup and task-profile errors in the journal. Waydroid's
# cameraserver has never had a provider to talk to there, so nothing is lost by
# not starting it.
#
# So where the adaptation says deviceinfo_has_camera="false", replace the service
# with one that cannot start. It has to be a redefinition. "stop" in an rc file,
# or ctl.stop, does not hold: cameraserver asking for the provider makes
# hwservicemanager send ctl.interface_start, init finds the service by its
# "interface" line, and Service::Start clears the disabled flag - and with it the
# loop is back. So the new definition has no interface line, no class and is
# disabled.
#
# It must say "override" and it must live in /system/etc/init, after
# init.waydroid.rc, which declares the service too. /vendor/etc/init is no use:
# it is parsed later, but init then logs "overrides another service across the
# treble boundary" and the system definition stays, so the service keeps
# restarting. A system file does not cross that boundary, and sorting after
# init.waydroid.rc is what the "zz" in the name is for. The stock vendor file
# stays as it is, and init refuses it as a duplicate. The overlay only adds a
# file, so the system image is left alone.
#
# The flag is read every boot and the file taken away again without it, so
# dropping the deviceinfo key is all it takes to undo this.
disable_camera_provider() {
    out=/var/lib/waydroid/overlay/system/etc/init/zz-luneos-no-camera.rc
    old=/var/lib/waydroid/overlay/vendor/etc/init/android.hardware.camera.provider@2.4-service.rc

    # Earlier versions of this function put the mask there.
    rm -f "$old" || return 1

    if [ ! -e /run/luneos-device/no-camera ]; then
        [ -e "$out" ] || return 0
        rm -f "$out" || return 1
        log "camera provider no longer masked"
        return 0
    fi

    mkdir -p "${out%/*}" || return 1
    tmp=$out.new
    {
        echo '# Written by waydroid-luneos-prepare. This device has no camera to use;'
        echo '# see disable_camera_provider() there for why the service looks like this.'
        echo 'service vendor.camera-provider-2-4 /vendor/bin/hw/android.hardware.camera.provider@2.4-service'
        echo '    override'
        echo '    disabled'
        echo '    oneshot'
        echo '    user cameraserver'
        echo '    group camera'
    } > "$tmp" || return 1

    if [ -f "$out" ] && cmp -s "$tmp" "$out"; then
        rm -f "$tmp"
        return 0
    fi
    mv -f "$tmp" "$out" || return 1
    log "no camera on this device, masking Android's camera provider"
}

# ----------------------------------------------------- fewer apps kept cached
#
# Android 17 keeps up to 1024 unused app processes and leaves it to lmkd to end
# them when memory runs short. lmkd learns about that from /proc/pressure or a
# memory cgroup in /dev/memcg. A 3.x kernel has no /proc/pressure, and the
# container has no /dev/memcg: on the Meizu M6T it never ended a single app.
#
# The limit is not a system property but a DeviceConfig value, which only a
# running system_server can take, so init sets it when Android has started. Every
# time, because Google Play services may replace the values of that namespace.
#
# On its own it does nothing for the first 10 minutes after the user is unlocked:
# Android then spares cached apps, so as not to slow down a phone's boot. Here
# Android starts whenever its first app is opened, and may be closed again before
# those 10 minutes are over, so that time goes to 0.
#
# Android remembers both values in its /data: removing the setting here stops
# setting them, "device_config delete activity_manager <name>" in the container
# forgets them.
limit_cached_apps() {
    out=/var/lib/waydroid/overlay/system/etc/init/zz-luneos-cached-apps.rc

    case $WAYDROID_MAX_CACHED_APPS in
    "")
        [ -e "$out" ] || return 0
        rm -f "$out" || return 1
        log "no limit on cached apps any more"
        return 0
        ;;
    *[!0-9]*)
        log "WAYDROID_MAX_CACHED_APPS: '$WAYDROID_MAX_CACHED_APPS' is not a number"
        return 1
        ;;
    esac

    mkdir -p "${out%/*}" || return 1
    tmp=$out.new
    {
        echo '# Written by waydroid-luneos-prepare, see limit_cached_apps() there.'
        echo 'on property:sys.boot_completed=1'
        echo "    exec_background - root root -- /system/bin/cmd device_config put activity_manager max_cached_processes $WAYDROID_MAX_CACHED_APPS"
        echo '    exec_background - root root -- /system/bin/cmd device_config put activity_manager no_kill_cached_processes_post_boot_completed_duration_millis 0'
    } > "$tmp" || return 1
    chmod 0644 "$tmp" || return 1

    if [ -f "$out" ] && cmp -s "$tmp" "$out"; then
        rm -f "$tmp"
        return 0
    fi
    mv -f "$tmp" "$out" || return 1
    log "Android keeps at most $WAYDROID_MAX_CACHED_APPS cached apps"
}

# ------------------------------------------- SurfaceFlinger configstore props
#
# The container runs its own SurfaceFlinger, and SurfaceFlingerProperties falls
# back to android.hardware.configstore@1.0::ISurfaceFlingerConfigs for every
# value not set as a ro.surface_flinger.* sysprop. On a Halium host that
# fallback cannot be satisfied, for two reasons that meet in the middle.
#
# Waydroid's patched /system/lib64/libhidlbase.so resolves HIDL for *system*
# processes through /dev/host_hwbinder - the host HAL's binder domain - while
# the container's own vendor HALs register on /dev/hwbinder (anbox-hwbinder)
# through the unpatched VNDK libhidlbase. Measured on sargo, surfaceflinger's
# service-manager handle (desc 0) sits in the host domain and it holds no refs
# at all in anbox-hwbinder: it asks the *host* hwservicemanager for configstore,
# never the container's, even though the container's own copy is registered and
# idle.
#
# Host-side nothing answers. stubbed-services.d/<machine> replaces
# vendor/bin/hw/android.hardware.configstore@1.1-service with a shell no-op
# because the real one is seccomp-killed (SIGSYS) inside registerAsService()
# and never finishes registering anyway. That stub was written when nothing
# under Halium ran a SurfaceFlinger at all - Waydroid is the case it predates.
#
# So getService retries once a second forever, SurfaceFlinger never registers
# with servicemanager, system_server blocks on it and is killed, and
# sys.boot_completed is never set: "waydroid status" reports Session and
# Container RUNNING with IP address UNKNOWN indefinitely.
#
# Setting the sysprops removes the fallback rather than trying to repair it.
# These are the values ISurfaceFlingerConfigs can supply; the image already
# provides vsync_event_phase_offset_ns, vsync_sf_event_phase_offset_ns,
# max_frame_buffer_acquired_buffers and running_without_sync_framework, and a
# ro. prop cannot be rewritten once set, so only the missing nine are added.
# They carry the AOSP compiled-in defaults - what the clients would have used
# had configstore ever answered.
set_surfaceflinger_props() {
    [ "${WAYDROID_SF_CONFIGSTORE_PROPS:-1}" = 1 ] || return 0
    base=/var/lib/waydroid/waydroid_base.prop
    [ -f "$base" ] || return 0
    grep -q "^ro.surface_flinger.use_context_priority" "$base" && return 0
    cat >> "$base" <<'EOF'
ro.surface_flinger.use_context_priority=true
ro.surface_flinger.has_wide_color_display=false
ro.surface_flinger.has_HDR_display=false
ro.surface_flinger.present_time_offset_from_vsync_ns=0
ro.surface_flinger.force_hwc_copy_for_virtual_displays=false
ro.surface_flinger.max_virtual_display_dimension=4096
ro.surface_flinger.use_vr_flinger=false
ro.surface_flinger.start_graphics_allocator_service=false
ro.surface_flinger.primary_display_orientation=ORIENTATION_0
EOF
    log "set SurfaceFlinger sysprops (no configstore fallback)"
}

# Pin the container's resolution to the host panel. The webOS card hands
# Waydroid a window whose height changes - status bar, soft keyboard, card
# animations - and on each change Waydroid's hwcomposer re-sends a wp_viewport
# source rectangle that briefly exceeds the just-resized buffer. The host
# compositor answers with a viewport out_of_buffer protocol error and
# hwcomposer aborts, taking the whole session down (seen on the first tap into
# a banking app). Pinning the buffer to a fixed size - the panel's own, read
# from surface-manager's display list - keeps the viewport source always within
# it. Opt-in with WAYDROID_HCE, which it ships beside: it is what makes banking
# and payment apps usable at all. Appended after refresh_container_config, like
# the prop setters above, because that regenerates waydroid_base.prop.
pin_resolution() {
    [ "${WAYDROID_HCE:-0}" = 1 ] || return 0
    base=/var/lib/waydroid/waydroid_base.prop
    [ -f "$base" ] || return 0
    grep -q "^persist.waydroid.width=" "$base" && return 0
    # surface-manager's display list, e.g. "/dev/dri/card0 DSI1 720x720+0+0r0s1"
    lst=""
    for d in "${XDG_RUNTIME_DIR:-}" /tmp/xdg /run/xdg; do
        [ -n "$d" ] && [ -f "$d/surface-manager.display.lst" ] &&
            { lst="$d/surface-manager.display.lst"; break; }
    done
    [ -n "$lst" ] || { log "no host display list; resolution not pinned"; return 0; }
    geom=$(awk 'NR==1{print $3; exit}' "$lst")   # 720x720+0+0r0s1
    geom=${geom%%+*}                              # 720x720
    w=${geom%x*}; h=${geom#*x}
    case "$w$h" in *[!0-9]*|"") log "unreadable panel size '$geom'; not pinned"; return 0;; esac
    printf 'persist.waydroid.width=%s\npersist.waydroid.height=%s\n' "$w" "$h" >> "$base"
    log "pinned container resolution to ${w}x${h} (stops the viewport resize crash)"
}

# ------------------------------------------------------------ GL on VMware SVGA
#
# Under VirtualBox (VMSVGA) and VMware the render node belongs to vmwgfx, and
# Waydroid picks gralloc.gbm with Mesa's svga driver for it. With the image's
# own driver SurfaceFlinger composes fine, but every app dies on its first
# frame:
#
#   EGL user error 0x3009 (EGL_BAD_MATCH) in eglCreateWindowSurface:
#       Unsupported surfacetype/colorspace configuration
#   F OpenGLRenderer: drawRenderNode called on a context with no surface!
#
# svga accepts RGBA-ordered display targets only as R8G8B8A8_UNORM_SRGB, so the
# Android EGL platform builds its RGBA_8888 configs from sRGB DRI configs alone,
# and then skips BGRA because RGBA exists. hwui asks for a linear window
# surface, and the config it picks has no linear double-buffered DRI config
# behind it. Fixing only that leaves a second svga bug: it invalidates a
# buffer it imports before rendering to it, and the Android platform re-imports
# the window buffer every frame, so with hwui's partial redraws (buffer age)
# everything outside the redrawn region is black. Measured on qemux86-64 in
# VirtualBox with the image's Mesa 23.2.1; Mesa main has the same code.
#
# waydroid-vmwgfx-dri ships the image's Mesa release with both fixed. When it
# is installed, put its driver into Waydroid's vendor overlay (lowerdir over
# the vendor image, mounted when the container starts) and keep Mesa. Without
# it, or with overlays off - Waydroid turns mount_overlays off by itself when
# an overlay mount fails - render with SwiftShader: gralloc "default" and EGL
# "swiftshader", which is what Waydroid itself falls back to when it finds no
# render node. WAYDROID_VMWGFX_SOFTWARE_GL=1 forces SwiftShader, =0 keeps the
# GPU path even without the fixed driver.
#
# The base prop names the render node Waydroid chose (gralloc.gbm.device), so
# its driver is what is checked, and any other GPU keeps Mesa untouched. Like
# the prop setters above this runs after refresh_container_config, which
# regenerates the base prop.
VMWGFX_DRI=/usr/share/waydroid-extra/vmwgfx/vmwgfx_dri.so

pick_gl_for_vmwgfx() {
    base=/var/lib/waydroid/waydroid_base.prop
    [ -f "$base" ] || return 0
    node=$(sed -n 's/^gralloc\.gbm\.device=//p' "$base")
    [ -n "$node" ] || return 0
    driver=$(sed -n 's/^DRIVER=//p' \
        "/sys/class/drm/${node##*/}/device/uevent" 2>/dev/null)
    [ "$driver" = vmwgfx ] || return 0

    mode=${WAYDROID_VMWGFX_SOFTWARE_GL:-auto}
    [ "$mode" = 0 ] && return 0
    if [ "$mode" = auto ] && install_vmwgfx_dri; then
        return 0
    fi
    sed -i -e '/^gralloc\.gbm\.device=/d' \
        -e 's/^ro\.hardware\.gralloc=.*/ro.hardware.gralloc=default/' \
        -e 's/^ro\.hardware\.egl=.*/ro.hardware.egl=swiftshader/' "$base" &&
        log "vmwgfx render node: software GL (SwiftShader) for the container"
}

# Succeeds when the container will load the fixed driver: it is installed,
# overlays are on, and the overlay holds the same file. The overlay is only
# written while the container is stopped, since it is a mounted lowerdir once
# the container runs; a running container started from this same state.
install_vmwgfx_dri() {
    [ -f "$VMWGFX_DRI" ] || return 1
    grep -q '^mount_overlays[[:space:]]*=[[:space:]]*True' \
        /var/lib/waydroid/waydroid.cfg 2>/dev/null || return 1
    dest=/var/lib/waydroid/overlay/vendor/lib64/dri/vmwgfx_dri.so
    cmp -s "$VMWGFX_DRI" "$dest" && return 0
    state=$(lxc-info -P /var/lib/waydroid/lxc -n waydroid -sH 2>/dev/null)
    [ "${state:-STOPPED}" = "STOPPED" ] || return 1
    mkdir -p "${dest%/*}" &&
        cp "$VMWGFX_DRI" "$dest.new" && chmod 0644 "$dest.new" &&
        mv "$dest.new" "$dest" || return 1
    log "vmwgfx render node: fixed svga driver in the vendor overlay"
}

# ------------------------------------------------ refresh container config
#
# The LXC configuration under /var/lib/waydroid/lxc is generated once, at
# "waydroid init", from the layout of whatever Waydroid version wrote it. A
# package upgrade leaves it behind: after moving from 1.4.2 to 1.6.3 the
# container simply would not start, with lxc-info reporting STOPPED until the
# ten-second timeout and the session dying on "container failed to start".
#
# "waydroid upgrade --offline" regenerates it - host permissions, the LXC
# config and the base props - without touching the images. It is idempotent and
# quick, so it runs on every pass rather than trying to detect staleness.
#
# It only stops a running container to do that, so this is skipped unless the
# container is down. Prepare runs both before the container at boot and as the
# session's ExecStartPre, and by the latter the container is up.
refresh_container_config() {
    # Not before init has finished: a config can exist with no images yet.
    [ -f /var/lib/waydroid/waydroid.cfg ] && [ -d /var/lib/waydroid/rootfs ] ||
        return 0
    state=$(lxc-info -P /var/lib/waydroid/lxc -n waydroid -sH 2>/dev/null)
    [ "${state:-STOPPED}" = "STOPPED" ] || return 0
    /usr/bin/waydroid upgrade -o >/dev/null 2>&1 &&
        log "refreshed the container configuration"
}

# -------------------------------------------------------------- the host GPU
#
# A HALIUM vendor image draws with the host's own graphics blobs. On a host
# whose vendor is newer than Waydroid's Android (the BraX3: an Android 16
# vendor under Android 13) that only works through a prepared view of the
# host's /vendor, which waydroid-luneos-hostgpu builds from the host's files
# and mounts; Waydroid takes vendor_extra and the EGL binds from it. Machines
# where this is tested set WAYDROID_HOST_GPU=1, with the vendor type it needs
# in WAYDROID_VENDOR_TYPE, which "waydroid init" reads.
#
# Before refresh_container_config, which writes the LXC config from the view,
# and only with the container down: a running one still uses the old view.
setup_host_gpu() {
    cfg=/var/lib/waydroid/waydroid.cfg
    state=$(lxc-info -P /var/lib/waydroid/lxc -n waydroid -sH 2>/dev/null)
    [ "${state:-STOPPED}" = "STOPPED" ] || return 0
    if [ "$WAYDROID_HOST_GPU" != 1 ]; then
        # A view an earlier configuration left would still be used.
        [ -e /var/lib/waydroid/host-vendor.json ] || return 0
        python3 -I /usr/libexec/waydroid-luneos-hostgpu teardown
        return
    fi
    [ -f "$cfg" ] || return 0
    have=$(sed -n 's/^vendor_type[[:space:]]*=[[:space:]]*//p' "$cfg")
    if [ -n "$WAYDROID_VENDOR_TYPE" ] && [ "$have" != "$WAYDROID_VENDOR_TYPE" ]; then
        log "GPU: Android has the $have vendor image; reinstalling Android from the Waydroid app gets the $WAYDROID_VENDOR_TYPE one, which draws with the GPU"
    fi
    python3 -I /usr/libexec/waydroid-luneos-hostgpu setup
}

# ------------------------------------------------ namespaces the kernel lacks
#
# LXC clones a fresh namespace of every type unless told to keep the host's.
# A kernel built without one of them makes that clone fail outright:
#
#   lxc-start: waydroid: start.c: lxc_spawn: Invalid argument -
#       Failed to clone a new set of namespaces
#
# and Waydroid reports "container failed to start". MediaTek GKI kernels leave
# CONFIG_IPC_NS and CONFIG_USER_NS out on purpose - enabling them breaks the
# stock vendor modules' KMI - so the Minimal Phone MP01 hit this on every
# session. The Android container already keeps both for the same reason
# (android-system's lxc-config).
#
# Once lxc.namespace.keep is set at all, LXC 4.0 clones every namespace not on
# the list - the user namespace included, even with no lxc.idmap, which it
# otherwise skips. The container then starts as an unmapped root and the
# kernel refuses it a procfs:
#
#   lxc-start: waydroid: utils.c: safe_mount: Device or resource busy -
#       Failed to mount "proc" onto "/usr/lib/lxc/rootfs/proc"
#
# That is the Titan Pocket, which has CONFIG_USER_NS but not CONFIG_IPC_NS:
# "keep = ipc" alone broke every start. Waydroid never maps ids, so whenever
# anything is kept, the host's user namespace is kept with it.
#
# Derived from /proc/self/ns rather than listed per device, and written after
# refresh_container_config, which regenerates the config from scratch.
keep_missing_namespaces() {
    cfg=/var/lib/waydroid/lxc/waydroid/config
    [ -f "$cfg" ] || return 0
    keep=""
    if [ ! -e /proc/self/ns/ipc ]; then
        keep=" ipc user"
    elif [ ! -e /proc/self/ns/user ]; then
        keep=" user"
    fi
    sed -i '/^lxc\.namespace\.keep[[:space:]]*=/d' "$cfg" || return 1
    [ -n "$keep" ] || return 0
    echo "lxc.namespace.keep =$keep" >> "$cfg" || return 1
    log "container keeps the host's$keep namespace(s), as the kernel lacks some"
}

# --------------------------------------------- the host binder: an app's way to the TEE
#
# Opt-in (WAYDROID_DROP_HOST_BINDER=1 in /etc/default/waydroid-luneos). The
# container bind-mounts the host (Halium) binder at /dev/host_binder, mode 0666,
# and with no SELinux any process in Waydroid - an app uid included - can ask the
# host's servicemanager for its real TEE HALs (KeyMint, RemotelyProvisionedComponent,
# the identity credential store, the AIDL gatekeeper) and call them, bypassing the
# keymint-bridge and its caller check entirely. Shown on brax3: an app uid read
# getHardwareInfo from the real TEE over host_binder. Waydroid's own keystore2 does
# not need host_binder - it uses the software keymaster, or the bridge over
# /dev/kmbridge - so removing the bind closes that path with nothing lost there.
# Confirmed on sargo (HALIUM_12L): with it gone Waydroid still boots to the launcher
# and renders.
#
# Off by default and per device, because of graphics. Where the host composer is
# HIDL (older Halium) Waydroid draws over host_hwbinder and never touches
# host_binder, so dropping it is free; where the composer is AIDL (newer Halium,
# e.g. HALIUM_13) surfaceflinger holds host_binder and dropping it takes the display
# down. Enable only after checking the screen still works on that device. This does
# not touch host_hwbinder (graphics needs it), so on a HIDL-keymaster device the HIDL
# keymaster reached over host_hwbinder stays reachable; on an AIDL-KeyMint device it
# closes the whole raw-TEE path. Written after refresh_container_config, which
# regenerates config_nodes, like keep_missing_namespaces above.
restrict_host_binder() {
    [ "$WAYDROID_DROP_HOST_BINDER" = 1 ] || return 0
    cfg=/var/lib/waydroid/lxc/waydroid/config_nodes
    [ -f "$cfg" ] || return 0
    grep -q "dev/host_binder" "$cfg" || return 0
    sed -i '\#/dev/binder dev/host_binder#d' "$cfg" || return 1
    log "removed the host_binder bind: Waydroid can no longer reach the host's AIDL TEE HALs"
}

# Pin the container to a CPU set (WAYDROID_CPUSET, e.g. "6-7"), written into the
# generated LXC config so LXC applies it at container start. Cpuset is
# hierarchical, so pinning the payload cgroup confines every Android process
# (zygote-forked apps included) to that cluster. Empty = leave the config alone.
# Written after refresh_container_config, which regenerates the config, like
# keep_missing_namespaces and restrict_host_binder above.
pin_cpuset() {
    cfg=/var/lib/waydroid/lxc/waydroid/config
    [ -f "$cfg" ] || return 0
    sed -i '/^lxc\.cgroup2\.cpuset\.cpus[[:space:]]*=/d' "$cfg" || return 1
    [ -n "$WAYDROID_CPUSET" ] || return 0
    echo "lxc.cgroup2.cpuset.cpus = $WAYDROID_CPUSET" >> "$cfg" || return 1
    log "container pinned to CPUs $WAYDROID_CPUSET (homogeneous cluster clears the syscall-timing anomaly)"
}

# ----------------------------------------- container hardening: what does not work
#
# The container keeps a wide lxc.cap.keep and the device cgroup allows everything,
# so root in Waydroid is close to root on the host. Three ways to narrow it were
# tried on 2026-12-27 (sargo, Pixel 3a; brax3, MT6835) and do not work; written
# here so they are not tried again. keep_missing_namespaces above is where a
# working one would go - a sed of the generated config, after
# refresh_container_config.
#
#  - Dropping CAP_MKNOD breaks the boot. Android's init makes its early device
#    nodes with mknod() before ueventd (/dev/kmsg first); without the capability:
#      waydroid-init: Failed to create /dev/kmsg: Operation not permitted
#    and the container never starts. The TEE nodes an app might want (qseecom,
#    smcinvoke, citadel0, block/dm-*) are ueventd's, not in config_nodes, so they
#    cannot be removed by dropping mknod - they are root-only (crw-------) anyway.
#    Removing them would mean bind-mounting every needed node plus a device cgroup
#    allowlist (deny a, then allow each major:minor), which is large and per-device.
#  - Dropping CAP_SYS_ADMIN breaks the boot too: zygote, vold and apexd mount.
#  - A user namespace is not available. brax3's kernel has CONFIG_USER_NS off (GKI
#    KMI); sargo's has it but maps root 1:1 with no lxc.idmap, and id-shifting needs
#    idmapped mounts (5.12+, not sargo's 4.9) and image/data relabelling Waydroid
#    does not do.
#
# The vector these would have narrowed is secondary: an app does not need any of
# this to reach the host TEE, as it can call the host KeyMint/RKP HALs straight
# over /dev/host_binder (see the keymint-bridge README). Closing THAT - keeping the
# security HALs off the binder Waydroid sees, which only its graphics/media/camera/
# bluetooth clients use - would be the change worth making.

# ------------------------------------------------------------------- NFC / HCE
#
# Opt-in (WAYDROID_HCE=1 in /etc/default/waydroid-luneos). Default off: patches
# 0008/0010 keep NFC on the host, because the controller is single-owner and a
# declared-but-unreachable NFC HAL makes com.android.nfc abort-loop. This
# reverses just enough of that, and only when asked, to let an app in the
# container do host card emulation - transit, access, loyalty, the user's own
# cards. NOT payments: Google Wallet and bank tap-to-pay gate on Play Integrity,
# which this device cannot pass (orange boot, no attestation keybox).
#
# Only the declarations are written here. The other half - making the host's
# nfcd release the controller while the container runs - is
# waydroid-luneos-nfc-handoff, wired to the container service (it is upstream
# PR #711's logic, which 0010 reverted, re-enabled under the same flag).
#
# The HAL needs no bridge: hosthals.xml already lists android.hardware.nfc, so
# the container's hwservicemanager forwards INfc to the host ST HAL over
# host_hwbinder. We only have to (a) declare the features and (b) give the
# container a libnfc-nci.conf, which is empty in the image - without one
# NfcService polls/listens on every RF tech and the ST21NFC rejects the Q25's
# default RF_DISCOVER (the host adaptation is Poll-A/Poll-B only; see
# /etc/libncicore.conf). Both go through the vendor/system overlay Waydroid
# already mounts.
enable_hce() {
    [ "${WAYDROID_HCE:-0}" = 1 ] || return 0
    if [ ! -e /dev/st21nfc ] && [ ! -e /dev/nq-nci ]; then
        log "HCE asked but no NFC controller node on host; skipping"
        return 0
    fi

    # Declare NFC and host card emulation using the device's own feature XMLs,
    # not hand-written ones. Skip .hcef (FeliCa - ST21NFC rejects NFC-F here)
    # and .uicc (no GSMA/SE routing on this device).
    permdir=/var/lib/waydroid/overlay/system/etc/permissions
    mkdir -p "$permdir" || return 1
    wrote=0
    for x in android.hardware.nfc.xml android.hardware.nfc.hce.xml; do
        for src in "/vendor/etc/permissions/$x" "/odm/etc/permissions/$x" \
                   "/system/etc/permissions/$x"; do
            [ -f "$src" ] || continue
            cp "$src" "$permdir/$x" && { log "declared ${x%.xml} in the overlay"; wrote=1; }
            break
        done
    done
    [ "$wrote" = 1 ] || { log "no NFC feature XMLs found on host; HCE not enabled"; return 0; }

    # Constrain poll and listen to NFC-A|B (0x03). HCE is NFC-A/B, so card
    # emulation loses nothing; this only keeps the ST21NFC from rejecting
    # RF_DISCOVER the way an all-tech mask does.
    cfg=/var/lib/waydroid/overlay/system/etc/libnfc-nci.conf
    tmp=$cfg.new
    mkdir -p "$(dirname "$cfg")" || return 1
    {
        echo "POLLING_TECH_MASK=0x03"
        echo "LISTEN_TECH_MASK=0x03"
        echo "HOST_LISTEN_TECH_MASK=0x03"
    } > "$tmp" && mv "$tmp" "$cfg" || { rm -f "$tmp"; return 1; }
    log "HCE enabled: RF tech constrained to NFC-A/B in the container"
}

# ------------------------------------------------------------- GNSS
#
# LuneOS's location service owns the GPS. The session serves Android its own
# GNSS HAL (android.hardware.gnss.IGnss/default, AIDL V2) and feeds it from
# that service (gnss_provider in waydroid.cfg, "auto" by default).
#
# Two overlay files make Android use it:
#
# - a VINTF fragment declaring the AIDL HAL. Android waits for a declared GNSS
#   HAL without a timeout (waitForVintfService), so the declaration belongs
#   here, next to the session that serves it, and not in the image. It is left
#   out when gnss_provider is "none".
#
# - a copy of the image's /system/etc/hosthals.xml without android.hardware.gnss.
#   The HALIUM images otherwise look the HIDL GNSS HAL up on the host's
#   hwbinder too. On MediaTek hosts (BraX3, Q25) Android took the host's HAL,
#   whose AGnssRil.setCallback then never returned, and the watchdog restarted
#   system_server every 70-100 s. It also kept the GPS from LuneOS.
serve_gnss() {
    cfg=/var/lib/waydroid/waydroid.cfg
    provider=$(sed -n 's/^gnss_provider[[:space:]]*=[[:space:]]*//p' "$cfg" 2>/dev/null)

    vintf=/var/lib/waydroid/overlay/vendor/etc/vintf/manifest/luneos-gnss.xml
    # Declared and not served, Android would wait for it forever.
    if [ ! -d /usr/lib/waydroid/tools/services/gnss ]; then
        [ -f "$vintf" ] && rm -f "$vintf" && log "this Waydroid serves no GNSS HAL"
    elif [ "$provider" = none ]; then
        [ -f "$vintf" ] && rm -f "$vintf" && log "Android has no GNSS (gnss_provider = none)"
    elif [ ! -f "$vintf" ]; then
        mkdir -p "$(dirname "$vintf")" || return 1
        cat > "$vintf.new" <<'EOF' && mv "$vintf.new" "$vintf" || { rm -f "$vintf.new"; return 1; }
<!-- Written by waydroid-luneos-prepare: the GNSS HAL the Waydroid session serves. -->
<manifest version="1.0" type="device">
    <hal format="aidl">
        <name>android.hardware.gnss</name>
        <version>2</version>
        <interface>
            <name>IGnss</name>
            <instance>default</instance>
        </interface>
    </hal>
</manifest>
EOF
        log "Android gets its GNSS from the LuneOS location service"
    fi

    out=/var/lib/waydroid/overlay/system/etc/hosthals.xml
    marker="<!-- Written by waydroid-luneos-prepare: the image's list without the host's GNSS. -->"
    ours=0
    [ -f "$out" ] && grep -q "^<!-- Written by waydroid-luneos-prepare" "$out" && ours=1
    # Some other file there is the user's; leave it.
    [ -f "$out" ] && [ "$ours" = 0 ] && return 0
    images=$(sed -n 's/^images_path[[:space:]]*=[[:space:]]*//p' "$cfg" 2>/dev/null)
    img=${images:-/var/lib/waydroid/images}/system.img
    [ -f "$img" ] || return 0
    list=$(debugfs -R "cat /system/etc/hosthals.xml" "$img" 2>/dev/null)
    # An image without the list (Android 13) never asks the host for GNSS.
    if ! echo "$list" | grep -q "<hosthals"; then
        [ "$ours" = 1 ] && rm -f "$out"
        return 0
    fi
    tmp=$out.new
    mkdir -p "$(dirname "$out")" || return 1
    {
        echo "$marker"
        echo "$list" | awk '
            /<hal>/ { buf = $0; inhal = 1; next }
            inhal { buf = buf "\n" $0
                    if (/<\/hal>/) { inhal = 0
                                     if (buf !~ /<name>android\.hardware\.gnss</) print buf }
                    next }
            { print }'
    } > "$tmp" || { rm -f "$tmp"; return 1; }
    if [ -f "$out" ] && cmp -s "$tmp" "$out"; then
        rm -f "$tmp"
        return 0
    fi
    mv "$tmp" "$out" || { rm -f "$tmp"; return 1; }
    log "Android does not take the host's GNSS HAL"
}

# ----------------------------------------------------------------- real FBE (fscrypt)
#
# Give the Android /data real file-based encryption, so an MDM that reads the
# DevicePolicyManager encryption state (Intune's compliance check) sees per-user
# FBE and marks the device compliant. Off by default: LuneOS Waydroid otherwise
# reports ro.crypto.state "unsupported" because the container's /data is a plain
# directory on the host filesystem with no ext4 "encrypt" feature, so vold never
# runs FBE. dm-crypt on the host would not help - the MDM looks at the Android
# crypto state, not the block device.
#
# Only when the machine's /etc/default/waydroid-luneos sets WAYDROID_FBE=1 and
# the kernel actually offers ext4 fscrypt, this:
#   - gives the container a /data that is a fresh ext4 image carrying the
#     "encrypt" feature, loop-mounted over the data dir (the plain dir stays
#     beneath it, untouched), so Android's fake mount_all emits FILE_ENCRYPTED
#     and init takes the FBE path (installkey -> vold -> init_user0);
#   - sets ro.crypto.state=encrypted and ro.crypto.type=file from a vendor .rc
#     at "on post-fs" - deliberately NOT a build prop: ro.crypto.type seen at
#     early init (before post-fs) makes init abort the whole boot;
#   - on a kernel with only v1 fscrypt (no FS_IOC_ADD_ENCRYPTION_KEY - the 3.18
#     Halium kernels) forces vold to v1 policies with ro.crypto.volume.flags=v1.
#     v2 is the default and the CTS requirement, but Intune checks the
#     encryption state, not the policy version, and v1 is the path vold keeps
#     for exactly these kernels.
#
# Works on kernels with the v2 fscrypt keyring ioctl (FS_IOC_ADD_ENCRYPTION_KEY):
# validated in prototype on bluejay (6.1) and mindphone (4.14, v2+Adiantum). It
# does NOT work on a v1-only kernel (the 3.18 Halium kernels, e.g. m6t): there
# "vdc cryptfs enablefilecrypto" exits 25 (enablefilecrypto_failed) and init
# reboots, with or without the v1 flag - the SDK-37 image's vold cannot finish
# key setup without the v2 ioctl, so the 3.18 fleet needs a kernel backport, not
# this. WAYDROID_FBE_POLICY_VERSION and the v1 flag are kept for a future kernel
# that offers v1 through a real fstab fileencryption flag.
#
# NOTE (follow-up, not yet done here): the prototype that proved this also needed
# a keystore2/keymint-readiness gate in the container's init.rc, inserted before
# "installkey", to avoid an intermittent enablefilecrypto race. setup_fbe does
# not deliver that gate yet, so enable a device here only once the gate is added
# and the whole path is validated through a built image.
#
# The image is empty, so turning FBE on starts a FRESH Android profile: the
# device re-runs first-time setup and must re-enrol any MDM. There is no
# in-place migration of an existing plain /data. Reversible: with WAYDROID_FBE
# unset the vendor .rc is removed and the image unmounted on the next prepare,
# and the container is back to a plain /data.
setup_fbe() {
    _rc_dir=/var/lib/waydroid/overlay/vendor/etc/init
    _rc_out=$_rc_dir/luneos-fbe.rc
    _dd=$WAYDROID_FBE_DATADIR
    _img=$WAYDROID_FBE_IMAGE

    _is_mounted() { awk -v d="$1" '$2==d{f=1} END{exit !f}' /proc/mounts; }
    _img_loops() { losetup -j "$_img" 2>/dev/null | cut -d: -f1; }

    # Opted out: undo. Remove the vendor .rc; unmount the image if it is ours.
    if [ "$WAYDROID_FBE" != 1 ]; then
        _changed=0
        [ -f "$_rc_out" ] && rm -f "$_rc_out" && _changed=1
        if _is_mounted "$_dd" && [ -n "$(_img_loops)" ]; then
            umount "$_dd" 2>/dev/null && _changed=1
            for _l in $(_img_loops); do losetup -d "$_l" 2>/dev/null; done
        fi
        [ "$_changed" = 1 ] && log "FBE off: /data back to a plain directory"
        return 0
    fi

    # The kernel must offer fscrypt for an ext4 "encrypt" image to mount and for
    # vold to set a policy. /sys/fs/ext4/features/encryption is the cheapest
    # probe; absent means no fscrypt, so leave /data plain rather than wedge boot.
    if [ ! -e /sys/fs/ext4/features/encryption ]; then
        log "FBE requested but this kernel has no ext4 fscrypt - leaving /data plain"
        return 0
    fi

    # The encrypt /data image, created once (sparse). On a kernel whose ext4
    # cannot mount the modern default feature set (the 3.18 Halium kernels reject
    # orphan_file/metadata_csum_seed with "bad superblock"),
    # WAYDROID_FBE_MKFS_CONSERVATIVE=1 pins a feature set those kernels accept.
    if [ ! -f "$_img" ]; then
        mkdir -p "${_img%/*}" || return 1
        dd if=/dev/zero of="$_img" bs=1048576 seek="$WAYDROID_FBE_SIZE_MB" count=0 2>/dev/null \
            || { log "FBE: could not create $_img"; return 1; }
        if [ "$WAYDROID_FBE_MKFS_CONSERVATIVE" = 1 ]; then
            _feats='-O none -O has_journal,ext_attr,resize_inode,dir_index,filetype,extent,flex_bg,sparse_super,large_file,huge_file,dir_nlink,extra_isize,encrypt'
        else
            _feats='-O encrypt'
        fi
        if ! mkfs.ext4 -F $_feats -b 4096 -m 0 -L waydroid-fbe "$_img" >/dev/null 2>&1; then
            log "FBE: mkfs of $_img failed"; rm -f "$_img"; return 1
        fi
        log "FBE: created encrypt /data image $_img (${WAYDROID_FBE_SIZE_MB}MB, policy v$WAYDROID_FBE_POLICY_VERSION)"
    fi

    # Mount it over the container's /data dir if not already. The plain dir
    # beneath stays intact; the container sees the empty encrypt filesystem.
    mkdir -p "$_dd" || return 1
    if ! { _is_mounted "$_dd" && [ -n "$(_img_loops)" ]; }; then
        _loop=$(losetup -f --show "$_img") || { log "FBE: losetup $_img failed"; return 1; }
        if ! mount -t ext4 "$_loop" "$_dd"; then
            log "FBE: mounting $_img over $_dd failed (feature mismatch? set WAYDROID_FBE_MKFS_CONSERVATIVE=1)"
            losetup -d "$_loop" 2>/dev/null; return 1
        fi
        # Android owns /data; vold re-chmods, but init expects system:system 0771.
        chown system:system "$_dd" 2>/dev/null
        chmod 0771 "$_dd" 2>/dev/null
        log "FBE: /data is the encrypt image ($_loop)"
    fi

    # The crypto state/type (and the v1 flag when asked) for the container's
    # init, from the vendor overlay. "on post-fs", i.e. before vold at
    # post-fs-data. Mode 0644: init skips any .rc that is group/other-writable.
    mkdir -p "$_rc_dir" || return 1
    _tmp=$_rc_out.new
    {
        echo '# Written by waydroid-luneos-prepare (setup_fbe): tells the container its'
        echo '# /data is file-based-encrypted so vold runs FBE. See setup_fbe() there.'
        echo 'on post-fs'
        echo '    setprop ro.crypto.state encrypted'
        echo '    setprop ro.crypto.type file'
        [ "$WAYDROID_FBE_POLICY_VERSION" = 1 ] && echo '    setprop ro.crypto.volume.flags v1'
    } > "$_tmp" || { rm -f "$_tmp"; return 1; }
    if [ -f "$_rc_out" ] && cmp -s "$_tmp" "$_rc_out"; then
        rm -f "$_tmp"
    else
        chmod 0644 "$_tmp"
        mv -f "$_tmp" "$_rc_out" || { rm -f "$_tmp"; return 1; }
        log "FBE: wrote $_rc_out (policy v$WAYDROID_FBE_POLICY_VERSION)"
    fi
}

# ----------------------------------------------------------------- SELinux
#
# Load the Android image's SELinux policy on the host and let the container see
# selinuxfs, so Android's app domains can be genuinely enforced (for the KeyMint
# bridge - apps must not reach the raw HAL - and for on-device detectors). Off
# by default: without WAYDROID_SELINUX=1 the container runs with SELinux
# "Disabled", exactly as before.
#
# LuneOS has no libselinux and loads no policy of its own, so the host stays the
# unlabelled kernel domain. This mounts a PRIVATE selinuxfs on the host
# (/dev/.slload), writes the policy to its "load" node in ONE dd (the node
# rejects a chunked write - busybox "cat > load" fails EINVAL), and drops the
# flag file the patched lxc.py keys the container's /sys/fs/selinux mount on
# (0053-lxc-...). The container's own init does not load a policy (its Waydroid
# SELinux stubs are conditional on selinuxfs); the policy loaded here is what
# labels every container process, so it is loaded BEFORE the container starts -
# this whole script runs ahead of waydroid-container.service.
#
# enforce is left at 0 (permissive) here: the container must boot permissive
# because a fresh process forked before boot_completed aborts on the invisible
# binder MLS/credentials path. waydroid-selinux-enforce.service flips enforce to
# 1 after boot_completed when WAYDROID_SELINUX_ENFORCE=1, and back to 0 whenever
# the container stops, so a container restart always boots permissive again.
#
# The design (all non-app domains permissive, app sandboxes enforced) and the
# policy both live in the image, built from system/sepolicy's and vendor/extra/
# sepolicy's waydroid_enforcing.te. By default the policy is read from the
# device's own vendor.img, so this is device-agnostic; WAYDROID_SELINUX_POLICY
# overrides with an explicit file. Reversible: with WAYDROID_SELINUX unset the
# flag is removed and the private selinuxfs unmounted on the next prepare (the
# loaded policy itself only clears on reboot).
setup_selinux() {
    _sl=/dev/.slload
    _pol=

    _slmounted() { awk -v d="$_sl" '$2==d && $3=="selinuxfs"{f=1} END{exit !f}' /proc/mounts; }

    # Opted out: undo. Drop the flag so the container goes back to no selinuxfs,
    # and unmount our private view. The kernel's loaded policy itself only clears
    # on reboot; nothing enforces while enforce stays 0.
    if [ "$WAYDROID_SELINUX" != 1 ]; then
        _changed=0
        [ -e /run/waydroid-selinux ] && rm -f /run/waydroid-selinux && _changed=1
        if _slmounted; then umount "$_sl" 2>/dev/null && _changed=1; fi
        rm -f /run/waydroid-selinux-policy
        [ "$_changed" = 1 ] && log "SELinux off: container back to SELinux-disabled"
        return 0
    fi

    # The kernel must offer selinuxfs; without it there is nothing to load into.
    if ! grep -qw selinuxfs /proc/filesystems; then
        log "SELinux requested but this kernel has no selinuxfs - leaving it off"
        rm -f /run/waydroid-selinux
        return 0
    fi

    # Pick the policy. An explicit WAYDROID_SELINUX_POLICY wins (a device whose
    # deployed image predates the enforcing fragment points this at a rebuilt
    # policy). Otherwise read the image's own baked policy out of vendor.img with
    # debugfs - no per-device blob, and it always matches the running image.
    if [ -n "$WAYDROID_SELINUX_POLICY" ] && [ -r "$WAYDROID_SELINUX_POLICY" ]; then
        _pol=$WAYDROID_SELINUX_POLICY
    else
        if [ -n "$WAYDROID_SELINUX_POLICY" ]; then
            log "SELinux: WAYDROID_SELINUX_POLICY=$WAYDROID_SELINUX_POLICY not readable; trying the image"
        fi
        _cfg=/var/lib/waydroid/waydroid.cfg
        _images=$(sed -n 's/^images_path[[:space:]]*=[[:space:]]*//p' "$_cfg" 2>/dev/null)
        _vimg=${_images:-/var/lib/waydroid/images}/vendor.img
        _pol=/run/waydroid-selinux-policy
        if [ ! -f "$_vimg" ] || ! command -v debugfs >/dev/null 2>&1; then
            log "SELinux: no WAYDROID_SELINUX_POLICY and cannot read $_vimg - leaving it off"
            rm -f /run/waydroid-selinux "$_pol"
            return 0
        fi
        if ! debugfs -R "cat /etc/selinux/precompiled_sepolicy" "$_vimg" > "$_pol" 2>/dev/null \
                || [ ! -s "$_pol" ]; then
            log "SELinux: $_vimg has no /vendor/etc/selinux/precompiled_sepolicy - leaving it off"
            rm -f /run/waydroid-selinux "$_pol"
            return 0
        fi
    fi

    # The flag the container's lxc.py keys its selinuxfs mount on. MUST exist
    # before refresh_container_config regenerates the LXC config, hence this runs
    # in the first block, ahead of refresh_container_config.
    : > /run/waydroid-selinux

    # A private selinuxfs on the host to load the policy and toggle enforce,
    # without giving the LuneOS host a policy of its own.
    if ! _slmounted; then
        mkdir -p "$_sl" || return 1
        if ! mount -t selinuxfs selinuxfs "$_sl"; then
            log "SELinux: could not mount selinuxfs at $_sl"
            return 1
        fi
    fi

    # Load the policy in ONE write - the load node rejects a chunked write.
    if ! dd if="$_pol" of="$_sl/load" bs=4M 2>/dev/null; then
        log "SELinux: failed to load policy ($_pol)"
        return 1
    fi

    # Permissive until the container has booted; the enforce service flips it.
    echo 0 > "$_sl/enforce" 2>/dev/null
    log "SELinux: loaded policy from ${WAYDROID_SELINUX_POLICY:-image} (permissive; enforce deferred to boot_completed)"
}

# When WAYDROID_HIDE_ROM_PROFILE=1, present the Android build as a production
# "user" build and drop the LineageOS version marker, so an on-device profile
# detector sees neither a "userdebug" build type nor a custom-ROM version.
# Done by shadowing the two build.prop files that carry those values with edited
# copies in the system overlay: /system/build.prop (ro.build.type/ro.system.build.type
# -> user, ro.build.tags/ro.system.build.tags -> release-keys to match the image's
# already-spoofed fingerprint) and /system/product/etc/build.prop (drop
# ro.lineage.version). Editing the files init reads at boot keeps the native prop,
# getprop and the framework Build.* constants all in agreement (no source-mismatch
# signal). Regenerated from the CURRENT image every run so it survives an OTA, and
# removed again when the flag is off.
# Caveat: a "user" build makes Android run VintfObject.verifyBuildAtBoot(), which a
# "userdebug" build skips; if the container's VINTF manifests are incompatible this
# raises the "internal problem with your device" dialog. Validate on first boot;
# clear the flag to revert instantly.
hide_rom_profile() {
    cfg=/var/lib/waydroid/waydroid.cfg
    sysbp=/var/lib/waydroid/overlay/system/build.prop
    prodbp=/var/lib/waydroid/overlay/system/product/etc/build.prop
    if [ "${WAYDROID_HIDE_ROM_PROFILE:-0}" != 1 ]; then
        rm -f "$sysbp" "$prodbp" 2>/dev/null
        return 0
    fi
    [ -f "$cfg" ] || return 0
    img=$(sed -n 's/^images_path[[:space:]]*=[[:space:]]*//p' "$cfg")/system.img
    [ -e "$img" ] || { log "hide_rom_profile: no system.img"; return 0; }

    tmp=$(mktemp) || return 1
    if debugfs -R "cat /system/build.prop" "$img" 2>/dev/null > "$tmp" && [ -s "$tmp" ]; then
        mkdir -p "${sysbp%/*}"
        sed -e 's/^ro\.build\.type=.*/ro.build.type=user/' \
            -e 's/^ro\.system\.build\.type=.*/ro.system.build.type=user/' \
            -e 's/^ro\.build\.tags=.*/ro.build.tags=release-keys/' \
            -e 's/^ro\.system\.build\.tags=.*/ro.system.build.tags=release-keys/' \
            "$tmp" > "$sysbp"
        log "hide_rom_profile: shadowed /system/build.prop (user build, release-keys)"
    else
        log "hide_rom_profile: could not read /system/build.prop; skipped"
    fi

    if debugfs -R "cat /system/product/etc/build.prop" "$img" 2>/dev/null > "$tmp" && [ -s "$tmp" ]; then
        mkdir -p "${prodbp%/*}"
        sed -e '/^ro\.lineage\.version=/d' "$tmp" > "$prodbp"
        log "hide_rom_profile: shadowed /system/product/etc/build.prop (dropped ro.lineage.version)"
    else
        log "hide_rom_profile: could not read /system/product/etc/build.prop; skipped"
    fi
    rm -f "$tmp"
}

rc=0
# SELinux first: the flag it drops must be in place before
# refresh_container_config regenerates the LXC config (that is what adds the
# container's selinuxfs mount), and the policy before the container starts.
setup_selinux       || rc=1
alloc_binder_nodes  || rc=1
bind_images         || rc=1
copy_host_hal_libs  || rc=1
apply_netstats_fix  || rc=1
apply_notification_fix || rc=1
apply_keyboard_layout || rc=1
disable_external_camera || rc=1
disable_camera_provider || rc=1
limit_cached_apps   || rc=1
enable_hce          || rc=1
apply_flagsecure_fix || rc=1
serve_gnss          || rc=1
# Before refresh_container_config settles the overlay dirs; writes overlay files
# (like the shadow_jar fixes), not waydroid_base.prop, so it belongs in this group.
hide_rom_profile    || rc=1

# refresh_container_config runs "waydroid upgrade -o", which regenerates
# waydroid_base.prop from scratch. Every append below therefore has to happen
# after it, not before: with the prop setters running first, the journal showed
# ro.radio.noril and persist.waydroid.no_background_subsurface being written and
# then discarded about a second later in the same pass, so on sargo neither had
# ever actually reached the container - grep of the generated base prop came
# back empty on a fully booted device.
setup_host_gpu || rc=1
refresh_container_config || rc=1
keep_missing_namespaces || rc=1
restrict_host_binder || rc=1
pin_cpuset || rc=1
# After the config refresh so the overlay dirs are settled; before the container
# starts (this whole script runs ahead of waydroid-container.service).
setup_fbe           || rc=1

set_no_ril          || rc=1
set_no_background_subsurface || rc=1
set_no_secure_windows || rc=1
set_no_gl_preload   || rc=1
set_surfaceflinger_props || rc=1
set_machine_props   || rc=1
pin_resolution || rc=1
pick_gl_for_vmwgfx  || rc=1
exit $rc
