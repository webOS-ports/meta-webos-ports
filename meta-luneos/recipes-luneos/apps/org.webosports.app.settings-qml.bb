SUMMARY = "Settings app written from scratch in QML for LuneOS"
SECTION = "webos/apps"
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10"

DEPENDS = "qtbase qtdeclarative qtdeclarative-native python3-native"

inherit webos_ports_repo
inherit webos_filesystem_paths

inherit qt6-cmake
inherit webos_cmake
inherit webos_app
inherit pkgconfig

PE = "6"
PV = "0.4.0-1+git"
WEBOS_REPO_NAME = "org.webosports.app.settings"

SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"
SRCREV = "ff62464699a724e3de2974a6e6a626154fee43c6"
# This app is developed on qml-based, not master.
WEBOS_GIT_PARAM_BRANCH = "qml-based"

# Regenerate the unified app's search index from the current page sources
# before the build, so a setting that was renamed or added is searchable (and
# can be jumped to) without anyone remembering to run the generator by hand.
# It writes src/qml/SettingsIndex.js, which do_install then packages with the
# rest of the qml tree. Guarded so older revisions that predate the script
# (before PR #192) still build.
do_configure:prepend() {
    if [ -f ${S}/tools/gen-settings-index.py ]; then
        python3 ${S}/tools/gen-settings-index.py
    fi
}

# We don't provide android-property-service on non-Android devices, so remove it in these cases to avoid LS2 warnings/errors

REMOVE_ANDROID_PROPERTY_SERVICE_CMD:halium = ""
REMOVE_ANDROID_PROPERTY_SERVICE_CMD = "sed -i 's/\"android-property-service.operation\", //g' ${D}/${webos_applicationsdir}/org.webosports.app.settings.deviceinfo/appinfo.json"

# The fingerprint panel only makes sense with the halium fingerprint stack
# (biomd + webos-fingerprint-adapter); drop the whole sub-app elsewhere
# so its requiredPermissions don't trip the LS2 ACG validation.
REMOVE_FINGERPRINT_APP_CMD:halium = ""
REMOVE_FINGERPRINT_APP_CMD = "rm -rf ${D}/${webos_applicationsdir}/org.webosports.app.settings.fingerprint"

# The face unlock panel is not removed anywhere: its stack (luneos-faced, biomd, libfart, TensorFlow Lite)
# builds for every architecture, and which machine gets it is decided by a front camera, not by the
# architecture. The panel is in ${PN}-faceunlock, which packagegroup-luneos-extended adds with luneos-faced.
# It used to be kept for aarch64 only, which left 32-bit phones with a front camera (the Nexus 5) with
# face unlock and no panel to enrol a face in. Its groups are in WEBOS_LS2_CONF_VALIDATE_SKIP_GROUP.

do_install:append() {
    ${REMOVE_ANDROID_PROPERTY_SERVICE_CMD}
    ${REMOVE_FINGERPRINT_APP_CMD}

    install -d ${D}${webos_sysconfdir}/db/kinds
    install -d ${D}${webos_sysconfdir}/db/permissions
    install -m 0644 ${S}/configuration/db/kinds/* ${D}${webos_sysconfdir}/db/kinds/
    install -m 0644 ${S}/configuration/db/permissions/* ${D}${webos_sysconfdir}/db/permissions/
}

FILES:${PN} += "${webos_sysconfdir}/db \
                ${webos_applicationsdir}/org.webosports.app.settings-common \
                ${webos_applicationsdir}/org.webosports.app.settings \
                ${webos_applicationsdir}/org.webosports.app.settings.accessibility \
                ${webos_applicationsdir}/org.webosports.app.settings.circlesearch \
                ${webos_applicationsdir}/org.webosports.app.settings.appearance \
                ${webos_applicationsdir}/org.webosports.app.settings.applications \
                ${webos_applicationsdir}/org.webosports.app.settings.backup \
                ${webos_applicationsdir}/org.webosports.app.settings.battery \
                ${webos_applicationsdir}/org.webosports.app.settings.bluetooth \
                ${webos_applicationsdir}/org.webosports.app.settings.buttons \
                ${webos_applicationsdir}/org.webosports.app.settings.certificate \
                ${webos_applicationsdir}/org.webosports.app.settings.dateandtime \
                ${webos_applicationsdir}/org.webosports.app.settings.deviceinfo \
                ${webos_applicationsdir}/org.webosports.app.settings.devmodeswitcher \
                ${webos_applicationsdir}/org.webosports.app.settings.display \
                ${webos_applicationsdir}/org.webosports.app.settings.encryption \
                ${webos_applicationsdir}/org.webosports.app.settings.exhibitionpreferences \
                ${webos_applicationsdir}/org.webosports.app.settings.help \
                ${webos_applicationsdir}/org.webosports.app.settings.languagepicker \
                ${webos_applicationsdir}/org.webosports.app.settings.location \
                ${webos_applicationsdir}/org.webosports.app.settings.notifications \
                ${webos_applicationsdir}/org.webosports.app.settings.printmanager \
                ${webos_applicationsdir}/org.webosports.app.settings.screenlock \
                ${webos_applicationsdir}/org.webosports.app.settings.searchpreferences \
                ${webos_applicationsdir}/org.webosports.app.settings.soundsandalerts \
                ${webos_applicationsdir}/org.webosports.app.settings.storage \
                ${webos_applicationsdir}/org.webosports.app.settings.tethering \
                ${webos_applicationsdir}/org.webosports.app.settings.textassist \
                ${webos_applicationsdir}/org.webosports.app.settings.updates \
                ${webos_applicationsdir}/org.webosports.app.settings.usb \
                ${webos_applicationsdir}/org.webosports.app.settings.vpn \
                ${webos_applicationsdir}/org.webosports.app.settings.wifi \
        ${datadir}/ls2 \
        "

RDEPENDS:${PN} = " \
    qtdeclarative-qmlplugins \
"

# The panels of hardware a machine may not have are packages of their own, so that a machine that lacks the
# hardware does not get a settings page for it (the Galaxy Tab Pro 10.1 had NFC and Fingerprint panels with
# neither). packagegroup-luneos-extended adds each one with the stack it belongs to, which is decided by
# MACHINE_FEATURES: nfc, fingerprint, esim, a front camera for face unlock, and phone (a modem) for
# cell broadcast and the cellular network settings.
# The unified Settings app goes by the same list: its src/qml/SettingsModel.js marks these six "optional" and
# leaves out the ones that are not installed. A package added or dropped here needs the mark changed there.
PACKAGES =+ "${PN}-nfc ${PN}-fingerprint ${PN}-esim ${PN}-faceunlock ${PN}-cellbroadcast ${PN}-networksettings"
FILES:${PN}-nfc = "${webos_applicationsdir}/org.webosports.app.settings.nfc"
FILES:${PN}-fingerprint = "${webos_applicationsdir}/org.webosports.app.settings.fingerprint"
FILES:${PN}-esim = "${webos_applicationsdir}/org.webosports.app.settings.esim"
FILES:${PN}-faceunlock = "${webos_applicationsdir}/org.webosports.app.settings.faceunlock"
FILES:${PN}-cellbroadcast = "${webos_applicationsdir}/org.webosports.app.settings.cellbroadcast"
# "Network Settings" is the cellular page: mobile data, roaming, APNs and the SIMs.
FILES:${PN}-networksettings = "${webos_applicationsdir}/org.webosports.app.settings.networksettings"
# The fingerprint app is still removed where its stack does not exist (see REMOVE_FINGERPRINT_APP_CMD
# above); the package is then empty, and an empty package that a package group asks for must still exist.
ALLOW_EMPTY:${PN}-nfc = "1"
ALLOW_EMPTY:${PN}-fingerprint = "1"
ALLOW_EMPTY:${PN}-esim = "1"
ALLOW_EMPTY:${PN}-cellbroadcast = "1"
ALLOW_EMPTY:${PN}-networksettings = "1"
RDEPENDS:${PN}-nfc = "${PN}"
RDEPENDS:${PN}-fingerprint = "${PN}"
RDEPENDS:${PN}-esim = "${PN}"
RDEPENDS:${PN}-faceunlock = "${PN}"
RDEPENDS:${PN}-cellbroadcast = "${PN}"
RDEPENDS:${PN}-networksettings = "${PN}"
