SUMMARY = "VoLTE settings for Qualcomm modems whose software predates VoLTE"
DESCRIPTION = "Keeps in the modem what VoLTE needs and older Qualcomm modem \
software lacks, where the device's deviceinfo asks for it: the LTE feature \
group indicators a voice bearer needs (deviceinfo_volte_qti_fgi), written \
back to the modem's EFS over diag whenever the modem puts its own back, and a \
data profile for the IMS APN that asks for the P-CSCF in the PCO \
(deviceinfo_volte_qti_ims_apn), over QMI WDS."
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10"

SRC_URI = " \
    file://luneos-volte-qti-modem \
    file://luneos-volte-qti-modem.service \
"

# file:// sources land directly in UNPACKDIR; there is no ${BP} subdirectory.
S = "${UNPACKDIR}"

inherit systemd allarch

# busctl for oFono's radio after a modem restart
RDEPENDS:${PN} = "python3-core python3-json systemd"

do_install() {
    install -d ${D}${sbindir} ${D}${systemd_system_unitdir}
    install -m 0755 ${UNPACKDIR}/luneos-volte-qti-modem ${D}${sbindir}/
    install -m 0644 ${UNPACKDIR}/luneos-volte-qti-modem.service ${D}${systemd_system_unitdir}/
}

SYSTEMD_SERVICE:${PN} = "luneos-volte-qti-modem.service"
SYSTEMD_AUTO_ENABLE = "enable"
