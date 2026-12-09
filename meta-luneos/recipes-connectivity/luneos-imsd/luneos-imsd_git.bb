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
# herrie/qmimodem-ims-calls: calls in oFono's voicecall atom of a modem without
# ofono-binder-plugin (imsdvoicecall, with ofono 0191) and the modem's own IMS.
WEBOS_GIT_PARAM_BRANCH = "herrie/qmimodem-ims-calls"
SRCREV = "300a057f7879eb25cd716ea1540d8804c9ed4f75"
SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"

# VoLTE over the modem's LTE IMS PDN on the Lumia 950 (AT&T). Sent to
# luneos-imsd as a pull request against herrie/qmimodem-ims-calls: drop these
# and bump SRCREV once merged.
SRC_URI += " \
    file://0001-netcfg-main-table-P-CSCF-route-fallback-without-poli.patch \
    file://0002-ofono-run-IMS-AKA-on-the-ISIM-when-the-card-has-one.patch \
    file://0003-call-P-Access-Network-Info-in-the-18x-to-an-incoming.patch \
    file://0004-call-local-ringback-and-keypad-tones.patch \
    file://0005-ofono-register-with-the-ISIM-s-identities-where-the-.patch \
    file://0006-data-start-for-LTE-only-IMS-too-and-let-protected-re.patch \
    file://0007-pdn-reg-recover-from-a-lost-IMS-address-and-from-los.patch \
"

inherit webos_ports_repo
inherit meson pkgconfig systemd

PR = "r5"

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
