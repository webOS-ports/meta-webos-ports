# Copyright (c) 2017-2024 LG Electronics, Inc.

SUMMARY = "Application Install Service"
AUTHOR = "Guruprasad KN <guruprasad.kn@lge.com>"
SECTION = "webos/base"

LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = " \
    file://LICENSE;md5=89aea4e17d99a7cacdbeed46a0096b10 \
    file://oss-pkg-info.yaml;md5=2bdfe040dcf81b4038370ae96036c519 \
"

DEPENDS = "glib-2.0 luna-service2 libpbnjson pmloglib pmtrace boost icu"
# python3 is for luneos-app-permissions and luneos-legacy-html, see
# do_install:append below
RDEPENDS:${PN} = " \
    applicationinstallerutility \
    ecryptfs-utils \
    librolegen \
    python3-core \
    python3-io \
    python3-json \
"

SRCREV = "1eca5966b55db186d31ae5cb72da130636cd3461"

PV = "1.0.0-49"
PR = "r15"

inherit webos_component
inherit webos_cmake
inherit webos_ports_ose_repo
inherit webos_daemon
inherit webos_system_bus

SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE} \
    file://luneos-app-permissions \
    file://luneos-app-permissions.json \
    file://luneos-legacy-html \
    file://third-party-grantable.json \
"

# Legacy ipks have no "requiredPermissions" in their appinfo.json, which leaves
# them with an empty set of LS2 access control groups. 0006-*.patch makes
# appinstalld run this helper over every application it unpacks, which works out
# the groups from the luna:// calls the application makes and fills them in.
do_install:append() {
    install -d ${D}${bindir}
    install -m 0755 ${UNPACKDIR}/luneos-app-permissions ${D}${bindir}/luneos-app-permissions

    # Legacy pages close script tags as <script src="..." />, which an HTML
    # parser does not: the rest of the page becomes script text and a Mojo app
    # comes up empty; and their CSS says -webkit-palm-mouse-target: ignore,
    # which Chromium drops, so overlays swallow touches. This rewrites both.
    # appinstalld runs it over every application it unpacks (from the commit
    # "installer: close legacy apps' self-closing script tags" on), and it can
    # be run by hand over apps installed before.
    install -m 0755 ${UNPACKDIR}/luneos-legacy-html ${D}${bindir}/luneos-legacy-html

    install -d ${D}${sysconfdir}/palm
    install -m 0644 ${UNPACKDIR}/luneos-app-permissions.json ${D}${sysconfdir}/palm/luneos-app-permissions.json

    # The ACGs an installed app may be given; appinstalld and
    # luneos-app-permissions drop every other group an app asks for.
    # Regenerate with gen-third-party-grantable.py (next to it) when the
    # policy or the image's ACG data changes.
    install -d ${D}${webos_sysbus_datadir}
    install -m 0644 ${UNPACKDIR}/third-party-grantable.json ${D}${webos_sysbus_datadir}/third-party-grantable.json
}

FILES:${PN} += "${webos_sysbus_datadir}/third-party-grantable.json"

inherit webos_systemd
WEBOS_SYSTEMD_SERVICE = "appinstalld.service"
