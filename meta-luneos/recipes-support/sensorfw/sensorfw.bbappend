FILESEXTRAPATHS:prepend := "${THISDIR}/${BPN}:"

# Halium build options for sensorfw. Per-machine configuration is in
# sensorfw-conf.bb.

### Halium devices related configuration ###
DEPENDS:append:halium = " libhybris virtual/android-headers libgbinder libglibutil "

do_install:append:halium() {
    install -d ${D}${sysconfdir}/sensorfw/
    install -m 0644 ${S}/config/sensord-hybris.conf ${D}${sysconfdir}/sensorfw/
}

EXTRA_QMAKEVARS_PRE:append:halium = "CONFIG+=autohybris "
EXTRA_QMAKEVARS_PRE:append:halium = "CONFIG+=luneos "

# Halium-9.0 devices use binder to communicate with sensors
EXTRA_QMAKEVARS_PRE:append:halium = "CONFIG+=binder "

# Tenderloin here is an exception: sensorfw doesn't need to use Halium for the sensor
EXTRA_QMAKEVARS_PRE:remove:tenderloin-halium = "CONFIG+=autohybris "

# That makes tenderloin-halium's sensorfw a different build from the one the
# other machines on its tune share, so it gets its own package arch. Its
# configuration and udev rule are in sensorfw-conf.
PACKAGE_ARCH:tenderloin-halium = "${MACHINE_ARCH}"
