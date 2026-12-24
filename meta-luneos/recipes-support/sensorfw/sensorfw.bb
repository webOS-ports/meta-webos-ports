SUMMARY = "Sensor Framework provides access to hardware sensors and additional logical products calculated from them."
SECTION = "base"
LICENSE = "LGPL-2.1-or-later"
LIC_FILES_CHKSUM = "file://COPYING;md5=2d5025d4aa3495befef8f17206a5b0a1"

# Built once per tune. Halium machines have their own tune (the "-halium"
# TUNE_PKGARCH), which is where the libhybris build differs; the per-machine
# configuration is in sensorfw-conf.

PV = "0.15.2+git"
# PE 2 (and r1): the per-machine configuration moved to sensorfw-conf. The
# epoch is what sensorfw-conf's RREPLACES tells the packages before the split
# by: their versions differ only in the git hash, which does not sort.
PE = "2"
PR = "r2"
SRCREV = "a1af4b071b7f7de2c95233ad886c6652afbb1c6e"
DEPENDS = "qtbase luna-sysmgr-common luna-service2 json-c glib-2.0"

SRC_URI = " \
    git://github.com/sailfishos/sensorfw.git;protocol=https;branch=master \
    file://0003-iioadaptor-Accept-input-attributes-for-IIO_CHAN_INFO.patch \
    file://0004-qt-api-do-not-marshal-invalid-QVariant-arguments.patch \
    file://0005-compasschain-link-the-sibling-libraries-it-calls.patch \
    file://0007-sensormanager-never-block-the-main-thread-on-a-full-.patch \
    file://0008-sensord-Handle-local-socket-errors-with-Qt-5.15-and.patch \
    file://0009-hybris-ignore-events-from-a-sensor-that-is-not-in-us.patch \
"

do_configure:prepend() {
sed "s=@LIB@=lib=g" ${S}/sensord-qt6.pc.in > ${S}/sensord-qt6.pc
}

inherit qt6-qmake
inherit pkgconfig
inherit systemd
inherit webos_system_bus
inherit webos_filesystem_paths

SERVICE_NAME = "com.nokia.SensorService"

EXTRA_QMAKEVARS_PRE += "MAKE_DOCS=no QT6_INSTALL_LIBDIR=${QT6_INSTALL_LIBDIR} "

WEBOS_SYSTEM_BUS_SKIP_DO_TASKS = "1"
WEBOS_SYSTEM_BUS_FILES_LOCATION = "${S}/LuneOS/sysbus"

SYSTEMD_PACKAGES = "${PN}"
SYSTEMD_SERVICE:${PN} = "sensorfwd.service"

do_install:append() {
    # setup script which will fix the configuration symlink if needed
    install -d ${D}${bindir}
    install -m 0755 ${S}/config/sensord-daemon-conf-setup ${D}${bindir}
    # systemd service
    install -d ${D}${systemd_unitdir}/system
    install -m 0644 ${S}/LuneOS/systemd/sensorfwd.service ${D}${systemd_unitdir}/system

    # Install the ACG configuration
    install -d ${D}${webos_sysbus_servicedir}
    install -d ${D}${webos_sysbus_rolesdir}
    install -v -m 0644 ${WEBOS_SYSTEM_BUS_FILES_LOCATION}/${SERVICE_NAME}.service ${D}${webos_sysbus_servicedir}/${SERVICE_NAME}.service
    install -v -m 0644 ${WEBOS_SYSTEM_BUS_FILES_LOCATION}/${SERVICE_NAME}.role.json ${D}${webos_sysbus_rolesdir}/${SERVICE_NAME}.role.json
    rm -rf ${D}/mkspecs

    rm -f ${D}${bindir}/*-test
    rm -rf ${D}${datadir}/sensorfw-tests
}

RDEPENDS:${PN} = "bash sensorfw-conf"

FILES:${PN} = " \
    ${datadir} \
    ${bindir} \
    ${sbindir} \
    ${sysconfdir} \
    ${libdir} \
"
