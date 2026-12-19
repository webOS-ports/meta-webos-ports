SUMMARY = "Wi-Fi calling on Qualcomm modems that reach the ePDG through the AP"
DESCRIPTION = "What Android's netd and wpa_supplicant do for Qualcomm's cnd and \
netmgrd when the modem runs VoWiFi over the AP's Wi-Fi: answers cnd's Wi-Fi \
driver requests on the wpa_supplicant control socket it expects, answers the \
modem's Wi-Fi quality (WQE) profile requests from the Wi-Fi signal, returns the \
modem's DNS and IKE replies to it, hands it the IMS packets of the tunnel the AP \
decrypts, and turns on IPv6 forwarding. Runs only where the device's deviceinfo \
sets deviceinfo_vowifi_qti_iwlan=\"true\"; the IMS side is \
ofono-binder-plugin-ext-qti. Where deviceinfo_vowifi_qti_mbn names a carrier \
config for a SIM, keeps the modem on it when the modem picks another. \
Keeps the modem's Wi-Fi calling switch on, and its voice domain preference off \
CS preferred, which keeps IMS off a SIM."
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10"

SRC_URI = " \
    file://luneos-vowifi-qti-iwlan \
    file://luneos-vowifi-qti-iwlan.service \
    file://luneos-vowifi-qti-cnd-wpa \
    file://luneos-vowifi-qti-cnd-wpa.service \
    file://luneos-vowifi-qti-wqe \
    file://luneos-vowifi-qti-wqe.service \
    file://luneos-vowifi-qti-mbn \
    file://luneos-vowifi-qti-mbn.service \
"

# file:// sources land directly in UNPACKDIR; there is no ${BP} subdirectory.
S = "${UNPACKDIR}"

inherit systemd allarch

PR = "r9"

# The iptables matches and targets the rules use: iptables only RRECOMMENDS
# its modules, and a missing one fails the rule.
RDEPENDS:${PN} = " \
    bash python3-core python3-ctypes python3-json iproute2-ip iw \
    dbus-gpl systemd \
    iptables iptables-module-xt-socket iptables-module-xt-string \
    iptables-module-xt-u32 iptables-module-xt-tee iptables-module-xt-mark \
    iptables-module-xt-comment iptables-module-xt-udp \
"

do_install() {
    install -d ${D}${sbindir} ${D}${systemd_system_unitdir}
    install -m 0755 ${UNPACKDIR}/luneos-vowifi-qti-iwlan ${D}${sbindir}/
    install -m 0755 ${UNPACKDIR}/luneos-vowifi-qti-cnd-wpa ${D}${sbindir}/
    install -m 0755 ${UNPACKDIR}/luneos-vowifi-qti-wqe ${D}${sbindir}/
    install -m 0755 ${UNPACKDIR}/luneos-vowifi-qti-mbn ${D}${sbindir}/
    install -m 0644 ${UNPACKDIR}/luneos-vowifi-qti-iwlan.service ${D}${systemd_system_unitdir}/
    install -m 0644 ${UNPACKDIR}/luneos-vowifi-qti-cnd-wpa.service ${D}${systemd_system_unitdir}/
    install -m 0644 ${UNPACKDIR}/luneos-vowifi-qti-wqe.service ${D}${systemd_system_unitdir}/
    install -m 0644 ${UNPACKDIR}/luneos-vowifi-qti-mbn.service ${D}${systemd_system_unitdir}/
}

SYSTEMD_SERVICE:${PN} = "luneos-vowifi-qti-iwlan.service luneos-vowifi-qti-cnd-wpa.service \
    luneos-vowifi-qti-wqe.service luneos-vowifi-qti-mbn.service"
SYSTEMD_AUTO_ENABLE = "enable"
