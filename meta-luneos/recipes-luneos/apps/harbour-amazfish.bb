SUMMARY = "Amazfish - companion app for Huami/Zepp, PineTime and other smartwatches"
SECTION = "webos/apps"
LICENSE = "GPL-3.0-only"
LIC_FILES_CHKSUM = "file://LICENSE;md5=368535a71ade0b0fee0783d8b9c9e3ea"

# Notifications come from com.webos.notification and now-playing from
# com.webos.service.mediacontroller, both over luna-service2; the rest is Qt.
DEPENDS = " \
    qtbase \
    qtdeclarative \
    qtpositioning \
    qt5compat \
    luna-service2 \
    libwebos-application \
    glib-2.0 \
    zlib \
    icu \
    qtbase-native \
    qtdeclarative-native \
    qttools-native \
"

PV = "3.0.0+git"

# Fetched from the LuneOS fork while the flavour is upstreamed. The fork's
# luneos-port branch also points the libwatchfish submodule at its LuneOS
# backends (piggz/libwatchfish#36); switch back to piggz once that and the
# amazfish changes merge.
SRC_URI = "gitsm://github.com/Herrie82/harbour-amazfish.git;branch=luneos-port;protocol=https"
SRCREV = "ff1628366a4c05aae387f6cad4684d408e76e8aa"

inherit qt6-cmake pkgconfig webos_filesystem_paths

EXTRA_OECMAKE = " \
    -DFLAVOR=luneos \
    -DPROJECT_GIT_VERSION=${PV} \
"

# The daemon and UI binaries, desktop file, icons and translations are installed
# by the project's own CMake rules. Here we add the webOS integration bits that
# live in the repo's luneos/ directory.
do_install:append() {
    # The o2 submodule installs its static archive; the binaries already link
    # it, so it is dead weight on the target. Drop it.
    rm -f ${D}${libdir}/libo2.a

    # webOS application descriptor + icon
    install -d ${D}${webos_applicationsdir}/uk.co.piggz.amazfish
    install -m 0644 ${S}/luneos/appinfo.json ${D}${webos_applicationsdir}/uk.co.piggz.amazfish/appinfo.json
    install -m 0644 ${S}/ui/icons/172x172/harbour-amazfish-ui.png ${D}${webos_applicationsdir}/uk.co.piggz.amazfish/icon.png

    # The app manager resolves appinfo.json "main" relative to the app
    # directory, so point a link there at the real binary in ${bindir}.
    ln -sf ${bindir}/harbour-amazfish-ui ${D}${webos_applicationsdir}/uk.co.piggz.amazfish/harbour-amazfish-ui

    # Daemon systemd user service
    install -d ${D}${nonarch_libdir}/systemd/user
    install -m 0644 ${S}/luneos/harbour-amazfishd.service ${D}${nonarch_libdir}/systemd/user/harbour-amazfishd.service

    # luna-service2 role, client permissions and manifest for the daemon,
    # plus the UI's application role and container. The container lets the
    # native UI register as an application service so it receives the webOS
    # app-menu relaunch; the UI role grants its name and application manager
    # access. See ui/src/luneoslifecycle.cpp.
    install -d ${D}${datadir}/luna-service2/roles.d
    install -d ${D}${datadir}/luna-service2/client-permissions.d
    install -d ${D}${datadir}/luna-service2/manifests.d
    install -d ${D}${datadir}/luna-service2/containers.d
    install -m 0644 ${S}/luneos/ls2/roles.d/uk.co.piggz.amazfish.role.json ${D}${datadir}/luna-service2/roles.d/
    install -m 0644 ${S}/luneos/ls2/roles.d/uk.co.piggz.amazfish-ui.role.json ${D}${datadir}/luna-service2/roles.d/
    install -m 0644 ${S}/luneos/ls2/client-permissions.d/uk.co.piggz.amazfish.perm.json ${D}${datadir}/luna-service2/client-permissions.d/
    install -m 0644 ${S}/luneos/ls2/client-permissions.d/uk.co.piggz.amazfish-ui.perm.json ${D}${datadir}/luna-service2/client-permissions.d/
    install -m 0644 ${S}/luneos/ls2/manifests.d/uk.co.piggz.amazfish.json ${D}${datadir}/luna-service2/manifests.d/
    install -m 0644 ${S}/luneos/ls2/containers.d/uk.co.piggz.amazfish-ui.container.json ${D}${datadir}/luna-service2/containers.d/

    # db8 read grants so the daemon can read the calendar and contact kinds for
    # calendar sync and caller-name lookup. db8 applies these at boot.
    install -d ${D}${webos_sysconfdir}/db/permissions
    install -m 0644 ${S}/luneos/db/permissions/com.palm.calendarevent.piggz.amazfish ${D}${webos_sysconfdir}/db/permissions/
    install -m 0644 ${S}/luneos/db/permissions/com.palm.contact.piggz.amazfish ${D}${webos_sysconfdir}/db/permissions/
}

# The project's CMake installs the binaries, QML data, icons, translations,
# desktop file and AppStream metadata; ship all of it alongside the webOS bits.
FILES:${PN} += " \
    ${webos_applicationsdir}/uk.co.piggz.amazfish \
    ${nonarch_libdir}/systemd/user \
    ${datadir}/luna-service2/roles.d/uk.co.piggz.amazfish.role.json \
    ${datadir}/luna-service2/roles.d/uk.co.piggz.amazfish-ui.role.json \
    ${datadir}/luna-service2/client-permissions.d/uk.co.piggz.amazfish.perm.json \
    ${datadir}/luna-service2/client-permissions.d/uk.co.piggz.amazfish-ui.perm.json \
    ${datadir}/luna-service2/manifests.d/uk.co.piggz.amazfish.json \
    ${datadir}/luna-service2/containers.d/uk.co.piggz.amazfish-ui.container.json \
    ${webos_sysconfdir}/db/permissions/com.palm.calendarevent.piggz.amazfish \
    ${webos_sysconfdir}/db/permissions/com.palm.contact.piggz.amazfish \
    ${datadir}/harbour-amazfishd \
    ${datadir}/harbour-amazfish-ui \
    ${datadir}/applications \
    ${datadir}/icons \
    ${datadir}/metainfo \
    ${datadir}/mapplauncherd \
    ${datadir}/licenses/${BPN} \
"

# Style plugin at runtime, plus the watch transport (BlueZ).
RDEPENDS:${PN} += "luneos-components bluez5"
