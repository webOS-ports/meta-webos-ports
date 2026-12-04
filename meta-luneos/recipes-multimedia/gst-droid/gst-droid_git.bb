SUMMARY = "GStreamer elements for Android cameras and codecs via droidmedia"
DESCRIPTION = "droidcamsrc, droiddec/droidenc and droideglsink from \
SailfishOS. Talks to the Android-side droidmedia services (camera_service, \
minimediaservice) in the Halium container through the droidmedia hybris \
glue, giving GStreamer - and thus Qt 6 Multimedia's gstreamer backend - \
access to the vendor camera HAL and hardware codecs. Optional per-device \
tuning is read from ${sysconfdir}/gst-droid/gstdroidcamsrcquirks.conf and \
gstdroidcodec.conf (ship those via luneos-device-config)."
HOMEPAGE = "https://github.com/sailfishos/gst-droid"
LICENSE = "LGPL-2.1-only"
LIC_FILES_CHKSUM = "file://COPYING;md5=4fbd65380cdd255951079008b364516c"

DEPENDS = " \
    gstreamer1.0 \
    gstreamer1.0-plugins-base \
    gstreamer1.0-plugins-bad \
    nemo-gst-interfaces \
    droidmedia \
    libexif \
    orc \
    virtual/egl \
"
# libdroidmedia.a is linked in statically and dlopens the libhybris linker at
# runtime to reach the Android-side libdroidmedia.so.
RDEPENDS:${PN} += "libhybris"

# Depends on droidmedia/libhybris which have this restriction.
COMPATIBLE_MACHINE = "^halium$"
# Not MACHINE_ARCH: per-device tuning is read at runtime from
# ${sysconfdir}/gst-droid/, which luneos-device-config ships, so the machines
# of a tune share one build. A machine whose bbappend installs files of its own
# sets PACKAGE_ARCH:<machine> = "${MACHINE_ARCH}" there. (sargo's
# camera-heal.conf is luneos-device-config's sparse file, not a bbappend's.)

PV = "0.20260508+git"
PR = "r7"
SRCREV = "e5152aee90dbb9b81c6bc45073b1fa86fc0c4194"
SRC_URI = "git://github.com/sailfishos/gst-droid.git;branch=master;protocol=https \
    file://0001-droidcamsrc-allow-recorder-video-in-raw-preview.patch \
    file://0002-droidcamsrc-runtime-idr-and-bitrate.patch \
    file://0003-droidcamsrc-set-recording-hint-in-video-mode.patch \
    file://0004-droidcamsrc-keep-raw-preview-during-recorder-recording.patch \
    file://0005-droidcamsrc-send-the-zoom-index-and-int-jpeg-quality.patch \
    file://0006-droidvdec-do-not-take-the-stream-lock-again-in-drain.patch \
    file://0007-droidvdec-add-the-crop-and-video-metas-only-to-a-writable-buffer.patch \
    file://0008-droidvdec-stop-the-codec-and-its-task-before-freeing.patch \
    file://0009-droidcodec-check-the-size-of-codec_data-and-ADTS-fra.patch \
    file://0010-droidmediabuffer-do-not-read-past-the-format-table-a.patch \
    file://0011-droidcamsrc-build-the-video-caps-without-a-nested-fu.patch \
    file://0012-droidcodec-check-output-buffer-allocations-and-buffe.patch \
    file://0013-droid-free-buffer-pool-configs-and-skip-allocation-e.patch \
    file://0014-droidcamsrcexif-call-the-glib-allocators-through-wra.patch \
    file://0015-wrappedmemory-return-NULL-from-wrap-for-another-allo.patch \
    file://0016-droidvdec-check-the-decoded-frame-before-converting-.patch \
    file://0017-tests-add-unit-tests-for-the-codec-parsers-and-the-m.patch \
    file://0018-droidcamsrc-report-the-latency-in-nanoseconds.patch \
    file://0019-droidbufferpool-do-not-leak-the-allocator-of-each-co.patch \
    file://0020-droidbufferpool-move-a-queue-buffer-s-memory-to-a-ne.patch \
    file://0021-droidvenc-do-not-leave-the-codec-callbacks-uninitial.patch \
    file://0022-droidvenc-encode-raw-NV12-frames-from-system-memory.patch \
    file://0023-droidvenc-read-codec-config-and-key-frames-from-the-.patch \
    file://0024-droidvenc-copy-raw-frames-into-the-layout-the-hardwa.patch \
    file://0025-droidcamsrc-finish-a-capture-before-the-picture-goes.patch \
    file://0026-droidcamsrc-close-the-camera-outside-the-device-lock.patch \
    file://0027-droidcamsrc-do-not-wait-without-limit-when-stopping-.patch \
    file://0028-droidcamsrc-stop-a-running-recording-before-the-came.patch \
    file://0029-droidcamsrc-stop-the-preview-outside-the-device-lock.patch \
    file://0030-droidcamsrc-let-the-environment-say-there-are-no-cameras.patch \
    file://0031-droidvenc-let-the-environment-set-the-raw-frame-alig.patch \
    file://gst-droid-gate.sh \
    file://gst-droid-env.sh \
    file://gst-droid-gate.service \
    file://camera-droid-heal.sh \
    file://camera-droid-heal.service \
"

inherit meson pkgconfig systemd

# libgstdroid must not sit in the directory GStreamer scans by default.
#
# It dlopens the container's libdroidmedia.so, which reaches libstagefright's
# MediaCodecList and asks hwservicemanager for
# android.hardware.media.omx@1.0::IOmxStore. libhidl's getService() retries
# forever, so on a Halium base that registers no such service - tissot-halium's
# halium-luneos-9.0 image ships no OMX service at all, and its minimediaservice
# has no OMX support - gst-plugin-scanner hangs and takes every GStreamer client
# with it, surface-manager included: it never reaches sd_notify(READY=1), its
# Type=notify start times out, and the device sits in a compositor restart loop
# showing a black screen.
#
# Devices whose Android side does provide the service get the plugin as before,
# via gst-droid-gate.service. The cost of guessing wrong in this direction is
# only the loss of hardware codecs; guessing wrong in the other direction costs
# the whole UI, so the plugin stays gated rather than gating on a machine list.
GST_DROID_PLUGINDIR = "${libdir}/gstreamer-1.0-gated"

CAMERA_DROID_HEAL_CONF = "${sysconfdir}/gst-droid/camera-heal.conf"

# What the gate decided, for gst-droid-env: the bus services ls-hubd launches never see the
# environment the gate gives the systemd manager (see gst-droid-gate.sh).
GST_DROID_ENVFILE = "/run/gst-droid/environment"

do_install:append() {
    install -d ${D}${GST_DROID_PLUGINDIR}
    mv ${D}${libdir}/gstreamer-1.0/libgstdroid.so ${D}${GST_DROID_PLUGINDIR}/
    rmdir ${D}${libdir}/gstreamer-1.0 2>/dev/null || true

    install -d ${D}${bindir}
    install -m 0755 ${UNPACKDIR}/gst-droid-gate.sh ${D}${bindir}/
    sed -i -e "s|@GST_DROID_PLUGINDIR@|${GST_DROID_PLUGINDIR}|" \
        -e "s|@GST_DROID_ENVFILE@|${GST_DROID_ENVFILE}|" \
        ${D}${bindir}/gst-droid-gate.sh

    install -m 0755 ${UNPACKDIR}/gst-droid-env.sh ${D}${bindir}/gst-droid-env
    sed -i -e "s|@GST_DROID_ENVFILE@|${GST_DROID_ENVFILE}|" ${D}${bindir}/gst-droid-env

    install -m 0755 ${UNPACKDIR}/camera-droid-heal.sh ${D}${bindir}/
    sed -i -e "s|@GST_DROID_PLUGINDIR@|${GST_DROID_PLUGINDIR}|" \
        -e "s|@HEAL_CONF@|${CAMERA_DROID_HEAL_CONF}|" \
        ${D}${bindir}/camera-droid-heal.sh

    install -d ${D}${systemd_system_unitdir}
    install -m 0644 ${UNPACKDIR}/gst-droid-gate.service ${D}${systemd_system_unitdir}/
    install -m 0644 ${UNPACKDIR}/camera-droid-heal.service ${D}${systemd_system_unitdir}/
    sed -i -e "s|@BINDIR@|${bindir}|" \
        ${D}${systemd_system_unitdir}/gst-droid-gate.service \
        ${D}${systemd_system_unitdir}/camera-droid-heal.service
    sed -i -e "s|@HEAL_CONF@|${CAMERA_DROID_HEAL_CONF}|" \
        ${D}${systemd_system_unitdir}/camera-droid-heal.service
}

# binder-ping, used by the gate to ask hwservicemanager whether the OMX service
# is registered, comes from libgbinder-tools.
RDEPENDS:${PN} += "libgbinder-tools"

SYSTEMD_SERVICE:${PN} = "gst-droid-gate.service camera-droid-heal.service"

FILES:${PN} += "${GST_DROID_PLUGINDIR}/libgstdroid.so"
