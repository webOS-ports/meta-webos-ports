# Copyright (c) 2026 Herman van Hazendonk <github.com@herrie.org>

SUMMARY = "Samsung SLSI (Shannon) extension for ofono-binder-plugin"
DESCRIPTION = "Connects ofono-binder-plugin to rild's \
vendor.samsung_slsi.telephony.hardware.radioExternal for VoLTE registration, \
calls and SMS over IMS on Shannon modems (Google Tensor phones)."
LICENSE = "GPL-2.0-only"
LIC_FILES_CHKSUM = "file://LICENSE;md5=b715cfb435f635817e731d216639b0fd"
SECTION = "webos/support"

# libhybris: libandroid-properties, for the SIM's SMSC that rild keeps in
# vendor.ril.sms.sim<slot>.smsc (SMS over IMS)
DEPENDS = "ofono ofono-ext libofonobinderpluginext libgbinder libgbinder-radio libglibutil glib-2.0 libhybris"

inherit pkgconfig

COMPATIBLE_MACHINE = "^halium$"

SRC_URI = "git://github.com/webOS-ports/ofono-binder-plugin-ext-slsi.git;protocol=https;branch=herrie/ims-registration-retries"
# herrie/ims-registration-retries, pull request #1
# on top of master; back to master once it is merged.
SRCREV = "08409588298d8806da7d0fd9c8ab5a104bc2ed38"

PE = "1"
PV = "0.1+git"
PR = "r2"

CFLAGS += "--sysroot=${RECIPE_SYSROOT} "
LDFLAGS += "--sysroot=${RECIPE_SYSROOT} "

EXTRA_OEMAKE = "KEEP_SYMBOLS=1 CROSS_COMPILE=${TARGET_PREFIX} CC='${CC}' PLUGINDIR=${libdir}/ofono/plugins OFONO_EXT_PKG=ofono-ext"
PARALLEL_MAKE = ""

# Switched on per device with deviceinfo_binder_ext_plugin="slsi:..." (see
# luneos-device-config's 40-ofono-binder), like the mtk and qti extensions.
do_install() {
    oe_runmake install DESTDIR=${D}
}

FILES:${PN} += "${libdir}/ofono/plugins/slsibinderpluginext.so"

RDEPENDS:${PN} += "ofono-binder-plugin"
