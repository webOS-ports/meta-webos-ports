FILESEXTRAPATHS:prepend := "${THISDIR}/${PN}:"

PR = "r3"

# VoWiFi needs an IKEv2 tunnel to the operator's ePDG (3GPP TS 24.302),
# authenticated with EAP-AKA on the phone's own USIM. eap-simaka-ofono runs the
# AKA through oFono (org.ofono.USimApplication.UmtsAuthenticate); p-cscf asks the
# ePDG for the IMS P-CSCF addresses.
SRC_URI += "file://0001-eap-simaka-ofono-EAP-AKA-backend-using-the-USIM-of-a.patch \
            file://0002-vici-send-the-remote-identity-as-IDr-without-enforcing.patch \
            file://0003-updown-export-P-CSCF-attributes-as-PLUTO_P_CSCF4-6_n.patch \
            file://0004-eap-aka-send-Client-Error-not-Authentication-Reject.patch \
            file://0005-eap-simaka-ofono-reject-AUTN-only-when-the-USIM-did.patch \
"

PACKAGECONFIG:append = " eap-aka eap-identity eap-simaka-ofono p-cscf"

PACKAGECONFIG[eap-aka] = "--enable-eap-aka,--disable-eap-aka,,${PN}-plugin-eap-aka"
PACKAGECONFIG[eap-simaka-ofono] = "--enable-eap-simaka-ofono,--disable-eap-simaka-ofono,dbus,${PN}-plugin-eap-simaka-ofono"
PACKAGECONFIG[p-cscf] = "--enable-p-cscf,--disable-p-cscf,,${PN}-plugin-p-cscf"
