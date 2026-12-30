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

# luneos: the stack proposed to FuriLabs (their #4 to #11) on top of their
# forky branch, which has the UBports work of #3 since they rebuilt it, plus
# what isn't proposed yet: the Wi-Fi IPv6 address and its gateway for the
# modem, and setWfcConfig. pr/08-hidl-1x-2x-readme, the branch of FuriLabs
# #11, is rebased whenever the pull requests are. When luneos is rebased too,
# bump SRCREV with it: a commit on no branch can't be fetched.
SRC_URI = "git://github.com/Herrie82/ofono-binder-plugin-ext-mtk.git;branch=luneos;protocol=https"
SRCREV = "33886cd25afdf3ae8a312246780bff29f5c674d0"

PV = "1.2.3+git"
PR = "r5"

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
