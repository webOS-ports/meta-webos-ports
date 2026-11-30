SUMMARY = "PulseAudio Droid HAL modules (Android 10 and older)"
DESCRIPTION = "The jb2q variant of the mer-hybris droid modules, covering \
Android 4.1 to 10 - despite the repository name, droidian/pulseaudio-modules-droid \
is the fork of mer-hybris/pulseaudio-modules-droid-jb2q. Android 11 and newer \
are served by the recipe next to this one, which builds the -modern fork. \
Machines pick one with PREFERRED_VERSION_pulseaudio-modules-droid."
LICENSE = "LGPL-2.1-only"
LIC_FILES_CHKSUM = "file://COPYING;md5=f294906e6e4eac9d917503a0bbd139b4"

DEPENDS += "pulseaudio pulseaudio-pulsecore-private-headers libhybris virtual/android-headers dbus udev libevdev"

PACKAGE_ARCH = "${MACHINE_ARCH}"

# Depends on libhybris which has this restriction
COMPATIBLE_MACHINE = "^halium$"

PV = "17.0.88+git"
SRCREV = "894f8da11f8335b09e336c599affbfc7d5fab536"

SRC_URI = "git://github.com/droidian/pulseaudio-modules-droid.git;branch=bookworm;protocol=https \
    file://0001-module-droid-use-PA_MAJORMINOR-as-PA_MODULE_VERSION-.patch \
    file://0001-conversion-split-XML-list-values-on-spaces-as-well-a.patch \
    file://0001-droid-util-convert-audio-source-through-a-uint32_t-te.patch \
    file://0002-module-droid-card-guard-park_profile-against-a-null.patch \
    file://0003-module-droid-fm-play-the-FM-tuner-through-the-audio-.patch \
    file://0004-module-droid-fm-read-the-output-device-from-the-prim.patch \
    file://0005-droid-sink-suspend-around-a-port-change-while-playin.patch \
    file://0006-module-droid-card-start-on-a-real-profile-when-a-vir.patch \
"

EXTRA_OECONF = "--with-module-dir=${libdir}/pulseaudio/modules"

# inherit webos_ports_fork_repo
inherit autotools pkgconfig

FILES:${PN} += "${libdir}/pulseaudio/modules/*.so"
FILES:${PN}-dev += "${libdir}/pulseaudio/modules/*.la"
FILES:${PN}-staticdev += "${libdir}/pulseaudio/modules/*.a"

# pulse's groups (audio, and input on Halium for droid-extevdev) are set in
# pulseaudio_%.bbappend: this recipe does not inherit useradd, so a GROUPMEMS_PARAM here does
# nothing.
