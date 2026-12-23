SUMMARY = "KeyMint bridge: hardware-backed KeyMint from the Halium container in Waydroid"
DESCRIPTION = "The LuneOS half of luneos-keymint-bridge: boot services and the \
kmbridgectl helper that run the bridge. A server inside the 'android' LXC serves \
the container's real hardware-backed IKeyMintDevice over a libbinder RPC socket, \
and a client inside Waydroid registers it there in place of the software keymint, \
so Waydroid's keystore2 uses the device TEE. The Android half (kmbridge) ships in \
the Halium GSI (external/luneos-keymint-bridge, Android.bp). The bridge is off by \
default; enable it per device with 'kmbridgectl install && kmbridgectl enable'."
AUTHOR = "Herman van Hazendonk <github.com@herrie.org>"
HOMEPAGE = "https://github.com/webOS-ports/luneos-keymint-bridge"
SECTION = "webos/base"

LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://LICENSE;md5=89aea4e17d99a7cacdbeed46a0096b10"

# NOTE: the repository is currently private; an anonymous CI/Jenkins fetch will
# fail until it is made public or a deploy key is configured for this layer.
SRC_URI = "git://github.com/webOS-ports/luneos-keymint-bridge.git;protocol=https;branch=main"
SRCREV = "b35acfab95c251cb84ad69da918c3ec404290087"
PV = "0.1+git${SRCPV}"

# The bridge drives the Android container and Waydroid at runtime, so it only
# does anything on a halium machine.
COMPATIBLE_MACHINE = "^$"
COMPATIBLE_MACHINE:halium = "halium"

KMB = "${localstatedir}/lib/keymint-bridge"

# Nothing to build here: the Android half (kmbridge) is built by soong into the
# GSI; this recipe installs only the LuneOS-side orchestration.
do_compile[noexec] = "1"

do_install() {
    install -d ${D}${KMB}
    install -m 0644 ${S}/scripts/common.sh            ${D}${KMB}/common.sh
    install -m 0755 ${S}/scripts/kmbridge-stage.sh     ${D}${KMB}/kmbridge-stage.sh
    install -m 0644 ${S}/systemd/kmbridge-server.service ${D}${KMB}/kmbridge-server.service
    install -m 0644 ${S}/systemd/kmbridge-client.service ${D}${KMB}/kmbridge-client.service

    install -d ${D}${bindir}
    install -m 0755 ${S}/scripts/kmbridgectl ${D}${bindir}/kmbridgectl
}

FILES:${PN} += "${KMB}"

# kmbridgectl drives systemd and the Android container; the units call lxc and
# waydroid (waydroid is pulled into the image elsewhere, as for the widevine bridge).
RDEPENDS:${PN} = "lxc"
