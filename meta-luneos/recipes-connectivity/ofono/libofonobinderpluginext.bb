# Copyright (c) 2023 Herman van Hazendonk <github.com@herrie.org>

DESCRIPTION = "Extension framework for ofono binder plugin"
LICENSE = "GPL-2.0-only"
LIC_FILES_CHKSUM = "file://../LICENSE;md5=79d356a113871df9a6301458b5de257a"
SECTION = "webos/support"

DEPENDS = "glib-2.0 libglibutil libgbinder-radio"

inherit pkgconfig

# Built from lib/ of the same tree
# The patches are ofono-binder-plugin's, applied from the top of the tree;
# 0032 is its lib/ part only, as its unit/ part needs the plugin's patches
SRC_URI = "git://github.com/mer-hybris/ofono-binder-plugin.git;branch=master;protocol=https \
           file://0020-ofono-binder-Add-VoWiFi-transport-to-the-extension-A.patch;patchdir=.. \
           file://0023-ofono-binder-Let-an-IMS-extension-say-its-Wi-Fi-call.patch;patchdir=.. \
           file://0025-ofono-binder-Let-an-SMS-extension-fail-a-send-withou.patch;patchdir=.. \
           file://0030-ofono-binder-Let-a-call-extension-say-which-call-a-n.patch;patchdir=.. \
           file://0032-ofono-binder-Set-up-the-IMS-data-call-for-an-extensi.patch;patchdir=.. \
           file://0043-ofono-binder-Let-a-call-extension-mark-the-parties-o.patch;patchdir=.. \
"
S = "${UNPACKDIR}/${BB_GIT_DEFAULT_DESTSUFFIX}/lib"

PV = "1.1.41"
PR = "r6"
SRCREV = "204dea1593be95e60bad9f2c0282c35a9f8ba272"

CFLAGS += "--sysroot=${RECIPE_SYSROOT} "
LDFLAGS += "--sysroot=${RECIPE_SYSROOT} "

EXTRA_OEMAKE = "KEEP_SYMBOLS=1 CROSS_COMPILE=${TARGET_PREFIX} CC='${CC}'"
PARALLEL_MAKE = ""

do_install() {
    make install-dev DESTDIR=${D}
}

