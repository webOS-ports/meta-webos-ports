SUMMARY = "KeyMint bridge: hardware-backed KeyMint from the Halium container in Waydroid"
DESCRIPTION = "The LuneOS half of luneos-keymint-bridge: boot services and the \
kmbridgectl helper that run the bridge. A server inside the 'android' LXC serves \
the container's real hardware-backed KeyMint, RKP and Gatekeeper on root-only \
Unix sockets, and clients that Waydroid's init starts register them there in \
place of the software HALs, so Waydroid's keystore2 and gatekeeperd use the device \
TEE. The Android half (kmbridge, kmbridge-gk) ships in the Halium GSI \
(external/luneos-keymint-bridge, Android.bp). The bridge is off by default; turn \
it on per device with 'kmbridgectl enable --reset-waydroid'."
AUTHOR = "Herman van Hazendonk <github.com@herrie.org>"
HOMEPAGE = "https://github.com/webOS-ports/luneos-keymint-bridge"
SECTION = "webos/base"

LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://LICENSE;md5=89aea4e17d99a7cacdbeed46a0096b10"

# The repository is private, so the bridge is only built where this is set, in
# local.conf or a file it includes (luneos-secrets' secrets.conf):
#
#   LUNEOS_KEYMINT_BRIDGE = "1"
#
# Unset, this recipe is skipped and packagegroup-luneos-extended leaves it out:
# Waydroid then uses its software KeyMint, as it does while the bridge is off.
LUNEOS_KEYMINT_BRIDGE ??= "0"

python () {
    if not bb.utils.to_boolean(d.getVar('LUNEOS_KEYMINT_BRIDGE')):
        raise bb.parse.SkipRecipe('LUNEOS_KEYMINT_BRIDGE is not set (luneos-secrets); the repository is private')
}

# Over ssh, with the key GitHub knows you by: bitbake cannot ask for the user
# name and token that https needs for a private repository.
SRC_URI = "git://git@github.com/webOS-ports/luneos-keymint-bridge.git;protocol=ssh;branch=main"
SRCREV = "38a5c361dad6c7b0133675ca062a0dcd5d049e24"
PV = "0.1+git${SRCPV}"

# The bridge drives the Android container and Waydroid at runtime, so it only
# does anything on a halium machine.
COMPATIBLE_MACHINE = "^$"
COMPATIBLE_MACHINE:halium = "halium"

# Everything run as root lives on the read-only rootfs; the state directory
# holds only the on/off flag that every unit checks (ConditionPathExists).
KMB_LIBEXEC = "${libexecdir}/keymint-bridge"
KMB_STATE = "${localstatedir}/lib/keymint-bridge"

inherit systemd

# Nothing to build here: the Android half (kmbridge) is built by soong into the
# GSI; this recipe installs only the LuneOS-side orchestration.
do_compile[noexec] = "1"

do_install() {
    install -d ${D}${KMB_LIBEXEC} ${D}${KMB_LIBEXEC}/waydroid
    install -m 0644 ${S}/scripts/common.sh    ${D}${KMB_LIBEXEC}/common.sh
    install -m 0755 ${S}/scripts/kmbridge-run ${D}${KMB_LIBEXEC}/kmbridge-run
    # Put into Waydroid's overlay by kmbridge-run while the bridge is on
    install -m 0644 ${S}/waydroid/zz-luneos-kmbridge.rc ${D}${KMB_LIBEXEC}/waydroid/
    install -m 0644 ${S}/waydroid/luneos-kmbridge.xml   ${D}${KMB_LIBEXEC}/waydroid/

    install -d ${D}${systemd_system_unitdir}
    for u in kmbridge@.socket kmbridge-server@.service kmbridge-waydroid.service; do
        install -m 0644 ${S}/systemd/$u ${D}${systemd_system_unitdir}/$u
    done

    install -d -m 0700 ${D}${KMB_STATE}

    install -d ${D}${bindir}
    install -m 0755 ${S}/scripts/kmbridgectl ${D}${bindir}/kmbridgectl
}

# Enabled at build time (the rootfs is read-only); each socket does nothing
# until kmbridgectl enable creates the flag, and the servers are started by
# their sockets. kmbridge-waydroid puts the Waydroid-side clients into
# Waydroid's overlay, or takes them out, before each container start.
SYSTEMD_SERVICE:${PN} = "kmbridge@km.socket kmbridge@rkp.socket kmbridge@gk.socket \
    kmbridge-waydroid.service"
SYSTEMD_AUTO_ENABLE:${PN} = "enable"

FILES:${PN} += "${KMB_LIBEXEC} ${KMB_STATE} ${systemd_system_unitdir}"

RDEPENDS:${PN} = "lxc"
