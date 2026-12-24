#!/bin/sh
# Put libgstdroid.so on the GStreamer plugin path, but only once the Android
# media services it needs are actually registered.
#
# libgstdroid dlopens the container's libdroidmedia.so, which reaches
# libstagefright's MediaCodecList and from there asks hwservicemanager for
# android.hardware.media.omx@1.0::IOmxStore. libhidl's getService() retries
# without a limit ("Waited one second for ... Waiting another..."), so on a
# Halium base that registers no such service the call never returns:
# gst-plugin-scanner hangs, the GStreamer registry is never written, and every
# GStreamer client blocks on the scan for as long as it lives. That includes
# surface-manager, which then never reaches sd_notify(READY=1) and is killed by
# its 90s Type=notify start timeout - a restart loop and a black screen, with
# nothing in its own log to say why.
#
# So the plugin ships outside the directory GStreamer scans by default and is
# only exposed here, after the container is up and the service answers.
#
# The environment is set on the systemd manager, so it reaches units started
# after this one - hence the ordering in gst-droid-gate.service. Anything
# already running keeps the environment it was started with.
#
# ls-hubd is one of those: it starts before this unit, and the bus services it
# launches on demand (Type=dynamic) inherit its environment, not the manager's.
# org.webosports.rtcengine therefore never saw droidcamsrc, counted no cameras,
# and the Phone app hid the camera button on every video call. The same
# variables go to ENVFILE as well, for gst-droid-env, which such a service's
# Exec= line runs it through.

PLUGINDIR="@GST_DROID_PLUGINDIR@"
ENVFILE="@GST_DROID_ENVFILE@"
SERVICE="android.hardware.media.omx@1.0::IOmxStore/default"

if [ ! -e "${PLUGINDIR}/libgstdroid.so" ]; then
    echo "gst-droid-gate: ${PLUGINDIR}/libgstdroid.so is missing, nothing to enable"
    exit 0
fi

# The OMX service registers a few seconds after the container's init starts its "main" class, which
# is after this unit would otherwise have asked. Wait for it, but only on a device whose container
# actually defines a media codec service, so a device without one does not pay for the wait.
omx_up() {
    binder-ping -d /dev/hwbinder "${SERVICE}" >/dev/null 2>&1
}

# One budget for both waits (this one and the camera service's below), so the two together stay
# inside the unit's TimeoutStartSec.
WAIT="${GST_DROID_GATE_WAIT:-30}"
START=$(date +%s)
waited() {
    [ $(( $(date +%s) - START )) -ge "${WAIT}" ]
}

if ! omx_up && getprop 2>/dev/null | grep -qiE '^\[init\.svc\.[^]]*(omx|mediacodec|media\.codec)'; then
    while ! waited && ! omx_up; do
        sleep 1
    done
fi

# The unbounded wait only happens for a service some VINTF manifest declares:
# hwservicemanager answers at once for one that nobody declares. A vendor that
# ships Codec2 and no OMX at all (the BraX3's Android 16 MediaTek vendor:
# android.hardware.media.c2 only, IOmxStore in no manifest, only in the
# system's compatibility matrices) therefore loads gst-droid without hanging -
# measured there, gst-inspect-1.0 droidcamsrc returned in 2 s - and needs it
# for droidcamsrc. Compatibility matrices list what a framework may use, not
# what a device provides, so only manifests count.
omx_declared() {
    for d in /vendor/etc/vintf /odm/etc/vintf \
             /android/vendor/etc/vintf /android/odm/etc/vintf \
             /android/system/etc/vintf /android/system_ext/etc/vintf \
             /android/product/etc/vintf; do
        [ -d "$d" ] || continue
        for f in "$d"/manifest.xml "$d"/manifest_*.xml "$d"/manifest/*.xml; do
            [ -f "$f" ] && grep -q 'android.hardware.media.omx' "$f" && return 0
        done
    done
    return 1
}

REASON=""
if omx_up; then
    REASON="${SERVICE} is registered"
elif ! omx_declared; then
    REASON="no VINTF manifest declares android.hardware.media.omx, so nothing can wait for it"
fi

if [ -n "${REASON}" ]; then
    # Preserve an existing GST_PLUGIN_PATH rather than clobbering it, and do
    # not append twice if this unit is restarted: the value set below is
    # inherited by everything systemd starts afterwards, this script included.
    case ":${GST_PLUGIN_PATH}:" in
        *":${PLUGINDIR}:"*) NEW="${GST_PLUGIN_PATH}" ;;
        ::)                 NEW="${PLUGINDIR}" ;;
        *)                  NEW="${GST_PLUGIN_PATH}:${PLUGINDIR}" ;;
    esac
    # A registry of their own for the processes that get the extended path. Units
    # started before this point keep the default path, and both groups shared one
    # registry file, so whichever loaded GStreamer next found it built for the
    # other plugin set and rescanned everything: on the TouchPad gst-plugin-scan
    # ran again and again through the 30 seconds after the UI came up, reading
    # every plugin from flash while WebAppMgr was starting.
    CACHE=$(systemctl show-environment 2>/dev/null | sed -n 's/^XDG_CACHE_HOME=//p')
    [ -n "${CACHE}" ] || CACHE="${XDG_CACHE_HOME:-${HOME:-/root}/.cache}"
    # GStreamer remembers a plugin that failed to load, and tries it again only when its file changes. But
    # whether gst-droid loads depends on the Android side: on the Meizu M6T it failed once, before that was
    # complete, and droidcamsrc then stayed unknown for good. A registry without it is of no use here.
    REGISTRY="${CACHE}/gstreamer-1.0/registry-droid.bin"
    if [ -f "${REGISTRY}" ] && ! grep -q droidcamsrc "${REGISTRY}"; then
        echo "gst-droid-gate: gst-droid is missing from ${REGISTRY}, having it rebuilt"
        rm -f "${REGISTRY}"
    fi
    # gst-droid's AAC elements, out of the running. They rank PRIMARY+1, so
    # decodebin and encodebin take them over FFmpeg's, and neither works:
    # droidadec fails to start on the TouchPad (every AAC file, mono or
    # stereo, 44.1 or 48 kHz: "Failed to start the decoder"), and on the
    # mindphone (Android 16, no ResourceManagerService: Halium disables
    # mediaserver and the vendor ships none) MediaCodec refuses to create the
    # codec and droidmedia then crashes the process, so no file with AAC
    # sound plays at all; droidaenc fails the same way, so AAC recording
    # fails. FFmpeg decodes AAC for next to nothing. avenc_aac comes up
    # ranked NONE, and Qt Multimedia only offers encoders ranked MARGINAL or
    # higher, so it is raised to take droidaenc's place. The video elements
    # keep their rank.
    RANKS="droidadec:NONE,droidaenc:NONE,avenc_aac:PRIMARY"
    case ",${GST_PLUGIN_FEATURE_RANK}," in
        *",${RANKS},"*) ;;
        ,,) GST_PLUGIN_FEATURE_RANK="${RANKS}" ;;
        *)  GST_PLUGIN_FEATURE_RANK="${GST_PLUGIN_FEATURE_RANK},${RANKS}" ;;
    esac
    # The same trap as the OMX one, through droidcamsrc: its class_init counts the cameras, the
    # count asks Android's media.camera, and libcamera_client waits for that service without a
    # limit. class_init runs in gst-plugin-scanner, so where media.camera never registers the
    # scan hangs and surface-manager with it. It never registers on a device whose adaptation
    # says it has no camera (deviceinfo_has_camera="false"): start-android-hals.sh keeps the
    # camera HAL down there, and minimediaservice, which hosts media.camera, then fails to
    # start. The MindPhone sat on its boot logo for that after a reflash. GST_DROID_NO_CAMERA
    # (0030) makes droidcamsrc report no cameras without asking; for its consumers that is
    # the same as a device without any.
    NO_CAMERA_MARKER=/run/luneos-device/no-camera
    camera_up() {
        binder-ping -d /dev/binder media.camera >/dev/null 2>&1
    }
    NO_CAMERA=""
    if [ -e "${NO_CAMERA_MARKER}" ]; then
        NO_CAMERA="the device has no camera (${NO_CAMERA_MARKER})"
    else
        while ! waited && ! camera_up; do
            sleep 1
        done
        camera_up || NO_CAMERA="media.camera did not register within ${WAIT}s"
    fi
    CAMERA_ENV=""
    if [ -n "${NO_CAMERA}" ]; then
        CAMERA_ENV="GST_DROID_NO_CAMERA=1"
        echo "gst-droid-gate: ${NO_CAMERA}; droidcamsrc will report no cameras"
    else
        systemctl unset-environment GST_DROID_NO_CAMERA
    fi
    # How droidvenc lays out raw frames for the hardware encoder (0031). Its default, rows of a
    # multiple of 128 bytes and a luma plane of a multiple of 32 rows, is what Qualcomm's encoder
    # reads. MediaTek's (the q25's c2.mtk.avc.encoder, alignment 16x8) keeps to the stride it is
    # told and its input buffers are no larger, so a padded frame is refused: only 640x480, which
    # needs no padding, encoded there, and a video call sent no picture at any other size.
    ALIGN_ENV=""
    case "$(getprop ro.soc.manufacturer 2>/dev/null)" in
        [Mm][Ee][Dd][Ii][Aa][Tt][Ee][Kk]) ALIGN_ENV="GST_DROID_VENC_RAW_ALIGN=16x16" ;;
    esac
    if [ -z "${ALIGN_ENV}" ]; then
        systemctl unset-environment GST_DROID_VENC_RAW_ALIGN
    fi
    systemctl set-environment "GST_PLUGIN_PATH=${NEW}" \
        "GST_REGISTRY=${CACHE}/gstreamer-1.0/registry-droid.bin" \
        "GST_PLUGIN_FEATURE_RANK=${GST_PLUGIN_FEATURE_RANK}" ${CAMERA_ENV} ${ALIGN_ENV}
    # Written aside and moved in place, so gst-droid-env never reads half a file.
    mkdir -p "$(dirname "${ENVFILE}")"
    {
        echo "GST_PLUGIN_PATH='${NEW}'"
        echo "GST_REGISTRY='${CACHE}/gstreamer-1.0/registry-droid.bin'"
        echo "GST_PLUGIN_FEATURE_RANK='${GST_PLUGIN_FEATURE_RANK}'"
        if [ -n "${CAMERA_ENV}" ]; then echo "GST_DROID_NO_CAMERA='1'"; fi
        if [ -n "${ALIGN_ENV}" ]; then echo "GST_DROID_VENC_RAW_ALIGN='${ALIGN_ENV#*=}'"; fi
    } > "${ENVFILE}.new" && mv -f "${ENVFILE}.new" "${ENVFILE}"
    # GStreamer writes its registry 0600, and XDG_CACHE_HOME is the same root-owned directory for
    # every user, so the media services (umediaserver, mediaindexer, mediacontroller and each
    # g-media-pipeline, all running as "media") could neither read it nor write their own: every
    # one of them rescanned every plugin in memory each time it started. A valid registry only has
    # to be readable to be used; nothing in it is private.
    chmod 0644 "${CACHE}"/gstreamer-1.0/registry*.bin 2>/dev/null
    echo "gst-droid-gate: ${REASON}, added ${PLUGINDIR} to GST_PLUGIN_PATH"
else
    rm -f "${ENVFILE}"
    echo "gst-droid-gate: ${SERVICE} is not registered; leaving gst-droid out of the"
    echo "gst-droid-gate: plugin path. Hardware codecs and droidcamsrc are unavailable,"
    echo "gst-droid-gate: but GStreamer clients will not hang scanning for them."
fi

exit 0
