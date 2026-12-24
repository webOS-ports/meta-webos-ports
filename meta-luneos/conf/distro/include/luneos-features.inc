# Copyright (c) 2012-2013 LG Electronics, Inc.

# Keep in sync with setting in oe-core/meta/conf/distro/include/default-distrovars.inc
# TODO: Maybe change this to use "_remove" when it's introduced in bitbake

# Split some features to separate variables
# Remove argp (not used in OE anymore) and x11 (not needed for Open webOS)
WEBOS_DISTRO_FEATURES_DEFAULT = "\
  alsa ext2 irda largefile xattr \
"
WEBOS_DISTRO_FEATURES_OPENGL = "opengl"
# Remove x11
WEBOS_DISTRO_FEATURES_WINDOW_SYSTEM = "wayland"
WEBOS_DISTRO_FEATURES_BUSES = "pci"
WEBOS_DISTRO_FEATURES_USB = "usbhost usbgadget"
WEBOS_DISTRO_FEATURES_CONNECTIVITY = "bluetooth 3g wifi bluez5 nfc ipv6"
WEBOS_DISTRO_FEATURES_NETWORKING = "nfs zeroconf"
WEBOS_DISTRO_FEATURES_SECURITY = "seccomp"
WEBOS_DISTRO_FEATURES_EXTENDED = "webos-touch"

WEBOS_DISTRO_FEATURES_LD = "ld-is-lld"

WEBOS_DISTRO_FEATURES_INIT = "systemd usrmerge"

# wrynose replaced the backfill mechanism: DISTRO_FEATURES_BACKFILL and
# DISTRO_FEATURES_BACKFILL_CONSIDERED are gone, and DISTRO_FEATURES_DEFAULTS is
# now added on top of an explicit DISTRO_FEATURES assignment like the one below.
# Opting out is done with DISTRO_FEATURES_OPTED_OUT.
#
# scarthgap backfilled "pulseaudio sysvinit gobject-introspection-data ldconfig"
# and LuneOS opted out of sysvinit only, so pulseaudio, gobject-introspection-data
# and ldconfig were already in effect and are deliberately NOT opted out here.
#
# wrynose's DISTRO_FEATURES_DEFAULTS additionally brings in acl, debuginfod,
# ipv4, x11, vfat, ptest, multiarch and vulkan, none of which LuneOS had. Of
# those we refuse:
#   x11        - Open webOS is wayland-only; this file has removed x11 since 2012
#   ptest      - builds the test suites of every recipe that has them
#   multiarch  - unused, and it perturbs the sysroot layout
#   vulkan     - no LuneOS target has a Vulkan driver (a2xx/a3xx freedreno,
#                Mali Utgard); qtbase filters on this feature, so leaving it on
#                would silently enable a Qt backend nothing can run
#   debuginfod - pulls a debuginfod client into the image
# acl, ipv4 and vfat are left enabled: they are newly gained relative to
# scarthgap but harmless, and vfat matches what the machine configs already ask
# for in MACHINE_FEATURES.
#
# sysvinit and bluez4 are no longer listed here because neither exists in
# wrynose's defaults any more - systemd dropped SysV compatibility entirely.
DISTRO_FEATURES_OPTED_OUT += "x11 ptest multiarch vulkan debuginfod"

DISTRO_FEATURES = "\
  ${WEBOS_DISTRO_FEATURES_DEFAULT} \
  ${WEBOS_DISTRO_FEATURES_OPENGL} \
  ${WEBOS_DISTRO_FEATURES_WINDOW_SYSTEM} \
  ${WEBOS_DISTRO_FEATURES_BUSES} \
  ${WEBOS_DISTRO_FEATURES_USB} \
  ${WEBOS_DISTRO_FEATURES_CONNECTIVITY} \
  ${WEBOS_DISTRO_FEATURES_NETWORKING} \
  ${WEBOS_DISTRO_FEATURES_SECURITY} \
  ${WEBOS_DISTRO_FEATURES_LIBC} \
  ${WEBOS_DISTRO_FEATURES_LD} \
  ${WEBOS_DISTRO_FEATURES_INIT} \
  ${WEBOS_DISTRO_FEATURES_EXTENDED} \
"

# Enable adb support
DISTRO_FEATURES += "adb"

# Use vc4graphics for all raspberrypi MACHINEs
MACHINE_FEATURES:append:rpi = " vc4graphics"

# Debug access for a local developer build: "1" in local.conf, never for an
# image that is published or handed to anyone. It brings back what every image
# used to have:
#   - root with an empty password, accepted by sshd and the console
#     (luneos_image.bbclass);
#   - SSH on every interface, not only on the USB gadget (luneos_image.bbclass,
#     iptables_%.bbappend), still only while developer mode is on;
#   - the serial console login on machines that have one (e.g. the PinePhone's
#     ttyS0, meta-pine64-luneos);
#   - the unauthenticated debug shells of the initramfs, and busybox telnetd
#     (meta-smartphone, INITRAMFS_DEBUG_SHELL; a KERNEL_DEBUG_BOOT_TO_ADB = "1" debug
#     boot image of the Halium kernel recipes turns those on as well).
LUNEOS_DEBUG_ACCESS ??= "0"

# Root's SSH access, without LUNEOS_DEBUG_ACCESS (luneos_image.bbclass):
#   - keys only, except over the local link (the USB network, an emulator's NAT
#     address: LUNEOS_SSH_PASSWORD_ADDRESSES), where the password set in
#     Settings > Developer Mode works too;
#   - LUNEOS_SSH_AUTHORIZED_KEYS = "/path/to/id_ed25519.pub ...": public key files
#     on the build host built into root's authorized_keys. Empty by default;
#     never for an image that leaves your desk;
#   - on a running device, over adb: adb shell luneos-ssh-addkey < ~/.ssh/id_ed25519.pub
INITRAMFS_DEBUG_SHELL ?= "${@'1' if '1' in (d.getVar('LUNEOS_DEBUG_ACCESS'), d.getVar('KERNEL_DEBUG_BOOT_TO_ADB')) else '0'}"
