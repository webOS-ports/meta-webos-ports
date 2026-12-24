SUMMARY = "Card shell implementation for the next generation webOS UI"
LICENSE = "GPL-3.0-only & Apache-2.0"
LIC_FILES_CHKSUM = "file://COPYING;md5=bc807597ba062cd149d362d22d3061e7"

RDEPENDS:${PN} += " \
    qtdeclarative-qmlplugins \
    qt5compat-qmlplugins \
    qtmultimedia-qmlplugins \
    luneos-components \
    libqofono \
    libconnman-qt \
    nemo-qml-plugin-dbus \
    luna-surfacemanager-conf \
    luna-surfacemanager-base \
"

PE = "7"
PV = "0.6-0+git"

SRCREV = "e203dbb458a0bc82ca88b0e985cc321b9b89a7f3"
PR = "r3"

inherit webos_ports_repo
inherit webos_cmake
inherit webos_qmake6_paths
inherit webos_tweaks
inherit webos_filesystem_paths

EXTRA_OECMAKE += "-DLUNA_NEXT_SHELL_DIR=${OE_QMAKE_PATH_QML}/WebOSCompositor"

SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"

# inheriting webos_application requires the appinfo.json file, which we don't have here.
# so just install manually db8 permissions.
do_install:append() {
    if [ -d ${S}/configuration/db/kinds ] ; then
        install -d ${D}${webos_sysconfdir}/db/kinds
        install -m 0644 ${S}/configuration/db/kinds/* ${D}${webos_sysconfdir}/db/kinds
    fi

    if [ -d ${S}/configuration/db/permissions ] ; then
        install -d ${D}${webos_sysconfdir}/db/permissions
        install -v -m 644 ${S}/configuration/db/permissions/* ${D}${webos_sysconfdir}/db/permissions
    fi

    if [ -d ${S}/configuration/db/activities ] ; then
        install -d ${D}${webos_sysconfdir}/activities
        cp -vrf ${S}/configuration/activities/* ${D}${webos_sysconfdir}/activities/
    fi
}

# The HP TouchPad has a real, illuminated hardware Home button - not the unlit
# capacitive navigation row that the cardshell's "auto" hardwareNavigationKeys
# default is written for (auto enables Back/Home/Menu only when a hardware
# keyboard is present, since on such phones the keys were never used). On the
# TouchPad that default leaves the Home button dead, so switch the default to
# "on" for this machine only. Users can still change it in Tweaks; a value they
# have already stored is kept (the tweaks service seeds this only when unset).
#
# Done as a post-install edit of the one value rather than a second preferences
# file, because the tweaks service merges every *.json in its preferences dir by
# appending, so a second file defining the same key would duplicate the catalog
# entry. The key lives in luna-next-cardshell's files/tweaks/luna-next-cardshell.json,
# installed by the webos_tweaks class into ${webos_tweaksdir}.
#
# The package differs on this machine, so it is this machine's own: on a feed
# shared with other armv7 machines the generic one would otherwise collide.
PACKAGE_ARCH:tenderloin-halium = "${MACHINE_ARCH}"

do_install:append:tenderloin-halium() {
    json="${D}${webos_tweaksdir}/luna-next-cardshell.json"

    # Flip only the main default (the first "value" after the key, before its
    # "choices" list); the "auto" inside choices is left alone.
    sed -i -e '/"key": *"hardwareNavigationKeys"/,/"value":/ s/"value": *"auto"/"value": "on"/' "$json"

    # Fail the build if that did not take (the JSON shape changed upstream),
    # rather than shipping a silently-unchanged default.
    if ! sed -n '/"key": *"hardwareNavigationKeys"/,/"choices"/p' "$json" | grep -q '"value": *"on"'; then
        bbfatal "tenderloin: could not set hardwareNavigationKeys default to 'on' in $json"
    fi
}

FILES:${PN} += "${OE_QMAKE_PATH_QML}/WebOSCompositor \
                ${webos_sysconfdir}"
EXTRA_OECMAKE += "-DCMAKE_POLICY_VERSION_MINIMUM=3.5"
