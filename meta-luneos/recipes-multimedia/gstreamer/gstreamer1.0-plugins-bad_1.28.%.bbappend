# Copyright (c) 2018-2023 LG Electronics, Inc.

EXTENDPRAUTO:append = "webos7"

# Remove rsvg because that's the only thing pulling librsvg -> cargo-native -> rust-native into our images
# and Tofee's builder takes 2h+ to build it
PACKAGECONFIG:remove = "rsvg"
PACKAGECONFIG:append = " v4l2codecs"
# meta-rockchip appends v4l2codecs as well when ENABLE_STATELESS_VPU_GST is set,
# which its SoC includes default to "1". Enabled here for every machine
# already, that only lists it twice on the Rockchip machines: the same build,
# but a different task hash, so pinephonepro would build its own plugins-bad.
ENABLE_STATELESS_VPU_GST = "0"

# The zbar element decodes barcodes out of a video stream, which is how the
# eSIM settings page reads an operator's QR activation code. Nothing else on
# the image can decode a QR - libqrencode only writes them.
PACKAGECONFIG:append = " zbar"

# srtpenc and srtpdec, for the audio of Teams and Signal calls (the call media engines in
# luneos-synergy-connectors). libsrtp is built with OpenSSL for the GCM ciphers both use.
PACKAGECONFIG:append = " srtp"

# voamrwbenc, the AMR-WB encoder, for VoLTE/VoWiFi calls handled on the host
# (luneos-imsd); the decoder and AMR-NB come from plugins-good.
PACKAGECONFIG:append = " voamrwbenc"

FILESEXTRAPATHS:prepend := "${THISDIR}/${BPN}:"
SRC_URI:append = " \
    file://0004-waylandsink-make-wl_subcompositor-optional.patch;striplevel=3 \
    file://0005-h264parse-resolution-changed-event-support.patch;striplevel=3 \
    file://0006-fix-Webex-meeting-Participant-video-screen-is-gray.patch;striplevel=3 \
"
