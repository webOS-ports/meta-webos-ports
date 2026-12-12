SUMMARY = "Distribution specific configuration for Pulseaudio"
LICENSE = "MIT"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/MIT;md5=0835ade698e0bcf8506ecda2f7b4f302"

PACKAGE_ARCH = "${MACHINE_ARCH}"

# Nothing but local files, so nothing ever lands in the default
# S = "${UNPACKDIR}/${BP}" and do_unpack warns about it.
S = "${UNPACKDIR}"

# /etc/default/pulseaudio.conf used to be installed here purely to set
# PULSE_SCRIPT=/etc/pulse/webos-system.pa, but nothing ever read that variable --
# pulseaudio.service's ExecStart names the script directly now, so the file had no
# remaining content or purpose.
# webos-virtual-devices.pa is deliberately not per-machine: the names it declares
# have to match module-palm-policy's virtualsinkmap[]/virtualsourcemap[], which is
# the same everywhere, and a missing one aborts pulseaudio rather than degrading.
# Machine-specific webos-system.pa files include it.
SRC_URI = " \
    file://webos-system.pa \
    file://webos-virtual-devices.pa \
    file://droid-audio-config-gen \
    file://60-webos-voip.conf \
"

# Which sink webos-system.pa remaps pcm_output onto. sink.primary_output is right
# nearly everywhere; a machine whose HAL gives that output a very small FAST
# buffer can point at a deeper one instead - athena underruns audibly on 384-frame
# periods where deep_buffer runs 1920. Set it from the machine .conf rather than
# copying the whole of webos-system.pa for one word.
WEBOS_PCM_OUTPUT_MASTER ?= "sink.primary_output"
# And the source webos-system.pa remaps pcm_input onto.
WEBOS_PCM_INPUT_MASTER ?= "source.primary_input"

# Arguments for module-bluetooth-discover. Elsewhere PulseAudio's defaults
# (headset=native, which registers HSP and the HFP audio gateway itself).
# On Halium a call reaches a hands-free headset through oFono's hfp_ag_bluez5,
# audiod (its audio agent, holding the SCO link) and the Android HAL (which
# moves the audio), so PulseAudio must leave HFP alone: no native HFP or HSP
# gateway, and not oFono's agent either. enable_native_hsp_hs has to be given:
# it defaults to the opposite of enable_native_hfp_hf. A2DP is not affected.
WEBOS_PA_BLUETOOTH_DISCOVER_ARGS ?= ""
WEBOS_PA_BLUETOOTH_DISCOVER_ARGS:halium ?= "headset=native enable_native_hfp_hf=false enable_native_hsp_hs=false"

do_install() {
    install -d ${D}${sysconfdir}/pulse
    install -m 0644 ${UNPACKDIR}/webos-system.pa ${D}${sysconfdir}/pulse/
    install -m 0644 ${UNPACKDIR}/webos-virtual-devices.pa ${D}${sysconfdir}/pulse/

    sed -i -e 's|@PCM_OUTPUT_MASTER@|${WEBOS_PCM_OUTPUT_MASTER}|g' \
           -e 's|@PCM_INPUT_MASTER@|${WEBOS_PCM_INPUT_MASTER}|g' \
           -e 's|@BLUETOOTH_DISCOVER_ARGS@|${WEBOS_PA_BLUETOOTH_DISCOVER_ARGS}|g' \
        ${D}${sysconfdir}/pulse/webos-system.pa

    # The ALSA names the messaging connectors' VoIP calls play to and record
    # from; see the file.
    install -d ${D}${sysconfdir}/alsa/conf.d
    install -m 0644 ${UNPACKDIR}/60-webos-voip.conf ${D}${sysconfdir}/alsa/conf.d/

    # An unknown token would install verbatim and only fail when PulseAudio
    # tried to resolve a sink literally called @SOMETHING@.
    if grep -qE '@[A-Z_]+@' ${D}${sysconfdir}/pulse/webos-system.pa; then
        bbfatal "unsubstituted @TOKEN@ left in webos-system.pa"
    fi
}

# Halium: generate the 16-bit-input audio policy copy for module-droid-card
# before pulseaudio starts (see the script and the droid section of
# webos-system.pa).
do_install:append:halium() {
    install -d ${D}${libexecdir}
    install -m 0755 ${UNPACKDIR}/droid-audio-config-gen ${D}${libexecdir}/
    install -d ${D}${systemd_system_unitdir}/pulseaudio.service.d
    printf '[Service]\nExecStartPre=%s/droid-audio-config-gen\n' "${libexecdir}" \
        > ${D}${systemd_system_unitdir}/pulseaudio.service.d/droid-audio.conf
    # The daemon's sample rate, matched to the card's by droid-audio-config-gen.
    install -d ${D}${sysconfdir}/pulse/daemon.conf.d
    ln -sf /run/droid-audio/daemon.conf ${D}${sysconfdir}/pulse/daemon.conf.d/50-droid-rate.conf
}

# Tenderloin (HP TouchPad): the dual-core APQ8060 is weak and the stock unit
# forces the heavy --resample-method=ffmpeg. Drop in an ExecStart override (only
# for this machine) that uses the lighter fixed-point speex resampler, trimming
# PulseAudio's CPU during playback. The pulseaudio.service.d dir is already in
# FILES:${PN}:append:halium, so this drop-in is packaged without extra FILES.
do_install:append:tenderloin-halium() {
    install -d ${D}${systemd_system_unitdir}/pulseaudio.service.d
    printf '[Service]\nExecStart=\nExecStart=/usr/bin/pulseaudio --system --resample-method=speex-fixed-1 -nF /etc/pulse/webos-system.pa\n' \
        > ${D}${systemd_system_unitdir}/pulseaudio.service.d/60-tenderloin-resampler.conf
}

# webos-virtual-devices.pa creates the virtual sources (record, webcall,
# btcallsource, ...) with module-null-source, but oe-core only lists
# module-null-sink in RDEPENDS:pulseaudio-server, so nothing pulled the source
# half in and all twelve loads failed with "cannot open shared object file".
#
# That is not a cosmetic log error. module-palm-policy's
# route_source_output_new_hook_callback() resolves a capture stream that names
# no device with pa_namereg_get(c, "record", ...) followed by
# pa_assert(source != NULL) - so with the virtual source missing, the first
# such stream aborts PulseAudio outright (SIGABRT, core dumped), taking audio
# down with it. gst-launch pulsesrc and the camera app's recording pipeline
# both hit exactly this.
RDEPENDS:${PN} += "pulseaudio-module-null-source"

FILES:${PN} = "${sysconfdir}/pulse ${sysconfdir}/alsa"
FILES:${PN}:append:halium = " ${libexecdir}/droid-audio-config-gen ${systemd_system_unitdir}/pulseaudio.service.d"
