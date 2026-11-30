FILESEXTRAPATHS:prepend := "${THISDIR}/${PN}:"
PACKAGECONFIG:append = " libv4l2"

# vp8enc and vp8dec (libvpx), for the video of Signal calls: RingRTC offers only VP8 in 1:1 calls.
PACKAGECONFIG:append = " vpx"

# amrnbenc/amrnbdec and amrwbdec (opencore-amr), for VoLTE/VoWiFi calls handled on the host
# (luneos-imsd): IMS voice is AMR-WB or AMR (TS 26.114). The AMR-WB encoder is voamrwbenc in
# plugins-bad.
PACKAGECONFIG:append = " amrnb amrwb"

SRC_URI += "file://0001-gst_v4l2_fill_lists-abort-if-type-is-invalid.patch"

# A sink opened after PulseAudio was restarted must not be handed the context
# to the old daemon that a paused player in the same process still holds.
SRC_URI += "file://0002-pulsesink-do-not-hand-out-a-shared-context-whose-server-went-away.patch"


# Halium devices capture and decode through gst-droid (droidcamsrc, droidvdec/venc); nothing there
# uses the v4l2 plugin - luneos-rtc-engine already drops its v4l2 recommends on halium. Built with
# -Dv4l2-probe=true it declares a dependency on the /dev/video* nodes, and on the HP TouchPad
# /dev/video20 (the legacy msm_v4l2 node) is recreated with a new mtime every boot, so the registry
# was invalidated and the plugin rescanned - probing the device - on every boot. Mainline-kernel
# machines keep it: there it is the camera and codec path.
PACKAGECONFIG:remove:halium = "v4l2 libv4l2"
