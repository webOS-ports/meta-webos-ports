SUMMARY = "On-device installer for the legacy webOS PDK games runtime"
DESCRIPTION = "Downloads, when the owner opts in at First Use (the \
enableLegacyPdk preference) and confirms, what legacy webOS PDK games need \
and sets it up in /var/lib/pdk, which /opt/pdk points at: Debian armel \
libraries from Debian, Palm's webOS libraries and fonts from where the image's \
builder hosts them, and pdk-luneos's armel shims and pdk-run. LuneOS ships \
only this installer (free software); Palm's files are never in the image, the \
way widevine-installer works for Google's Widevine CDM. See docs/installer.md \
in pdk-luneos."
AUTHOR = "Herman van Hazendonk <github.com@herrie.org>"
HOMEPAGE = "https://github.com/webOS-ports/pdk-luneos"
SECTION = "webos/base"
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://LICENSE;md5=89aea4e17d99a7cacdbeed46a0096b10"

PDK_GIT_REPO ?= "git://github.com/webOS-ports/pdk-luneos.git"
SRC_URI = "${PDK_GIT_REPO};protocol=https;branch=main"
SRCREV = "c285229412eedcfcdf8b15599726110ff0d6a5ef"
PV = "1.0.0+git"

# Where the two downloads that are not Debian's come from, written to
# /etc/pdk/sources.conf: assets of a dated release of webOS-ports/legacy-compat,
# whose README says how each is built. A tarball cannot carry its own checksum,
# so they are pinned here. Set a URL empty to leave it out: with no shims URL
# the installer does nothing, and with no overlay URL it installs without
# Palm's files (fewer titles run).
LEGACY_COMPAT_RELEASE ?= "https://github.com/webOS-ports/legacy-compat/releases/download/20261203"
#   the shims and pdk-run: pdk-luneos's "make dist" at SRCREV
PDK_SHIMS_URL ?= "${LEGACY_COMPAT_RELEASE}/pdk-luneos-armel-c285229.tar.xz"
PDK_SHIMS_SHA256 ?= "8f0e9743648bd8b33dfc10990ac178b28274f66cd21bc4ec116b164943a85247"
PDK_SHIMS_SIZE ?= "40472"
#   HP Palm's libraries and fonts: pdk-luneos's tools/mk-palm-overlay
PDK_PALM_OVERLAY_URL ?= "${LEGACY_COMPAT_RELEASE}/palm-overlay-1.tar.xz"
PDK_PALM_OVERLAY_SHA256 ?= "c29a8d66e45182eba92d1fea725cec493a3a57432d316eb61c173357d14ff6cc"
PDK_PALM_OVERLAY_SIZE ?= "24704268"

PDK_PREFIX = "/opt/pdk"
PDK_DEST = "${localstatedir}/lib/pdk"

do_configure[noexec] = "1"
do_compile[noexec] = "1"

inherit systemd
# The path unit runs the installer when the opt-in is set; the service also at
# each online boot, which covers an opt-in made offline and image updates that
# pin other files.
SYSTEMD_SERVICE:${PN} = "pdk-install.path pdk-install.service"
SYSTEMD_AUTO_ENABLE = "enable"

do_install() {
    install -d ${D}${bindir}
    install -m 0755 ${S}/tools/installer/pdk-install           ${D}${bindir}/pdk-install
    install -m 0755 ${S}/tools/installer/pdk-install-ifenabled ${D}${bindir}/pdk-install-ifenabled
    install -d ${D}${systemd_system_unitdir}
    install -m 0644 ${S}/tools/installer/pdk-install.service ${D}${systemd_system_unitdir}/
    install -m 0644 ${S}/tools/installer/pdk-install.path    ${D}${systemd_system_unitdir}/

    install -d ${D}${libexecdir}/pdk ${D}${datadir}/pdk
    install -m 0755 ${S}/tools/pdk-sysroot-assemble ${D}${libexecdir}/pdk/pdk-sysroot-assemble
    install -m 0644 ${S}/tools/debian-armel.lock    ${D}${datadir}/pdk/debian-armel.lock

    install -d ${D}${sysconfdir}/pdk
    cat > ${D}${sysconfdir}/pdk/sources.conf <<EOF
# Written by the pdk-installer recipe; read by ${bindir}/pdk-install.
PDK_DEST='${PDK_DEST}'
PDK_ASSEMBLE='${libexecdir}/pdk/pdk-sysroot-assemble'
PDK_LOCK='${datadir}/pdk/debian-armel.lock'
PDK_SHIMS_URL='${PDK_SHIMS_URL}'
PDK_SHIMS_SHA256='${PDK_SHIMS_SHA256}'
PDK_SHIMS_SIZE='${PDK_SHIMS_SIZE}'
PDK_OVERLAY_URL='${PDK_PALM_OVERLAY_URL}'
PDK_OVERLAY_SHA256='${PDK_PALM_OVERLAY_SHA256}'
PDK_OVERLAY_SIZE='${PDK_PALM_OVERLAY_SIZE}'
EOF

    # /opt is read-only on an image with a read-only root; what is downloaded
    # lives under /var, and /opt/pdk is where pdk-run, appinstalld and the
    # titles' interpreter expect it.
    install -d ${D}/opt
    ln -sf ${PDK_DEST} ${D}${PDK_PREFIX}
    # The interpreter the games name, so pdk-run can exec a title itself and
    # /proc/self/exe is the game, not the loader. Dangling until installed.
    install -d ${D}${base_libdir}
    ln -sf ${PDK_PREFIX}/sysroot/lib/ld-linux.so.3 ${D}${base_libdir}/ld-linux.so.3

    install -d ${D}${sysconfdir}/profile.d
    cat > ${D}${sysconfdir}/profile.d/pdk.sh <<EOF
export PATH="\$PATH:${PDK_PREFIX}"
EOF
}

FILES:${PN} = " \
    ${bindir}/pdk-install ${bindir}/pdk-install-ifenabled \
    ${systemd_system_unitdir}/pdk-install.service ${systemd_system_unitdir}/pdk-install.path \
    ${libexecdir}/pdk ${datadir}/pdk ${sysconfdir}/pdk ${sysconfdir}/profile.d/pdk.sh \
    ${PDK_PREFIX} ${base_libdir}/ld-linux.so.3 \
"
CONFFILES:${PN} = "${sysconfdir}/pdk/sources.conf"

# /lib/ld-linux.so.3 points into the armel sysroot; it is not this package's
# own loader and must not be checked as one.
INSANE_SKIP:${PN} += "libdir"

# pdk-tools and pdk-sysroot put the runtime into the image at /opt/pdk; this
# downloads it there instead. One or the other.
RCONFLICTS:${PN} = "pdk-tools pdk-sysroot"

# Machine-specific, not allarch, so that the qemu overrides below match.
PACKAGE_ARCH = "${MACHINE_ARCH}"

# The assembler is stdlib Python: tarfile, lzma, hashlib, json, urllib + ssl.
# luna-send (in luna-service2) asks, and the progress dashboard shows the
# download. PDK titles need PulseAudio's socket.
RDEPENDS:${PN} = " \
    python3-core python3-compression python3-crypt python3-io python3-json python3-netclient \
    luna-service2 org.webosports.app.progress pulseaudio-server \
"
# Where the CPU cannot execute 32-bit ARM itself (or the kernel lacks AArch32
# support), pdk-run runs titles under qemu.
RDEPENDS:${PN}:append:x86-64 = " qemu-user-arm"
RDEPENDS:${PN}:append:x86 = " qemu-user-arm"
RDEPENDS:${PN}:append:aarch64 = " qemu-user-arm"
