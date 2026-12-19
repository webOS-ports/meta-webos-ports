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

SRC_URI = "git://github.com/webOS-ports/ofono-binder-plugin-ext-slsi.git;protocol=https;branch=master \
           file://0001-ims-an-AIMS_REGISTRATION-for-the-PDN-before-ours-isn.patch \
           file://0002-ims-ask-for-IMS_SUPPORT_SERVICE-again-when-the-first.patch \
           file://0003-ims-register-afresh-over-Wi-Fi-when-LTE-s-registrati.patch \
"
SRCREV = "175ccbcb3791eb15bafbd31d03c2df45bf9958cd"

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
