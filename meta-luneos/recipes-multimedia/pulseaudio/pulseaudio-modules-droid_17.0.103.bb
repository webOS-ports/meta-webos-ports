SUMMARY = "PulseAudio Droid HAL modules (Android 11 and newer)"
DESCRIPTION = "The mer-hybris droid modules for Android 11 and newer, as forked \
by Droidian. The other recipe next to this one builds the jb2q variant of the \
same modules, which covers Android 4.1 to 10; upstream splits them because the \
audio HAL and its configuration changed too much to keep in one tree. Machines \
pick one with PREFERRED_VERSION_pulseaudio-modules-droid."
LICENSE = "LGPL-2.1-only"
LIC_FILES_CHKSUM = "file://COPYING;md5=f294906e6e4eac9d917503a0bbd139b4"

# libtool for libltdl and expat are new next to the jb2q recipe: the meson
# build looks both up directly (cc.find_library("ltdl"), dependency("expat")).
DEPENDS += "pulseaudio pulseaudio-pulsecore-private-headers libhybris virtual/android-headers dbus udev libevdev expat libtool"

PACKAGE_ARCH = "${MACHINE_ARCH}"

# Depends on libhybris which has this restriction
COMPATIBLE_MACHINE = "^halium$"

# Upstream numbers these <pulseaudio major.minor>.<module version>, so this is
# module version 103 built against PulseAudio 17.0. Keeping that scheme means
# the version says which PulseAudio the modules will actually load into - see
# the .tarball-version note below.
MODULE_VERSION = "17.0.103"
PV = "${MODULE_VERSION}+git"
SRCREV = "935726a4390dd61a81336a4185ed7fc4ea915699"

FILESEXTRAPATHS:prepend := "${THISDIR}/pulseaudio-modules-droid-modern:"

SRC_URI = "git://github.com/droidian/pulseaudio-modules-droid-modern.git;branch=droidian;protocol=https \
    file://0001-modules-declare-the-PulseAudio-version-we-build-agai.patch \
    file://0002-droid-util-fall-back-to-set_parameters-without-audio.patch \
    file://0003-droid-util-do-not-pass-audio_source_t-where-uint32_t.patch \
    file://0004-module-droid-card-guard-park_profile-against-a-null.patch \
    file://0005-droid-extevdev-a-microphone-switch-alone-is-a-headset.patch \
    file://0006-card-notify-audio-HAL-about-headphone-headset-connec.patch \
    file://0007-module-droid-card-announce-a-plugged-in-jack-at-start-up.patch \
    file://0008-droid-util-pick-a-mix-port-for-the-in-call-input-nev.patch \
    file://0009-module-droid-card-never-start-in-a-virtual-profile.patch \
    file://0010-droid-util-speaker-and-wired-at-once-for-ringing-wit.patch \
    file://0011-module-droid-fm-play-the-FM-tuner-through-a-direct-a.patch \
    file://0012-module-droid-fm-read-the-output-device-from-the-prim.patch \
    file://0013-common-handle-HAL-profiles-with-different-PCM-format.patch \
    file://0014-common-add-AIDL-audio-HAL-support-using-libgbinder.patch \
    file://0015-droid-util-keep-stereo-outputs-stereo-after-opening-.patch \
    file://0016-droid-util-send-voice-call-device-patches-to-the-AID.patch \
    file://0017-droid-util-wait-for-IModule-default-only-with-backen.patch \
    file://0018-aidl-convert-output-IO-flags-to-and-from-the-legacy-.patch \
    file://0019-aidl-open-streams-with-at-least-the-patch-s-minimum-.patch \
    file://0020-droid-sink-do-not-replay-audio-after-a-short-write.patch \
    file://0021-aidl-keep-the-AudioChannelLayout-tag-and-convert-it-.patch \
    file://0022-aidl-look-ports-up-by-their-AIDL-id-not-their-name.patch \
    file://0023-aidl-open-streams-on-the-ports-droid-util-chose.patch \
    file://0024-aidl-reopen-a-stream-after-it-failed-instead-of-fail.patch \
    file://0025-aidl-do-not-turn-unknown-sample-formats-into-S16.patch \
    file://0026-aidl-refuse-an-open-with-the-HAL-s-suggested-config.patch \
    file://0027-aidl-bound-the-port-and-route-counts-by-the-reply-si.patch \
    file://0028-aidl-format-the-voice_volume-parameter-without-the-l.patch \
    file://0029-aidl-do-not-hold-setHwVolume-behind-a-burst.patch \
    file://0030-aidl-map-LE-audio-eARC-line-and-group-devices-to-the.patch \
    file://0031-gbinder-eventloop-free-pending-timer-events-at-teard.patch \
    file://0032-aidl-declare-the-wrapper-s-float-setters-with-FP_ATT.patch \
    file://0033-aidl-fix-the-warnings-in-the-AIDL-code.patch \
    file://0034-aidl-do-not-convert-IO-flags-that-could-not-be-read.patch \
    file://0035-aidl-restart-PulseAudio-when-the-audio-HAL-dies.patch \
"

# 0013-0014: AIDL audio HAL backend over libgbinder
# (mer-hybris/pulseaudio-modules-droid#145, NotKit), for vendors that ship
# only android.hardware.audio.core (Android 14+ AIDL-only, e.g. the Pixel
# 9a). 0015-0020: fixes from auditing it, posted on that PR; 0021-0035:
# the audit's remaining items (channel layouts, port selection, reopening
# failed streams and the minor ones), not posted yet. The backend
# needs libgbinder's FMQ descriptor import (libgbinder 0002-0005), so it is
# built only where the vendor needs it; everywhere else the build is
# unchanged. droid-audio-config-gen passes backend=aidl when the vendor has
# no policy XML but declares the AIDL HAL.
PACKAGECONFIG ??= ""
PACKAGECONFIG:append:tegu = " aidl"
PACKAGECONFIG:append:tokay = " aidl"
PACKAGECONFIG[aidl] = "-Daidl=enabled,-Daidl=disabled,libgbinder glib-2.0"

inherit meson pkgconfig

# Upstream's autotools --with-module-dir.
EXTRA_OEMESON = "-Dmodlibexecdir=${libdir}/pulseaudio/modules"

# meson.build gets the project version by running git-version-gen, which wants
# either a .tarball-version or a git checkout with matching tags. Neither is
# guaranteed here, and without one the configure aborts outright, so write the
# file ourselves the way the upstream deb and rpm packaging both do.
do_configure:prepend() {
    echo "${MODULE_VERSION}" > ${S}/.tarball-version
}

FILES:${PN} += "${libdir}/pulseaudio/modules/*.so"
FILES:${PN}-dev += "${libdir}/pulseaudio/modules/*.la"
FILES:${PN}-staticdev += "${libdir}/pulseaudio/modules/*.a"

# pulse's groups (audio, and input on Halium for droid-extevdev) are set in
# pulseaudio_%.bbappend: this recipe does not inherit useradd, so a GROUPMEMS_PARAM here does
# nothing.
