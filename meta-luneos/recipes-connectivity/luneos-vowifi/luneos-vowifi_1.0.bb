SUMMARY = "VoWiFi ePDG tunnel for phones whose modem does no IMS, or leaves the tunnel to the host"
DESCRIPTION = "Brings up the IKEv2 tunnel to the mobile operator's ePDG (3GPP TS 24.302) \
whenever Wi-Fi is connected and a SIM is ready, authenticating with EAP-AKA on the USIM \
through oFono (strongSwan eap-simaka-ofono). Only traffic from the tunnel's inner address \
uses it; the inner address, the P-CSCFs and the tunnel reqid are published in \
/run/luneos-vowifi/ims.env for the IMS client. Runs only where the device's deviceinfo \
sets deviceinfo_vowifi_userspace=\"true\", or deviceinfo_vowifi_modem=\"true\" for a modem \
that runs IMS itself over the tunnel (Samsung Shannon, with ofono-binder-plugin-ext-slsi): \
there the tunnel is route-based on an XFRM interface holding the inner address."
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10"

SRC_URI = " \
    file://luneos-vowifi \
    file://luneos-vowifi-updown \
    file://luneos-vowifi.service \
    file://luneos-vowifi-rundir.service \
    file://charon-luneos-vowifi.conf \
    file://strongswan-luneos-vowifi.conf \
"

# file:// sources land directly in UNPACKDIR; there is no ${BP} subdirectory.
S = "${UNPACKDIR}"

inherit systemd allarch

PR = "r11"

# fips-prf: eap-aka derives its keys with the FIPS 186 PRF, and without the
# plugin charon cannot create the method at all - it answers the ePDG's
# EAP-AKA request with a NAK ("EAP method not supported"), seen on a
# PinePhone Pro on 5 Dec 2026. Nothing else pulls it in.
RDEPENDS:${PN} = " \
    python3-core python3-io python3-pygobject iproute2 iptables \
    strongswan strongswan-plugin-vici strongswan-plugin-updown \
    strongswan-plugin-eap-aka strongswan-plugin-eap-identity \
    strongswan-plugin-eap-simaka-ofono strongswan-plugin-p-cscf \
    strongswan-plugin-fips-prf \
"

do_install() {
    install -d ${D}${sbindir} ${D}${libexecdir}/luneos-vowifi ${D}${systemd_system_unitdir} \
        ${D}${sysconfdir}/strongswan.d/charon
    install -m 0755 ${UNPACKDIR}/luneos-vowifi ${D}${sbindir}/luneos-vowifi
    install -m 0755 ${UNPACKDIR}/luneos-vowifi-updown ${D}${libexecdir}/luneos-vowifi/updown
    install -m 0644 ${UNPACKDIR}/luneos-vowifi.service ${D}${systemd_system_unitdir}/
    install -m 0644 ${UNPACKDIR}/luneos-vowifi-rundir.service ${D}${systemd_system_unitdir}/
    install -m 0644 ${UNPACKDIR}/charon-luneos-vowifi.conf ${D}${sysconfdir}/strongswan.d/charon/luneos-vowifi.conf
    install -m 0644 ${UNPACKDIR}/strongswan-luneos-vowifi.conf ${D}${sysconfdir}/strongswan.d/luneos-vowifi.conf
}

SYSTEMD_SERVICE:${PN} = "luneos-vowifi.service luneos-vowifi-rundir.service"
SYSTEMD_AUTO_ENABLE = "enable"
FILES:${PN} += "${systemd_system_unitdir}/luneos-vowifi.service ${systemd_system_unitdir}/luneos-vowifi-rundir.service"
