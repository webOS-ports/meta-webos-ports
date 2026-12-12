# Copyright (c) 2012-2025 LG Electronics, Inc.

SUMMARY = "Sleep scheduling policy daemon"
AUTHOR = "Yogish S <yogish.s@lge.com>"
SECTION = "webos/base"

LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = " \
    file://LICENSE;md5=89aea4e17d99a7cacdbeed46a0096b10 \
    file://oss-pkg-info.yaml;md5=2bdfe040dcf81b4038370ae96036c519 \
"

DEPENDS = "nyx-lib luna-service2 json-c libxml2 sqlite3 glib-2.0"
#Added for LuneOS
RDEPENDS:${PN} += "com.webos.service.battery"

SRCREV = "1723828a4c546f61e3dc1b5a586ff32aa1bf600f"

PV = "2.0.0-20"

PR = "r20"

inherit webos_component
inherit webos_ports_ose_repo
inherit webos_cmake
inherit webos_daemon
inherit webos_system_bus

SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"

inherit webos_systemd
LUNEOS_SYSTEMD_SERVICE = "sleepd.service"

do_install:append() {
    install -d ${D}${systemd_unitdir}/sleep.conf.d
    install -m 0644 ${S}/files/systemd/sleep.conf.d/10-sleepd.conf \
        ${D}${systemd_unitdir}/sleep.conf.d/
}

FILES:${PN} += "${systemd_unitdir}/sleep.conf.d/10-sleepd.conf"

# talkman (Lumia 950, mainline): kernel suspend (s2idle) resets the phone, each
# time right after sleepd suspended the audio sinks and with nothing in pstore
# after. Until the driver at fault is found, sleepd does not start suspend
# there: the display still blanks and the phone stays awake. Only talkman's
# sleepd differs, so only talkman's is a machine package.
PACKAGE_ARCH:talkman = "${MACHINE_ARCH}"
do_install:append:talkman() {
    sed -i 's/^enable_idle_check_thread = true$/enable_idle_check_thread = false/' \
        ${D}${sysconfdir}/default/sleepd.conf
    grep -q '^enable_idle_check_thread = false$' ${D}${sysconfdir}/default/sleepd.conf
}
