# Copyright (c) 2026 Herman van Hazendonk <github.com@herrie.org>

SUMMARY = "MediaTek extension for ofono-binder-plugin"
DESCRIPTION = "Connects ofono-binder-plugin to vendor.mediatek.hardware.mtkradioex \
for voice over LTE and SMS over IMS on MediaTek devices."
HOMEPAGE = "https://github.com/FuriLabs/ofono-binder-plugin-ext-mtk"
LICENSE = "GPL-2.0-only & BSD-3-Clause"
LIC_FILES_CHKSUM = "file://LICENSE;md5=111a163c3c95203b96d4659a038fe484"
SECTION = "webos/support"

DEPENDS = "ofono ofono-ext libofonobinderpluginext libgbinder libgbinder-radio libglibutil glib-2.0 libhybris"

inherit pkgconfig

# Needs libhybris for the Android properties
COMPATIBLE_MACHINE = "^halium$"

# luneos: the stack proposed to FuriLabs (their #3 to #11) as written against
# this oFono's IMS API (get_registration_technology, BINDER_EXT_CALL_FLAG_IWLAN),
# plus the Wi-Fi call flag and the remote hold. pr/08-hidl-1x-2x-readme, the
# branch of FuriLabs #11, went back to an earlier version for their API, so it
# no longer has 6520e658, which this recipe built until now.
SRC_URI = "git://github.com/Herrie82/ofono-binder-plugin-ext-mtk.git;branch=luneos;protocol=https"
SRCREV = "f6ff5dbb900bda66a23dddec44703e7e3d2f6bf6"

PV = "1.2.3+git"
PR = "r3"

CFLAGS += "--sysroot=${RECIPE_SYSROOT} "
LDFLAGS += "--sysroot=${RECIPE_SYSROOT} "

EXTRA_OEMAKE = "KEEP_SYMBOLS=1 CROSS_COMPILE=${TARGET_PREFIX} CC='${CC}' PLUGINDIR=${libdir}/ofono/plugins OFONO_EXT_PKG=ofono-ext"
PARALLEL_MAKE = ""

# Upstream's mtk.conf ("[Settings] extPlugin = mtk") is not installed. The
# package goes into every Halium image, Qualcomm phones included, so the
# extension is switched on at boot by luneos-device-config's 40-ofono-binder,
# and only where the vendor registers vendor.mediatek.hardware.mtkradioex.
do_install() {
    oe_runmake install DESTDIR=${D}
}

FILES:${PN} += "${libdir}/ofono/plugins/mtkbinderpluginext.so"

RDEPENDS:${PN} += "ofono-binder-plugin"
