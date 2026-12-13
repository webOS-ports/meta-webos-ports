# Copyright (c) 2026 Herman van Hazendonk <github.com@herrie.org>

SUMMARY = "IPv4 for IPv4-only programs on IPv6-only mobile data (464XLAT CLAT)"
DESCRIPTION = "On mobile data that is IPv6 only, a program that speaks only \
IPv4 reaches nothing; Qualcomm's xtra-daemon, which fetches the GPS XTRA data, \
is one. While a cellular interface carries the IPv6 default route and there is \
no IPv4 default route, luneos-clatd runs tayga as the client side of 464XLAT \
(RFC 6877), as Android's clatd does, and takes it down when that changes."
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10"

SRC_URI = " \
    file://luneos-clatd \
    file://luneos-clatd.service \
"

# file:// sources land directly in UNPACKDIR; there is no ${BP} subdirectory.
S = "${UNPACKDIR}"

inherit systemd allarch

# awk comes from busybox.
RDEPENDS:${PN} = "bash tayga iproute2 iptables glibc-utils"

do_install() {
    install -d ${D}${sbindir} ${D}${systemd_system_unitdir}
    install -m 0755 ${UNPACKDIR}/luneos-clatd ${D}${sbindir}/luneos-clatd
    install -m 0644 ${UNPACKDIR}/luneos-clatd.service ${D}${systemd_system_unitdir}/
}

SYSTEMD_SERVICE:${PN} = "luneos-clatd.service"
SYSTEMD_AUTO_ENABLE = "enable"
