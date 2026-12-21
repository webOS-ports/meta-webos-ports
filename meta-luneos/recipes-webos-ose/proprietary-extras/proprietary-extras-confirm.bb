SUMMARY = "One download prompt for the proprietary extras opted into at First Use"
DESCRIPTION = "Coordinates the on-device installers (widevine-installer, \
mojo-framework-installer, pdk-installer, classic-installer) so the owner sees \
a single confirmation instead of one per extra. Each installer package drops a \
descriptor in ${datadir}/proprietary-extras; this gathers the extras that are \
opted in but not yet confirmed and, on Wi-Fi, confirms them without asking, or \
on mobile data asks once for all of them. Ships only free software; it never \
downloads anything itself - it sets the preference each installer waits on."
AUTHOR = "Herman van Hazendonk <github.com@herrie.org>"
HOMEPAGE = "https://github.com/webOS-ports/meta-webos-ports"
SECTION = "webos/base"
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10"

SRC_URI = "\
    file://extras-confirm \
    file://extras-confirm.service \
    file://extras-confirm.path \
"

S = "${UNPACKDIR}"

inherit allarch systemd

# The path watcher confirms on opt-in; the service also retries at each online
# boot, covering an opt-in made while offline.
SYSTEMD_SERVICE:${PN} = "extras-confirm.path extras-confirm.service"
SYSTEMD_AUTO_ENABLE = "enable"

do_install() {
    install -d ${D}${bindir}
    install -m 0755 ${UNPACKDIR}/extras-confirm ${D}${bindir}/extras-confirm

    install -d ${D}${systemd_system_unitdir}
    install -m 0644 ${UNPACKDIR}/extras-confirm.service ${D}${systemd_system_unitdir}/extras-confirm.service
    install -m 0644 ${UNPACKDIR}/extras-confirm.path    ${D}${systemd_system_unitdir}/extras-confirm.path

    # The shared descriptor directory; each installer package drops its own
    # <key>.conf here. Owned by this package so it exists even before any.
    install -d ${D}${datadir}/proprietary-extras
}

FILES:${PN} = " \
    ${bindir}/extras-confirm \
    ${systemd_system_unitdir}/extras-confirm.service \
    ${systemd_system_unitdir}/extras-confirm.path \
    ${datadir}/proprietary-extras \
"

# luna-send (in luna-service2) reads the preferences and raises the one alert;
# python3 builds the JSON. No download tools: the installers do that.
RDEPENDS:${PN} = "luna-service2 python3-core python3-json"
