# Copyright (c) 2026 Herman van Hazendonk <github.com@herrie.org>

SUMMARY = "Qualcomm extension for ofono-binder-plugin"
DESCRIPTION = "Connects ofono-binder-plugin to vendor.qti.hardware.radio.ims \
(IImsRadio, HIDL 1.0-1.2 or AIDL) for voice over LTE and SMS over IMS on \
Qualcomm devices."
HOMEPAGE = "https://gitlab.com/ubports/development/core/hybris-support/ofono-binder-plugin-ext-qti"
LICENSE = "GPL-2.0-only & BSD-3-Clause"
LIC_FILES_CHKSUM = "file://LICENSE;md5=570a9b3749dd0463a1778803b12a6dce"
SECTION = "webos/support"

DEPENDS = "ofono libofonobinderpluginext libgbinder libgbinder-radio libglibutil glib-2.0"

inherit pkgconfig

COMPATIBLE_MACHINE = "^halium$"

SRC_URI = "git://gitlab.com/ubports/development/core/hybris-support/ofono-binder-plugin-ext-qti.git;branch=main;protocol=https \
    file://0001-qti_radio_ext_aidl-fix-the-handover-size-format-on-3.patch \
    file://0002-qti_radio_ext_hidl-fix-the-cancelModifyCall-response.patch \
    file://0003-qti_radio_ext_hidl-read-onRingbackTone-as-a-ToneOper.patch \
    file://0004-qti_radio_ext_hidl-list-the-Pixel-imsext-interface-i.patch \
    file://0005-qti_radio_ext-check-the-result-code-of-the-transport.patch \
    file://0006-qti_radio_ext_hidl-ignore-a-failed-registration-quer.patch \
    file://0007-qti_radio_ext_aidl-stop-parsing-when-a-read-fails.patch \
    file://0008-Disconnect-from-radio_ext-and-drop-the-binder-object.patch \
    file://0009-qti_ims-qti_ims_call-make-cancel-stop-the-request.patch \
    file://0010-qti_ims_call-qti_ims_sms-remove-request-ids-from-id_.patch \
    file://0011-qti_ims_sms-take-the-report-length-as-a-guint.patch \
    file://0012-qti_ims_sms-pass-on-the-message-reference-of-a-sent-.patch \
    file://0013-qti_ims_call-report-outgoing-calls-as-outgoing.patch \
    file://0014-qti_radio_ext_hidl-name-the-1.1-and-1.2-indications-.patch \
    file://0015-qti_oem_hook-also-send-the-ATeL-UI-status-over-HIDL-.patch \
    file://0016-qti_ims_call-DTMF-and-conference-over-IImsRadio-HIDL.patch \
    file://0017-unit-test-qti_ims-qti_ims_call-and-qti_ims_sms-on-th.patch \
    file://0018-qti_cne-tell-cnd-about-Wi-Fi-for-VoWiFi.patch \
    file://0019-qti_cne-support-older-cnd.patch \
    file://0020-qti_ims-turn-VoWiFi-and-SMS-over-IP-on-through-setCo.patch \
    file://0021-Report-the-technology-IMS-is-registered-over.patch \
    file://0022-qti_ims-send-the-IMS-settings-again-when-the-modem-l.patch \
    file://0023-qti_ims_call-read-HIDL-onHandover-and-handle-SRVCC.patch \
    file://0024-qti_ims_call-report-a-remote-hold-HIDL-onSuppService.patch \
    file://0025-qti_radio_ext_hidl-log-the-modem-s-IMS-stacks.patch \
"
SRCREV = "71b9d419c3628b10208b04d0e5117f33815a1ac6"

PV = "0.0.1+git"
PR = "r13"

CFLAGS += "--sysroot=${RECIPE_SYSROOT} "
LDFLAGS += "--sysroot=${RECIPE_SYSROOT} "

EXTRA_OEMAKE = "KEEP_SYMBOLS=1 CROSS_COMPILE=${TARGET_PREFIX} CC='${CC}' PLUGINDIR=${libdir}/ofono/plugins"
PARALLEL_MAKE = ""

# Upstream's qti.conf ("[Settings] extPlugin = qti") is not installed, for the
# same reason as ext-mtk's mtk.conf: the package goes into every Halium image,
# and luneos-device-config's 40-ofono-binder switches an extension on only
# where the device's deviceinfo asks for it (deviceinfo_binder_ext_plugin).
do_install() {
    oe_runmake install DESTDIR=${D}
}

FILES:${PN} += "${libdir}/ofono/plugins/qtibinderpluginext.so"

RDEPENDS:${PN} += "ofono-binder-plugin"
