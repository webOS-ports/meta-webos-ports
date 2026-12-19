SUMMARY = "Voice call management engine"
LICENSE = "GPL-2.0-only"
LIC_FILES_CHKSUM = "file://src/main.cpp;beginline=1;endline=18;md5=a513bca9b17080e89422924a39fd0eb0"

DEPENDS += "qtbase qtmultimedia qtpositioning libqofono"

PV = "0.9.0+git"
PR = "r5"
SRCREV = "648ff950747c572091ba40327afb1aea22955ba8"

inherit qt6-qmake
inherit systemd
inherit pkgconfig

SRC_URI = "git://github.com/sailfishos/voicecall.git;protocol=https;branch=master \
           file://voicecall-manager.service \
           file://voicecall-manager.role.json \
           file://voicecall-manager.perm.json \
           file://voicecall-manager.manifest.json \
           file://0001-voicecall-Support-building-against-Qt-6.patch \
           file://0002-voicecall-Build-without-mlite-and-ssu-sysinfo.patch \
           file://0003-voicecall-Report-an-ended-incoming-call-as-disconnec.patch \
           file://0004-voicecall-Implement-merge-and-split-in-the-ofono-plu.patch \
           file://0005-build-Build-warning-clean-with-GCC-and-Clang.patch \
           file://0006-voicecall-Forget-a-provider-s-calls-when-it-goes-awa.patch \
           file://0007-plugins-Don-t-un-mute-the-microphone-with-the-speake.patch \
           file://0008-ofono-Fix-call-reporting-make-providers-for-existing.patch \
           file://0009-telepathy-Fix-farstream-callback-lifetimes-DTMF-and-.patch \
           file://0010-declarative-Fix-recordings-reconnection-and-conferen.patch \
           file://0011-cellbroadcast-Keep-suppressed-alerts-down-keep-alert.patch \
           file://0012-tests-Add-a-hardening-harness-sanitizers-valgrind-an.patch \
           file://0013-voicecall-Keep-an-ended-call-on-D-Bus-until-its-last.patch \
           file://0014-voicecall-Expose-VoWiFi-call-bearers.-JB-64920.patch \
           file://0015-voicecall-Say-whether-a-call-is-carried-over-IMS.patch \
           file://0016-oneshot-Don-t-follow-user-controlled-links-when-movi.patch \
           file://0017-ofono-Report-a-call-held-by-the-remote-party.patch \
           file://0018-plugins-Make-the-MCE-plugin-optional.patch \
           file://0019-ofono-Report-a-call-the-remote-party-made-part-of-a-.patch \
           file://0020-tests-Let-the-hardening-harness-pass-on-a-current-ho.patch \
           file://0021-cellbroadcast-Back-off-when-the-modem-keeps-refusing.patch \
"

#enable debugging in voicecall. This is now merged upstream so we don't need patches anymore to enable this for each individual file.
EXTRA_QMAKEVARS_PRE += "CONFIG+=enable-debug VOICECALL_INSTALL_LIBDIR=${libdir}"
# LuneOS has no MCE: its plugin would only fail a D-Bus call on every call
# state change. luna-displaymanager takes the call state from audiod.
EXTRA_QMAKEVARS_PRE += "CONFIG+=disable-mce"

# Separated build dirs doesn't work with this component currently due to the way it deals
# with its self build dependencies.
B = "${S}"

SYSTEMD_PACKAGES = "${PN}"
SYSTEMD_SERVICE:${PN} = "voicecall-manager.service"

do_install:append() {
    install -d ${D}${systemd_unitdir}/system
    install -m 0644 ${UNPACKDIR}/voicecall-manager.service ${D}${systemd_unitdir}/system/

    # The cell broadcast geofence asks the LuneOS Qt position plugin for a
    # fix. That plugin calls com.webos.service.location over luna-service2 as
    # qtpositioning_<applicationName>, so voicecall-manager needs a role that
    # may claim that name and the location.query group for it; without them
    # the plugin cannot register and every geofenced alert waits out its
    # deadline and is shown regardless of where the phone is. The hub only
    # reads role and permission files that a manifest lists.
    install -d ${D}${datadir}/luna-service2/roles.d \
               ${D}${datadir}/luna-service2/client-permissions.d \
               ${D}${datadir}/luna-service2/manifests.d
    install -m 0644 ${UNPACKDIR}/voicecall-manager.role.json ${D}${datadir}/luna-service2/roles.d/
    install -m 0644 ${UNPACKDIR}/voicecall-manager.perm.json ${D}${datadir}/luna-service2/client-permissions.d/
    install -m 0644 ${UNPACKDIR}/voicecall-manager.manifest.json ${D}${datadir}/luna-service2/manifests.d/
}

# The cell broadcast controller reads its channel catalog from
# /usr/share/cell-broadcast-provider-info/channels.json. Without it cell
# broadcast just reports itself unavailable; calls are unaffected, so recommend
# rather than depend.
RRECOMMENDS:${PN} += "cell-broadcast-provider-info"

FILES:${PN} += "${OE_QMAKE_PATH_QML} \
                ${libdir}/oneshot.d \
                ${datadir}/ngfd \
                ${datadir}/luna-service2 \
"

# The unit tests (tests/tests.pro) install under /opt/tests/voicecall, with
# a tests.xml for test-definition runners. They run on the device without
# a modem: the oFono, mlite and position source parts are faked.
PACKAGES =+ "${PN}-tests"
FILES:${PN}-tests = "/opt/tests"

# QtTest compiles the build directory into every test as
# QT_TESTCASE_BUILDDIR, QFINDTESTDATA's last fallback, which leaves TMPDIR
# in the binaries [buildpaths]. The tests look next to their own binary
# first; point the fallback at the installed tests too. qmake only writes
# the subdirectory Makefiles when make gets there, so have them written
# now (qmake_all). B is S, so also drop test objects of an earlier build:
# make does not rebuild them for a changed define.
do_configure:append() {
    oe_runmake -C ${B} qmake_all
    sed -i -e "s#QT_TESTCASE_BUILDDIR='[^']*'#QT_TESTCASE_BUILDDIR='\"/opt/tests/voicecall\"'#" \
        ${B}/tests/Makefile.*
    find ${B}/tests -name '*.o' -delete
}
