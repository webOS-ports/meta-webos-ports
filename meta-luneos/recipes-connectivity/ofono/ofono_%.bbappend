FILESEXTRAPATHS:prepend := "${THISDIR}/${PN}:"

# oe-core's ofono_2.19.bb sets no PR. Without one here, a rebuilt package
# carries the same version as the installed one and opkg won't upgrade it.
# Bump it whenever the patches below change what is built.
PR = "r25"

# The modem stack differs per machine class. The default is the mainline
# kernel stack; a Halium device instead drives its modem through
# ofono-binder-plugin, which needs the extension APIs, and must not pull in
# the mainline stack. Everything else is identical, so one oFono now serves
# both; ofono-halium is retired.
OFONO_MODEM_STACK_RDEPENDS = "libsmdpkt-wrapper libqmi libmbim libqrtr-glib"
# dummy-netd answers bionic's getaddrinfo() for the vendor side: without it no
# vendor daemon resolves a name, and on MediaTek epdg_wod never finds its ePDG
# (no VoWiFi). Its unit orders itself before ofono.
OFONO_MODEM_STACK_RDEPENDS:halium = "ofono-ext ofono-ext-plugin ofono-binder-plugin libgbinder-tools dummy-netd"
RDEPENDS:${PN} += "mobile-broadband-provider-info ofono-conf ${OFONO_MODEM_STACK_RDEPENDS}"

SRC_URI:append = " \
  file://0001-common-create-GList-helper-ofono_call_compare.patch \
  file://0002-common-atmodem-move-at_util_call_compare_by_status-t.patch \
  file://0003-common-atmodem-move-at_util_call_compare_by_id-to-dr.patch \
  file://0004-add-call-list-helper-to-manage-voice-call-lists.patch \
  file://0006-Allow-qmi-qrtr-without-data.patch \
  file://0007-sim-add-org.ofono.EuiccManager-interface.patch \
  file://0008-qmimodem-add-logical-channel-support.patch \
  file://0009-gobi-support-embedded-QMUX-modems-on-BAM-DMUX-SoCs.patch \
  file://msm-modem-uim-selection.sh \
  file://ofono-binder-wait.sh \
  file://ofono.service \
  file://ofono-halium.service \
  file://70-ofono-modem.rules \
  file://ofono.service.d/luneos-hardening.conf \
"

# Series that lets out-of-tree plugins supply atom drivers again, and that
# provides the APIs the Sailfish extension layer is written against.
# oFono 2.x removed runtime driver registration in favour of link-time
# collection, which no dlopen()ed plugin can join.
#
# Each patch stands alone and is shaped to be sent upstream. Keep them
# separate: squashing is what makes a version bump expensive.
SRC_URI:append = " \
  file://0100-build-export-daemon-internals-to-external-plugins.patch \
  file://0101-core-add-a-runtime-atom-driver-registry.patch \
  file://0102-core-restore-the-public-atom-driver-registration-API.patch \
  file://0103-core-make-the-shared-3GPP-enumerations-public.patch \
  file://0104-core-expose-the-atom-accessors-external-drivers-need.patch \
  file://0105-core-answer-the-legacy-provisioning-API-from-the-pro.patch \
  file://0106-core-add-the-public-helper-facade-from-ofono-misc.h.patch \
  file://0107-core-let-plugins-use-oFono-s-storage-directory.patch \
  file://0108-core-add-SIM-iccid-imsi-watches-and-the-netreg-opera.patch \
  file://0109-core-let-callers-build-a-PropertyChanged-signal-with.patch \
  file://0110-core-add-open_channel2-and-the-STK-ready-callback.patch \
  file://0111-core-restore-Sailfish-s-exact-SIM-driver-version-bou.patch \
  file://0112-core-make-the-public-headers-self-contained.patch \
  file://0113-build-make-the-installed-headers-usable-from-out-of-.patch \
  file://0114-radio-settings-never-report-a-technology-preference-.patch \
  file://0115-ussd-accept-pre-decoded-UTF-8-from-drivers.patch \
  file://0116-sim-do-not-walk-a-freed-watch-list-in-open_channel_cb.patch \
  file://0117-hfp_ag_bluez5-register-the-profile-again-when-BlueZ-r.patch \
  file://0118-unit-test-that-the-HFP-AG-profile-follows-BlueZ.patch \
  file://0119-emulator-let-one-emulator-serve-several-modems.patch \
  file://0120-emulator-keep-the-command-handlers-of-each-modem-apa.patch \
  file://0121-emulator-merge-the-call-indicators-of-all-modems.patch \
  file://0122-voicecall-answer-headset-commands-on-the-modem-that.patch \
  file://0123-hfp_ag_bluez5-serve-every-voice-capable-modem-from-o.patch \
  file://0124-hfp_ag_bluez5-remove-the-HUP-watch-together-with-its.patch \
  file://0125-emulator-accept-AT-BAC-with-CVSD-anywhere-in-the-lis.patch \
  file://0126-unit-test-one-HFP-emulator-serving-the-calls-of-two.patch \
  file://0127-unit-test-that-each-headset-gets-every-voice-capable.patch \
  file://0128-emulator-do-not-write-to-a-headset-whose-link-has-gone.patch \
  file://0129-smsutil-take-cell-broadcast-topics-up-to-9999.patch \
  file://0130-cbs-a-public-warning-is-not-a-base-station-id.patch \
  file://0131-unit-decode-the-pages-of-a-real-NL-Alert.patch \
  file://0132-core-add-a-queue-for-D-Bus-requests.patch \
  file://0133-unit-test-the-D-Bus-request-queue.patch \
  file://0134-network-queue-Scan-and-Register-requests.patch \
  file://0135-radio-settings-queue-requests.patch \
  file://0136-sms-queue-GetProperties-requests-while-waiting-for-s.patch \
  file://0137-call-forwarding-allow-multiple-pending-GetProperties.patch \
  file://0138-unit-test-the-atoms-that-queue-D-Bus-requests.patch \
  file://0139-sim-forget-the-IMPI-when-the-SIM-state-is-freed.patch \
  file://0140-sim-let-an-LPA-reset-the-card-through-EuiccManager.patch \
  file://0141-unit-test-EuiccManager.ResetCard.patch \
  file://0142-sim-report-the-card-slots-when-there-is-no-card.patch \
  file://0143-unit-test-the-card-slots-with-no-card-present.patch \
  file://0144-common-name-the-5G-access-technologies.patch \
  file://0145-plugins-report-SMS-status-reports-on-D-Bus-org.ofono.patch \
  file://0146-unit-test-the-SMS-status-report-signal.patch \
  file://0147-provision-keep-the-best-access-point-of-each-type.patch \
  file://0148-provisiontool-merge-providers-that-share-an-MCC-MNC.patch \
  file://0149-gprs-add-an-XCAP-context-type.patch \
  file://0150-gprs-provision-the-XCAP-access-point-of-a-SIM-that-h.patch \
  file://0151-unit-test-provisioning-an-XCAP-access-point.patch \
  file://0152-voicecall-say-whether-a-call-is-carried-over-IMS.patch \
  file://0153-unit-test-the-IMS-property-of-a-call.patch \
  file://0154-sim-auth-parse-an-AKA-answer-that-ends-in-its-status.patch \
  file://0155-unit-test-AKA-answers-that-end-in-their-status-word.patch \
  file://0156-ims-say-which-access-technology-IMS-is-registered-ov.patch \
  file://0157-unit-test-the-IMS-registration-technology.patch \
  file://0158-voicecall-say-which-bearer-a-call-uses.patch \
  file://0159-unit-test-the-bearer-of-a-call.patch \
  file://0160-voicecall-let-a-driver-allow-dialling-while-the-mode.patch \
  file://0161-unit-test-dialling-while-the-modem-is-offline.patch \
  file://0162-sms-send-over-IMS-while-the-modem-is-offline.patch \
  file://0163-unit-test-sending-an-SMS-over-IMS-while-the-modem-is.patch \
  file://0164-ims-say-which-Wi-Fi-calling-preference-the-modem-has.patch \
  file://0165-unit-test-the-IMS-Wi-Fi-calling-preference.patch \
  file://0166-simfs-keep-the-path-of-a-file-for-its-records-and-it.patch \
  file://0167-phonebook-give-each-SIM-record-its-index-and-let-it-.patch \
  file://0168-phonebook-add-a-generic-driver-for-the-SIM-s-own-pho.patch \
  file://0169-unit-test-the-SIM-phonebook.patch \
  file://0170-qmimodem-list-the-applications-on-the-card.patch \
  file://0171-unit-test-the-application-list-from-the-QMI-card-sta.patch \
  file://0172-gobi-create-the-SIM-authentication-atom.patch \
  file://0173-qmimodem-fetch-a-T-0-card-s-answer-with-GET-RESPONSE.patch \
  file://0174-unit-test-fetching-a-T-0-answer-with-GET-RESPONSE.patch \
  file://0175-qmimodem-report-a-call-s-IMS-flag-and-its-cellular-b.patch \
  file://0176-qmimodem-report-the-modem-s-IMS-registration.patch \
  file://0177-qmimodem-route-SMS-status-reports-to-ofono_sms_statu.patch \
  file://0178-qmimodem-implement-CHLD-supplementary-call-control.patch \
  file://0179-sim-auth-end-every-request-one-way-closing-its-chann.patch \
  file://0180-sim-auth-tell-the-card-rejecting-AUTN-apart-from-oth.patch \
  file://0181-sim-auth-queue-authentication-requests-instead-of-an.patch \
  file://0182-qmimodem-open-a-logical-channel-with-the-AID-s-own-l.patch \
  file://0183-sim-close-the-channel-just-opened-when-its-watchers.patch \
  file://0184-unit-test-UmtsAuthenticate-and-GsmAuthenticate.patch \
  file://0185-qmimodem-report-each-call-list-change-once-in-call-i.patch \
  file://0186-qmimodem-ignore-a-call-status-whose-remote-numbers-a.patch \
  file://0187-qmimodem-show-an-IMS-conference-as-a-multiparty-call.patch \
  file://0188-qmimodem-report-when-the-far-end-holds-a-call-or-mak.patch \
  file://0189-qmimodem-switch-the-modem-s-IMS-off-and-on.patch \
  file://0190-ims-let-WfcPreference-be-set-where-the-modem-has-non.patch \
  file://0191-voicecall-show-calls-of-an-IMS-client-on-the-host-be.patch \
  file://0192-hfp_ag_bluez5-take-the-HUP-watch-out-of-epoll-before.patch \
  file://0193-unit-test-hfp-ag-bluez5-drops-the-HUP-watch-from-epo.patch \
  file://0194-data-reach-Free-Mobile-s-MMSC-directly-at-its-address.patch \
  file://0195-sim-ignore-a-SIM-refresh-while-no-card-is-present.patch \
  file://0196-gprs-provision-the-access-point-the-modem-attaches-w.patch \
  file://0197-unit-test-provisioning-the-access-point-to-attach-wi.patch \
  file://0198-gprs-tell-watchers-when-a-context-s-settings-change.patch \
"

# The XCAP access point of each network, which oFono's own provider data
# lacks: the modem needs it for supplementary services on LTE (call
# forwarding, waiting, barring, caller ID), or it makes every such request
# on the circuit-switched network and takes the phone off LTE each time.
# Built from Android's APN lists by xcap-apns.py, which says where from.
SRC_URI:append = " file://xcap-apns.json"

# Add them to data/provision.json before provision.db is built from it.
# Only for networks the database already has, so a network never ends up
# with an XCAP context and no internet one.
python ofono_add_xcap_apns() {
    import json
    import os

    path = os.path.join(d.getVar('S'), 'data', 'provision.json')
    with open(path) as f:
        providers = json.load(f)

    if any('xcap' in apn.get('type', [])
           for p in providers for apn in p['apns']):
        return

    known = {i for p in providers if 'spn' not in p for i in p['ids']}

    with open(os.path.join(d.getVar('UNPACKDIR'), 'xcap-apns.json')) as f:
        xcap = [p for p in json.load(f) if p['ids'][0] in known]

    with open(path, 'w') as f:
        json.dump(providers + xcap, f, indent=2, ensure_ascii=False)
        f.write('\n')

    bb.note('Added the XCAP access points of %d networks' % len(xcap))
}
do_patch[postfuncs] += "ofono_add_xcap_apns"

# The access point to attach with where it is not the internet one (the IMS
# one on Verizon, none at all on Vodafone DE, Orange FR and others), and the
# MMS access point where the database has none (Verizon among them): from
# Android's APN list by attach-mms-apns.py, which says where from. Again only
# for networks the database has, and only a type the network lacks.
SRC_URI:append = " file://attach-mms-apns.json"

python ofono_add_attach_mms_apns() {
    import json
    import os

    path = os.path.join(d.getVar('S'), 'data', 'provision.json')
    with open(path) as f:
        providers = json.load(f)

    # An access point of type "ia" alone is only ever added here
    if any(apn.get('type') == ['ia'] for p in providers for apn in p['apns']):
        return

    known = {i for p in providers if 'spn' not in p for i in p['ids']}

    def having(kind):
        return {i for p in providers if 'spn' not in p
                for apn in p['apns'] if kind in apn.get('type', [])
                for i in p['ids']}

    lacking = {'ia': known - having('ia'), 'mms': known - having('mms')}

    with open(os.path.join(d.getVar('UNPACKDIR'), 'attach-mms-apns.json')) as f:
        found = json.load(f)

    added = []
    counts = {'ia': 0, 'mms': 0}
    for p in found:
        net = p['ids'][0]
        apns = [apn for apn in p['apns']
                if net in lacking[apn['type'][0]]]
        for apn in apns:
            counts[apn['type'][0]] += 1
        if apns:
            added.append(dict(p, apns=apns))

    with open(path, 'w') as f:
        json.dump(providers + added, f, indent=2, ensure_ascii=False)
        f.write('\n')

    bb.note('Added the initial attach access points of %d networks and the '
            'MMS ones of %d' % (counts['ia'], counts['mms']))
}
do_patch[postfuncs] += "ofono_add_attach_mms_apns"

# On Halium the modem is driven by ofono-binder-plugin. The in-tree ril
# driver also claims /ril_0 and gets there first, so binder registration
# fails with "Modem register failed on path /ril_0". ofono-halium built
# with --disable-rilmodem for the same reason.
# --disable-rilmodem: the in-tree ril driver claims /ril_0 before the binder
# plugin can, and binder registration then fails with -5.
#
# --disable-qmimodem: this builds plugins/qrtrqmi.c, and udevng then creates a
# 'qrtrsoc' embedded modem for the same hardware the vendor RIL owns. Two
# clients on one modem, and qcrild dies. ofono-halium never had qmi support at
# all, which is why this only appeared after the move to upstream oFono.
#
# --disable-mbimmodem: same reasoning, and it drops the libmbim dependency.
EXTRA_OECONF:append:halium = " --disable-rilmodem --disable-qmimodem --disable-mbimmodem"

SERVICE_FILE = "ofono.service"

# Halium gets its own unit. The mainline one runs msm-modem-uim-selection.sh
# as ExecStartPre, which probes for a Qualcomm QMI modem that a binder device
# does not have; it blocks startup for minutes and then reports "No modem
# available". The Halium unit also passes --nobacktrace and picks up
# $OFONO_DEBUG from /etc/ofono/*.conf.
SERVICE_FILE:halium = "ofono-halium.service"

do_install:append() {
    # Override default system service configuration
    install -d ${D}${systemd_unitdir}/system
    install -m 0644 ${UNPACKDIR}/${SERVICE_FILE} ${D}${systemd_unitdir}/system/ofono.service

    if [ -e ${UNPACKDIR}/msm-modem-uim-selection.sh ] && \
       [ "${SERVICE_FILE}" = "ofono.service" ]; then
        # Install shell script which can help with MSM modems
        install -d ${D}${sbindir}
        install -m 0755 ${UNPACKDIR}/msm-modem-uim-selection.sh ${D}${sbindir}/msm-modem-uim-selection.sh
    fi

    # Halium only: binder slot readiness probe, invoked from ofono-halium.service.
    if [ "${SERVICE_FILE}" = "ofono-halium.service" ]; then
        install -d ${D}${sbindir}
        install -m 0755 ${UNPACKDIR}/ofono-binder-wait.sh ${D}${sbindir}/ofono-binder-wait.sh
    fi

    # Sandbox for both units; see the file for what ofonod still needs.
    install -D -m 0644 ${UNPACKDIR}/ofono.service.d/luneos-hardening.conf \
        ${D}${systemd_unitdir}/system/ofono.service.d/luneos-hardening.conf

    # The provider database provision.db is built from, as readable JSON:
    # the Settings app lists from it every access point of the SIM's
    # network, where ofono itself keeps only one per type.
    install -m 0644 ${S}/data/provision.json ${D}${datadir}/ofono/provision.json

    if [ -e ${UNPACKDIR}/70-ofono-modem.rules ]; then
        # Install udev rule for mainline modem
        install -d ${D}${sysconfdir}/udev/rules.d
        install -m 0644 ${UNPACKDIR}/70-ofono-modem.rules ${D}${sysconfdir}/udev/rules.d/70-ofono-modem.rules
    fi
}

# meta-systemd sets this to disable but we as distro want it to be enabled by default
SYSTEMD_AUTO_ENABLE:forcevariable = "enable"

RDEPENDS:${PN}-tests += "python3"
