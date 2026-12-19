SUMMARY = "Machine configuration for sensorfw"
DESCRIPTION = "The sensord-<machine>.conf and the primaryuse.conf link that \
select which sensors sensorfwd uses on this machine."
SECTION = "base"
LICENSE = "LGPL-2.1-or-later"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/LGPL-2.1-or-later;md5=2a4f4fd2128ea2f65047ee63fbca9f68"

# Split out of sensorfw so that sensorfw itself, about 20 minutes of compiling,
# is built once per tune and shared by the machines on it, like the rest of
# their packages, while only this, which is nothing but configuration, is built
# per machine. Machine layers add their sensord-<machine>.conf in a
# sensorfw-conf.bbappend, the same way as below.
PACKAGE_ARCH = "${MACHINE_ARCH}"

# The configuration files live next to the sensorfw recipe.
FILESEXTRAPATHS:prepend := "${THISDIR}/sensorfw:"

SRC_URI = ""
S = "${UNPACKDIR}"

do_configure[noexec] = "1"
do_compile[noexec] = "1"

do_install() {
    # by default, point to sensord-${MACHINE}; sensord-daemon-conf-setup (in
    # sensorfw) fixes the link at runtime where there is no such file
    install -d ${D}${sysconfdir}/sensorfw/
    ln -s sensord-${MACHINE}.conf ${D}${sysconfdir}/sensorfw/primaryuse.conf
    if [ -f ${UNPACKDIR}/sensord-${MACHINE}.conf ] ; then
        install -m 0644 ${UNPACKDIR}/sensord-${MACHINE}.conf ${D}${sysconfdir}/sensorfw/
    fi
}

# On Halium, sensord-daemon-conf-setup always switches the link to
# sensord-hybris.conf where the hybris plugin is installed, over a machine's
# own config too. Ship it that way, so the script finds nothing to change: on a
# read-only rootfs its "ln -sf" fails, the script exits 1 and, as the unit's
# ExecStartPre, takes sensorfwd down with it (seen on q25, whose generic
# halium-arm64 rootfs pointed at a sensord-halium-arm64.conf that does not
# exist). sensord-hybris.conf comes with sensorfw.
do_install:append:halium() {
    ln -sf sensord-hybris.conf ${D}${sysconfdir}/sensorfw/primaryuse.conf
}

FILES:${PN} = "${sysconfdir}"

# These files were in the sensorfw package until the split (epoch 1 and
# older). Unversioned, opkg's solver reads this as "obsoletes sensorfw" and
# then cannot install the current sensorfw, which RDEPENDS on this package.
# OE writes "<" to the ipk as "<<" (package_ipk.bbclass); QA refuses "<<".
RREPLACES:${PN} = "sensorfw (< 2:0)"

SRC_URI:append:tenderloin-halium = " \
    file://sensord-tenderloin-halium.conf \
    file://90-tenderloin-halium-sensors.rules \
"

do_install:append:tenderloin-halium() {
    install -d ${D}${sysconfdir}/udev/rules.d
    install -m 0644 ${UNPACKDIR}/90-tenderloin-halium-sensors.rules ${D}${sysconfdir}/udev/rules.d/
}

### Mainline devices related configuration ###
SRC_URI:append:tenderloin = " \
    file://sensord-tenderloin.conf \
"

# tenderloin71 is the upstream-kernel build variant of the same board (same
# sensor layout). Stage the same config so the iiosensorsadaptor path
# actually gets installed there too — without this append the
# sensord-tenderloin71.conf in the layer was never picked up by the build.
# The ISL29023 cover-glass calibration lives in the kernel device tree
# (isil,cover-comp-gain) rather than a udev rule, so this recipe carries
# nothing user-side for it.
SRC_URI:append:tenderloin71 = " \
    file://sensord-tenderloin71.conf \
"

SRC_URI:append:hammerhead = " \
    file://sensord-hammerhead.conf \
"

SRC_URI:append:rosy = " \
    file://sensord-rosy.conf \
"

SRC_URI:append:tissot = " \
    file://sensord-tissot.conf \
"

SRC_URI:append:a3-2015 = " \
    file://sensord-a3-2015.conf \
"

SRC_URI:append:talkman = " \
    file://sensord-talkman.conf \
"
