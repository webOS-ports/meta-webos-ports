# Copyright (c) 2023 Herman van Hazendonk <github.com@herrie.org>

DESCRIPTION = "Binder based ofono plugin (Needed for Android 8.0+)."
LICENSE = "GPL-2.0-only"
LIC_FILES_CHKSUM = "file://LICENSE;md5=79d356a113871df9a6301458b5de257a"
SECTION = "webos/support"

DEPENDS = "ofono ofono-ext libgbinder libgbinder-radio glib-2.0 libglibutil libofonobinderpluginext"
# Battery and charger states still come from MCE, through libmce-glib.
# It used to arrive only through ofono's DEPENDS, which oFono itself
# never used.
DEPENDS += "libmce-glib"
# LUNEOS=1: the display state comes from luna-displaymanager, not MCE
DEPENDS += "luna-service2 json-c"

inherit pkgconfig

SRC_URI = "git://github.com/mer-hybris/ofono-binder-plugin.git;branch=master;protocol=https \
           file://0002-ofono-binder-Fix-SIM-card-status-and-logical-channel.patch \
           file://0003-ofono-binder-Implement-set_active_card_slot-with-set.patch \
           file://0004-ofono-binder-Fix-call-list-polls-during-call-control.patch \
           file://0005-ofono-binder-Don-t-block-or-repeat-supplementary-ser.patch \
           file://0006-ofono-binder-Keep-the-IMS-atom-while-the-modem-is-of.patch \
           file://0007-ofono-binder-Take-the-display-as-on-until-its-state-.patch \
           file://0008-ofono-binder-Add-support-for-RadioConfig-1.3-interfa.patch \
           file://0009-ofono-binder-Add-support-for-Radio-1.6-interface.-JB.patch \
           file://0010-ofono-binder-Fix-the-Radio-1.6-voice-call-API-and-se.patch \
           file://0011-ofono-binder-Build-against-upstream-oFono-2.x-plus-o.patch \
           file://0012-ofono-binder-Bring-IMS-up-without-Sailfish-s-oFono.patch \
           file://0013-ofono-binder-Reset-the-SIM-card-by-powering-it-down-.patch \
           file://0014-ofono-binder-Take-the-display-state-from-luna-displa.patch \
           file://0015-ofono-binder-Tell-the-modem-the-XCAP-access-point.patch \
           file://0016-ofono-binder-Tell-oFono-which-calls-are-carried-over.patch \
           file://0017-ofono-binder-Let-IMS-and-XCAP-data-profiles-use-IWLA.patch \
           file://0018-ofono-binder-Report-a-present-card-without-applicati.patch \
           file://0019-ofono-binder-Hold-SMS-status-reports-that-arrive-bef.patch \
           file://0020-ofono-binder-Add-VoWiFi-transport-to-the-extension-A.patch \
           file://0021-ofono-binder-Add-VoWiFi-transport-and-offline-IMS-su.patch \
           file://0022-unit-Test-the-IMS-registration-technology-call-beare.patch \
           file://0023-ofono-binder-Let-an-IMS-extension-say-its-Wi-Fi-call.patch \
           file://0024-ofono-binder-Tell-oFono-the-Wi-Fi-calling-preference.patch \
           file://0025-ofono-binder-Let-an-SMS-extension-fail-a-send-withou.patch \
           file://0026-ofono-binder-Don-t-resend-an-SMS-the-extension-says-.patch \
           file://0027-ofono-binder-Keep-every-piece-of-a-chained-APDU-resp.patch \
           file://0028-ofono-binder-Hand-the-extension-s-calls-over-to-IRad.patch \
           file://0029-ofono-binder-Give-the-IMS-atom-the-extension-s-state.patch \
           file://0030-ofono-binder-Let-a-call-extension-say-which-call-a-n.patch \
           file://0031-ofono-binder-Pass-the-extension-s-call-id-with-its-n.patch \
           file://0032-ofono-binder-Set-up-the-IMS-data-call-for-an-extensi.patch \
           file://0033-ofono-binder-Power-the-radio-on-again-after-a-modem-.patch \
           file://0034-ofono-binder-Name-the-APN-in-setupDataCall-s-traffic.patch \
           file://0035-ofono-binder-Switch-to-the-card-slot-with-a-card-whe.patch \
"

PV = "1.1.43"
PR = "r23"
SRCREV = "fa1db917178df0f7139e10933dc3a4efcb13f5f6"

CFLAGS += "--sysroot=${RECIPE_SYSROOT} "
LDFLAGS += "--sysroot=${RECIPE_SYSROOT} "

EXTRA_OEMAKE = "KEEP_SYMBOLS=1 LUNEOS=1 CROSS_COMPILE=${TARGET_PREFIX} CC='${CC}'"
PARALLEL_MAKE = ""

do_install() {
    # With LUNEOS=1 this also installs ofonod's luna-service2 role,
    # permissions and manifest from LuneOS/sysbus.
    make install DESTDIR=${D} LUNEOS=1
}

FILES:${PN} += "/usr/lib/ofono/plugins/binderplugin.so ${datadir}/luna-service2"

RDEPENDS:${PN} += "ofono-ext ofono-ext-plugin"
