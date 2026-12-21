SUMMARY = "Phone app written from scratch for LuneOS"
SECTION = "webos/apps"
LICENSE = "GPL-3.0-only"
LIC_FILES_CHKSUM = "file://COPYING;md5=4ddd17b0c9241d7b24a4960caefe8e40"

DEPENDS = "qtbase qtdeclarative libqofono"
# libqofonoext: oFono's default voice modem (org.nemomobile.ofono), 0001
RDEPENDS:${PN} += "qtdeclarative-qmlplugins voicecall libqofonoext"

inherit webos_ports_repo
inherit webos_system_bus
inherit webos_cmake_qt6
inherit webos_filesystem_paths
inherit webos_application
inherit webos_tweaks
inherit webos_app

PE = "5"
PV = "0.1.1-0+git"
PR = "r1"

# herrie/default-voice-modem, pull request #117 (dial on oFono's default voice
# modem) on top of master 8010f5a5, which has #91 (post-dial pause), #92
# (video calls), #106 (call duration in seconds), #107 (supplementary services
# read only when asked) and #108 (VoLTE for calls over IMS). Back to master
# once #117 is merged.
WEBOS_GIT_PARAM_BRANCH = "herrie/default-voice-modem"
SRCREV = "51ef5df4ddb82a53a715a4f7a7f43846e5625267"

SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"

FILES:${PN} += "\
    ${webos_applicationsdir}/${PN} \
    "
