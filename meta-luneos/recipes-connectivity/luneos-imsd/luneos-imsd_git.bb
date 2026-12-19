SUMMARY = "IMS client for phones whose modem does no IMS"
DESCRIPTION = "Registers to the mobile operator's IMS over the VoWiFi ePDG tunnel from \
luneos-vowifi: IMS-AKA on the USIM through oFono, sec-agree IPsec SAs to the P-CSCF \
nested in the tunnel, refresh and de-registration. Publishes the registration on the \
system bus as org.webosports.Ims. Runs only where deviceinfo_vowifi_userspace=\"true\"."
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://LICENSE;md5=89aea4e17d99a7cacdbeed46a0096b10"

DEPENDS = "glib-2.0 libosip2 gstreamer1.0 luna-service2 ofono libofonobinderpluginext webrtc-audio-processing-1"

HOMEPAGE = "https://github.com/webOS-ports/luneos-imsd"

PV = "0.1.0+git"
SRCREV = "28fb58c94f573b319182c5861841ce90784d1b6b"
SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"

inherit webos_ports_repo
inherit meson pkgconfig systemd

PR = "r6"

RDEPENDS:${PN} = "luneos-vowifi \
    gstreamer1.0-plugins-base-audioconvert gstreamer1.0-plugins-base-audioresample \
    gstreamer1.0-plugins-good-pulseaudio gstreamer1.0-plugins-good-rtp \
    gstreamer1.0-plugins-good-rtpmanager gstreamer1.0-plugins-good-udp \
    gstreamer1.0-plugins-good-amrnb gstreamer1.0-plugins-good-amrwbdec \
    gstreamer1.0-plugins-bad-voamrwbenc gstreamer1.0-plugins-good-dtmf \
"

SYSTEMD_SERVICE:${PN} = "luneos-imsd.service"
SYSTEMD_AUTO_ENABLE = "enable"
FILES:${PN} += "${systemd_system_unitdir}/luneos-imsd.service ${datadir}/dbus-1/system.d \
    ${datadir}/luna-service2"

# The ofono-binder-plugin extension ("extPlugin = imsd" in binder.conf) that
# shows luneos-imsd's calls to oFono as the modem's IMS calls
EXTRA_OEMESON += "-Dofono_plugin=enabled -Daec=enabled"
PACKAGES =+ "${PN}-ofono-plugin ${PN}-ofono-voicecall"
FILES:${PN}-ofono-plugin = "${libdir}/ofono/plugins/imsd.so"
# imsd's calls in the voicecall atom of any other modem (qmimodem): a machine
# whose voice is VoLTE through luneos-imsd adds it to its rdepends.
FILES:${PN}-ofono-voicecall = "${libdir}/ofono/plugins/imsdvoicecall.so"
RDEPENDS:${PN}-ofono-voicecall = "${PN} ofono"
RDEPENDS:${PN}-ofono-plugin = "${PN} ofono-binder-plugin"
