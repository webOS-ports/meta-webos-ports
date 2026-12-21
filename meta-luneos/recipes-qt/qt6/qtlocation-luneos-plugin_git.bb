SUMMARY = "QtPosition LuneOS plugin for qtlocation/qtpositioning"
LICENSE = "LGPL-3.0-only"
LIC_FILES_CHKSUM = " \
    file://LICENSE.LGPLv3;md5=c1939be5579666be947371bc8120425f \
"

DEPENDS = "qtbase glib-2.0 luna-service2 qtpositioning"

PE = "1"
PV = "6.3.0+git"
# herrie/default-position-source, pull request #4
# on top of master; back to master once it is merged.
WEBOS_GIT_PARAM_BRANCH = "herrie/default-position-source"
SRCREV = "60822521b01e308e705a5a976a3a704f2a340a44"

inherit webos_ports_repo
inherit qt6-qmake
inherit pkgconfig

SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"

FILES:${PN} += " \
    ${OE_QMAKE_PATH_PLUGINS} \
"
FILES:${PN}-dev += " \
    ${libdir}/cmake \
"
