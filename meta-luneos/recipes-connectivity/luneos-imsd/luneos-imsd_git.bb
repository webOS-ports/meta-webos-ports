SUMMARY = "IMS client for phones whose modem does no IMS"
DESCRIPTION = "Registers to the mobile operator's IMS over the VoWiFi ePDG tunnel from \
luneos-vowifi: IMS-AKA on the USIM through oFono, sec-agree IPsec SAs to the P-CSCF \
nested in the tunnel, refresh and de-registration. Publishes the registration on the \
system bus as org.webosports.Ims. Runs only where deviceinfo_vowifi_userspace=\"true\"."
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://LICENSE;md5=89aea4e17d99a7cacdbeed46a0096b10"

DEPENDS = "glib-2.0 libosip2"

HOMEPAGE = "https://github.com/webOS-ports/luneos-imsd"

PV = "0.1.0+git"
SRCREV = "c830fe8466782391a944e1a14ed1b734a58a5771"
SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"

inherit webos_ports_repo
inherit meson pkgconfig systemd

PR = "r0"

RDEPENDS:${PN} = "luneos-vowifi"

SYSTEMD_SERVICE:${PN} = "luneos-imsd.service"
SYSTEMD_AUTO_ENABLE = "enable"
FILES:${PN} += "${systemd_system_unitdir}/luneos-imsd.service ${datadir}/dbus-1/system.d"
