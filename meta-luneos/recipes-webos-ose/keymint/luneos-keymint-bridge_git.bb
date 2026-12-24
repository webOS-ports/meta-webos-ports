SUMMARY = "KeyMint bridge: hardware-backed KeyMint from the Halium container in Waydroid"
DESCRIPTION = "The LuneOS half of luneos-keymint-bridge: boot services and the \
kmbridgectl helper that run the bridge. A server inside the 'android' LXC serves \
the container's real hardware-backed IKeyMintDevice on a root-only Unix socket, \
and a client inside Waydroid registers it there in place of the software keymint, \
so Waydroid's keystore2 uses the device TEE. The Android half (kmbridge) ships in \
the Halium GSI (external/luneos-keymint-bridge, Android.bp). The bridge is off by \
default; turn it on per device with 'kmbridgectl enable'."
AUTHOR = "Herman van Hazendonk <github.com@herrie.org>"
HOMEPAGE = "https://github.com/webOS-ports/luneos-keymint-bridge"
SECTION = "webos/base"

LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://LICENSE;md5=89aea4e17d99a7cacdbeed46a0096b10"

# NOTE: the repository is currently private; an anonymous CI/Jenkins fetch will
# fail until it is made public or a deploy key is configured for this layer.
SRC_URI = "git://github.com/webOS-ports/luneos-keymint-bridge.git;protocol=https;branch=herrie/begin-rkp-and-hardening"
SRCREV = "5267bb10458db4114cda026b628194ed50f18bfb"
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
    install -d ${D}${KMB_LIBEXEC}
    install -m 0644 ${S}/scripts/common.sh    ${D}${KMB_LIBEXEC}/common.sh
    install -m 0755 ${S}/scripts/kmbridge-run ${D}${KMB_LIBEXEC}/kmbridge-run

    install -d ${D}${systemd_system_unitdir}
    for u in kmbridge-km.socket kmbridge-rkp.socket \
             kmbridge-server.service kmbridge-rkp-server.service \
             kmbridge-client.service kmbridge-rkp-client.service; do
        install -m 0644 ${S}/systemd/$u ${D}${systemd_system_unitdir}/$u
    done

    install -d -m 0700 ${D}${KMB_STATE}

    install -d ${D}${bindir}
    install -m 0755 ${S}/scripts/kmbridgectl ${D}${bindir}/kmbridgectl
}

# Enabled at build time (the rootfs is read-only); each unit does nothing
# until kmbridgectl enable creates the flag. The servers are socket-activated.
SYSTEMD_SERVICE:${PN} = "kmbridge-km.socket kmbridge-rkp.socket \
    kmbridge-client.service kmbridge-rkp-client.service"
SYSTEMD_AUTO_ENABLE:${PN} = "enable"

FILES:${PN} += "${KMB_LIBEXEC} ${KMB_STATE} ${systemd_system_unitdir}"

RDEPENDS:${PN} = "lxc"
