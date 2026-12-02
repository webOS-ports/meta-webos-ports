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
    file://0001-qti_radio_ext_hidl-fix-the-cancelModifyCall-response.patch \
    file://0002-qti_oem_hook-also-send-the-ATeL-UI-status-over-HIDL-.patch \
    file://0003-qti_radio_ext_aidl-print-the-handover-parcel-size-wi.patch \
    file://0004-qti_radio_ext_hidl-list-the-Pixel-imsext-interface-i.patch \
    file://0005-qti_radio_ext-HIDL-call-responses-use-SUCCESS-0.patch \
    file://0006-qti_ims_call-DTMF-and-conference-over-IImsRadio-HIDL.patch \
    file://0007-qti_ims_call-drop-conference-parties-that-leave-from.patch \
    file://0008-qti_ims_call-disconnect-from-radio_ext-when-finalize.patch \
    file://0009-qti_radio_ext-drop-the-callback-objects-when-finaliz.patch \
    file://0010-qti_ims-really-cancel-a-pending-registration-request.patch \
    file://0011-qti_ims-disconnect-from-radio_ext-when-finalized.patch \
    file://0012-qti_ims_sms-disconnect-from-radio_ext-when-finalized.patch \
    file://0013-qti_ims-judge-the-registration-response-by-the-trans.patch \
    file://0014-qti_ims_call-let-a-cancelled-swap-stop-its-second-st.patch \
    file://0015-qti_ims_call-qti_ims_sms-don-t-keep-every-request-id.patch \
    file://0016-qti_ims_sms-pass-the-report-length-as-the-guint-the-.patch \
    file://0017-qti_radio_ext_aidl-don-t-spin-on-counts-and-sizes-th.patch \
    file://0018-qti_radio_ext_hidl-don-t-take-a-failed-registration-.patch \
    file://0019-qti_ims_sms-hand-the-modem-s-message-reference-to-th.patch \
    file://0020-qti_ims_call-report-outgoing-IMS-calls-as-outgoing.patch \
    file://0021-qti_radio_ext_hidl-read-the-ringback-indication-as-a.patch \
    file://0022-unit-test-the-IMS-call-SMS-and-registration-objects-.patch \
    file://0023-qti_cne-tell-Qualcomm-s-cnd-about-Wi-Fi-for-VoWiFi.patch \
    file://0024-qti_ims-switch-VoWiFi-and-SMS-over-IP-on-through-IIm.patch \
    file://0025-qti_cne-tell-cnd-that-Wi-Fi-is-validated-when-ConnMa.patch \
    file://0026-qti_radio_ext-track-the-network-IMS-is-registered-ov.patch \
    file://0027-qti_ims-report-which-network-IMS-is-registered-over.patch \
    file://0028-qti_ims_call-flag-the-calls-carried-over-Wi-Fi.patch \
    file://0029-qti_ims-send-the-IMS-settings-again-after-a-SIM-chan.patch \
    file://0030-qti_ims_call-let-SRVCC-move-the-IMS-calls-to-CS-read.patch \
    file://0031-qti_ims_call-keep-held-calls-over-a-HIDL-handover.patch \
    file://0032-qti_ims-send-the-IMS-settings-again-when-the-modem-l.patch \
    file://0033-qti_ims_call-report-a-remote-hold-to-oFono-HIDL-onSu.patch \
    file://0034-qti_cne-get-cnd-s-IServer-from-its-data-HAL-factory-.patch \
    file://0035-qti_cne-send-the-Wi-Fi-status-as-2.2-where-cnd-s-ISe.patch \
    file://0036-qti_ims-check-the-Wi-Fi-calling-preference-too-and-t.patch \
"
SRCREV = "71b9d419c3628b10208b04d0e5117f33815a1ac6"

PV = "0.0.1+git"
PR = "r10"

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
