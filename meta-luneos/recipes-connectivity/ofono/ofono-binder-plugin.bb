# Copyright (c) 2023 Herman van Hazendonk <github.com@herrie.org>

DESCRIPTION = "Binder based ofono plugin (Needed for Android 8.0+)."
LICENSE = "GPL-2.0-only"
LIC_FILES_CHKSUM = "file://LICENSE;md5=79d356a113871df9a6301458b5de257a"
SECTION = "webos/support"

DEPENDS = "ofono ofono-ext libgbinder libgbinder-radio glib-2.0 libglibutil libofonobinderpluginext"
# SYSTEM=luna: the display state comes from luna-displaymanager and the
# battery and charger states from batteryd, over luna-service2, not MCE
DEPENDS += "luna-service2 json-c"

inherit pkgconfig

SRC_URI = "git://github.com/mer-hybris/ofono-binder-plugin.git;branch=master;protocol=https \
           file://0002-ofono-binder-Fix-SIM-card-status-and-logical-channel.patch \
           file://0003-ofono-binder-Implement-set_active_card_slot-with-set.patch \
           file://0004-ofono-binder-Don-t-poll-the-call-list-during-call-co.patch \
           file://0005-ofono-binder-Don-t-block-or-repeat-supplementary-ser.patch \
           file://0006-ofono-binder-Keep-the-IMS-atom-while-the-modem-is-of.patch \
           file://0007-ofono-binder-Add-support-for-RadioConfig-1.3-interfa.patch \
           file://0008-ofono-binder-Add-support-for-Radio-1.6-interface.-JB.patch \
           file://0009-ofono-binder-Fix-the-Radio-1.6-voice-call-API-and-se.patch \
           file://0010-ofono-binder-Build-against-upstream-oFono-2.x-plus-o.patch \
           file://0011-ofono-binder-Bring-IMS-up-without-Sailfish-s-oFono.patch \
           file://0012-ofono-binder-Reset-the-SIM-card-by-powering-it-down-.patch \
           file://0013-ofono-binder-Tell-the-modem-the-XCAP-access-point.patch \
           file://0014-ofono-binder-Tell-oFono-which-calls-are-carried-over.patch \
           file://0015-ofono-binder-Let-IMS-and-XCAP-data-profiles-use-IWLA.patch \
           file://0016-ofono-binder-Report-a-present-card-without-applicati.patch \
           file://0017-ofono-binder-Hold-SMS-status-reports-that-arrive-bef.patch \
           file://0018-ofono-binder-Add-VoWiFi-transport-to-the-extension-A.patch \
           file://0019-ofono-binder-Add-VoWiFi-transport-and-offline-IMS-su.patch \
           file://0020-unit-Test-the-IMS-registration-technology-call-beare.patch \
           file://0021-ofono-binder-Let-an-IMS-extension-say-its-Wi-Fi-call.patch \
           file://0022-ofono-binder-Tell-oFono-the-Wi-Fi-calling-preference.patch \
           file://0023-ofono-binder-Let-an-SMS-extension-fail-a-send-withou.patch \
           file://0024-ofono-binder-Don-t-resend-an-SMS-the-extension-says-.patch \
           file://0025-ofono-binder-Keep-every-piece-of-a-chained-APDU-resp.patch \
           file://0026-ofono-binder-Hand-the-extension-s-calls-over-to-IRad.patch \
           file://0027-ofono-binder-Give-the-IMS-atom-the-extension-s-state.patch \
           file://0028-ofono-binder-Let-a-call-extension-say-which-call-a-n.patch \
           file://0029-ofono-binder-Pass-the-extension-s-call-id-with-its-n.patch \
           file://0030-ofono-binder-Set-up-the-IMS-data-call-for-an-extensi.patch \
           file://0031-ofono-binder-Power-the-radio-on-again-after-a-modem-.patch \
           file://0032-ofono-binder-Name-the-APN-in-setupDataCall-s-traffic.patch \
           file://0033-ofono-binder-Switch-to-the-card-slot-with-a-card-whe.patch \
           file://0034-ofono-binder-Read-Radio-1.6-data-call-addresses-as-L.patch \
           file://0035-ofono-binder-Take-the-system-state-from-luna-service.patch \
           file://0036-ofono-binder-Keep-ActiveCardSlot-in-step-with-the-sl.patch \
           file://0037-ofono-binder-Log-the-card-slots-and-ask-again-after-.patch \
           file://0038-ofono-binder-Read-the-card-again-after-an-eSIM-profi.patch \
           file://0039-ofono-binder-Give-up-on-a-facility-lock-query-after-.patch \
           file://0040-ofono-binder-Remember-the-initial-attach-APN-set-it-.patch \
           file://0041-ofono-binder-Leave-the-radio-on-when-only-oFono-rest.patch \
           file://0042-ofono-binder-Refuse-a-private-chat-with-a-call-of-th.patch \
           file://0043-ofono-binder-Let-a-call-extension-mark-the-parties-o.patch \
           file://0044-ofono-binder-Tell-oFono-which-calls-form-a-conferenc.patch \
           file://0045-ofono-binder-Leave-the-radio-on-through-an-oFono-res.patch \
           file://0046-ofono-binder-Send-the-initial-attach-APN-again-only-.patch \
           file://0047-ofono-binder-Make-sure-the-radio-is-switched-off-thr.patch \
           file://0048-ofono-binder-Keep-the-radio-on-for-a-call-through-all-.patch \
           file://0049-ofono-binder-Don-t-send-setDataAllowed-with-a-single.patch \
           file://0050-ofono-binder-Keep-a-card-slot-the-user-picked-until-.patch \
           file://0051-ofono-binder-Offer-only-as-many-card-slots-as-cardSl.patch \
           file://0052-ofono-binder-Keep-the-IMS-call-up-on-the-SIM-that-ha.patch \
           file://0053-ofono-binder-Swap-the-logical-slots-when-one-picks-t.patch \
           file://0054-ofono-binder-Set-the-initial-attach-APN-again-after-.patch \
           file://0055-ofono-binder-Report-an-eUICC-with-no-profile-enabled.patch \
           file://0056-ofono-binder-Attach-with-the-network-s-initial-attach.patch \
           file://0057-ofono-binder-Give-the-modem-an-edited-initial-attach-.patch \
"

PV = "1.1.44"
PR = "r47"
SRCREV = "89e78ff2faec474510c995301dd4e6b0717d6613"

CFLAGS += "--sysroot=${RECIPE_SYSROOT} "
LDFLAGS += "--sysroot=${RECIPE_SYSROOT} "

EXTRA_OEMAKE = "KEEP_SYMBOLS=1 SYSTEM=luna CROSS_COMPILE=${TARGET_PREFIX} CC='${CC}'"
PARALLEL_MAKE = ""

do_install() {
    # With SYSTEM=luna this also installs ofonod's luna-service2 role,
    # permissions and manifest from LuneOS/sysbus.
    make install DESTDIR=${D} SYSTEM=luna
}

FILES:${PN} += "/usr/lib/ofono/plugins/binderplugin.so ${datadir}/luna-service2"

# On a live device ls-hubd keeps the old role until it rescans: without
# this, ofonod's batteryd calls were refused after an upgrade although
# the new role allowed them. ofono is not restarted here, that would drop
# a call; ofonod loads the new plugin, and registers, when it next starts.
pkg_postinst:${PN}() {
    if [ -n "$D" ]; then
        exit 0
    fi

    if command -v ls-control > /dev/null 2>&1; then
        ls-control scan-services || true
    fi
}

RDEPENDS:${PN} += "ofono-ext ofono-ext-plugin"
