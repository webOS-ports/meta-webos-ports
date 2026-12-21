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

require pdk-luneos-source.inc
PV = "1.0.0+git"

# Where the two downloads that are not Debian's come from, written to
# /etc/pdk/sources.conf: assets of a dated release of webOS-ports/legacy-compat,
# whose README says how each is built. A tarball cannot carry its own checksum,
# so they are pinned here. Set a URL empty to leave it out: with no shims URL
# the installer does nothing, and with no overlay URL it installs without
# Palm's files (fewer titles run).
LEGACY_COMPAT_RELEASE ?= "https://github.com/webOS-ports/legacy-compat/releases/download/20261203"
#   the shims and pdk-run: pdk-luneos's "make dist" at SRCREV, built at
#   5e31085 (pull request #5), whose tree SRCREV, the merge, has; move SRCREV
#   and this together
PDK_SHIMS_URL ?= "${LEGACY_COMPAT_RELEASE}/pdk-luneos-armel-5e31085.tar.xz"
PDK_SHIMS_SHA256 ?= "863a3d4fb5fb7e4ad7e9a3170b967fe17207d96eecf5b7b7e31ebc4dff97f972"
PDK_SHIMS_SIZE ?= "122676"
#   HP Palm's libraries and fonts: pdk-luneos's tools/mk-palm-overlay
PDK_PALM_OVERLAY_URL ?= "${LEGACY_COMPAT_RELEASE}/palm-overlay-1.tar.xz"
PDK_PALM_OVERLAY_SHA256 ?= "c29a8d66e45182eba92d1fea725cec493a3a57432d316eb61c173357d14ff6cc"
PDK_PALM_OVERLAY_SIZE ?= "24704268"

PDK_PREFIX = "/opt/pdk"

# Palm's fonts that legacy titles open by name in /usr/share/fonts (NFS Hot
# Pursuit wants verdana.ttf, KSMPlayer HeiS_nb.ttf), as on webOS: those of
# palm-overlay-1 the image has no font of its own for. They are linked from
# there into the downloaded sysroot and dangle until the owner installs;
# 90-pdk-palm-fonts.conf keeps them out of fontconfig, so the rest of the
# system's fonts stay as they are.
PDK_PALM_FONTS = " \
    Dotum_nb.ttf HeiS_nb.ttf HeiT_nb.ttf Heisei_Kaku_Gothic_nb.ttf \
    arial.ttf arialbd.ttf arialbi.ttf ariali.ttf \
    cour.ttf courbd.ttf courbi.ttf couri.ttf \
    georgia.ttf georgiab.ttf georgiai.ttf georgiaz.ttf \
    lucon.ttf times.ttf timesbd.ttf timesbi.ttf \
    timesi.ttf verdana.ttf verdanab.ttf verdanabi.ttf \
    verdanai.ttf \
"

PDK_DEST = "${localstatedir}/lib/pdk"

do_configure[noexec] = "1"

# Two helpers are native code; the rest of this recipe is scripts.
# pdk-hybridd runs hybrid web apps' PDK plugins for their pages (see
# docs/hybrid.md). pdk-hwgl makes a title's GL on the device's GPU when it
# runs with PDK_HWGL=1 (see docs/hwgl.md); the armel download has the title's
# side. It needs libEGL and the GLES libraries loaded at start, as libhybris
# cannot be dlopen'ed, but takes every symbol with dlsym: so, as pdk-luneos's
# Makefile does, it links against empty libraries of those names.
HWGL_STANDINS = "libEGL.so.1 libGLESv1_CM.so.1 libGLESv2.so.2"
# For the shlib dependencies of pdk-hwgl's NEEDED entries; nothing is
# compiled against them.
DEPENDS = "virtual/egl virtual/libgles1 virtual/libgles2"

do_compile() {
    mkdir -p ${B}/out ${B}/hwgl-stubs
    ${CC} ${CFLAGS} ${LDFLAGS} -o ${B}/out/pdk-hybridd ${S}/src/hybridd.c ${S}/src/hybrid_wire.c

    stubs=
    for l in ${HWGL_STANDINS}; do
        ${CC} -shared -nostdlib -Wl,-soname,$l -o ${B}/hwgl-stubs/$l ${S}/src/hwgl/standin.c
        stubs="$stubs ${B}/hwgl-stubs/$l"
    done
    ${CC} ${CFLAGS} -I${S}/src/hwgl -I${S}/src/hwgl/gen -I${S}/src/hwgl/include ${LDFLAGS} \
        -o ${B}/out/pdk-hwgl ${S}/src/hwgl/host.c ${S}/src/hwgl/gen/hwgl_gen_host.c -ldl \
        -Wl,--no-as-needed $stubs -Wl,--as-needed
}

inherit systemd webos_filesystem_paths
# The path unit runs the installer when the opt-in is set; the service also at
# each online boot, which covers an opt-in made offline and image updates that
# pin other files.
SYSTEMD_SERVICE:${PN} = "pdk-install.path pdk-install.service pdk-hybridd.socket"
SYSTEMD_AUTO_ENABLE = "enable"

do_install() {
    install -d ${D}${bindir}
    install -m 0755 ${S}/tools/installer/pdk-install           ${D}${bindir}/pdk-install
    install -m 0755 ${S}/tools/installer/pdk-install-ifenabled ${D}${bindir}/pdk-install-ifenabled
    install -d ${D}${systemd_system_unitdir}
    install -m 0644 ${S}/tools/installer/pdk-install.service ${D}${systemd_system_unitdir}/
    install -m 0644 ${S}/tools/installer/pdk-install.path    ${D}${systemd_system_unitdir}/

    # Hybrid apps: the daemon, socket-activated, and the page's side, which
    # mojo-compat.js and enyo.js load from here. Until the runtime is
    # installed there is no pdk-run, and a plugin's start fails in the page.
    install -d ${D}${sbindir}
    install -m 0755 ${B}/out/pdk-hybridd ${D}${sbindir}/pdk-hybridd
    install -m 0644 ${S}/tools/systemd/pdk-hybridd.socket  ${D}${systemd_system_unitdir}/
    install -m 0644 ${S}/tools/systemd/pdk-hybridd.service ${D}${systemd_system_unitdir}/
    install -d ${D}${webos_frameworksdir}/pdkhybrid
    install -m 0644 ${S}/web/hybrid.js ${D}${webos_frameworksdir}/pdkhybrid/hybrid.js

    install -d ${D}${libexecdir}/pdk ${D}${datadir}/pdk
    install -m 0755 ${S}/tools/pdk-sysroot-assemble ${D}${libexecdir}/pdk/pdk-sysroot-assemble
    # Outside /opt/pdk, which each install replaces; the shims' pdk-run looks
    # here (pdk-luneos "pdk-run: find pdk-hwgl where an image installs it").
    install -m 0755 ${B}/out/pdk-hwgl ${D}${libexecdir}/pdk/pdk-hwgl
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

    # Descriptor for extras-confirm, the one shared download prompt. No size:
    # what the PDK runtime pulls in depends on the image's pinned files.
    install -d ${D}${datadir}/proprietary-extras
    cat > ${D}${datadir}/proprietary-extras/pdk.conf <<EOF
TITLE='Legacy webOS games'
ENABLE_PREF='enableLegacyPdk'
CONFIRM_PREF='pdkDownloadConfirmed'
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

    install -d ${D}${datadir}/fonts ${D}${sysconfdir}/fonts/conf.d
    conf=${D}${sysconfdir}/fonts/conf.d/90-pdk-palm-fonts.conf
    printf '%s\n' '<?xml version="1.0"?>' \
        '<!DOCTYPE fontconfig SYSTEM "urn:fontconfig:fonts.dtd">' \
        "<!-- Written by the pdk-installer recipe. Palm's fonts are linked into" \
        '     ${datadir}/fonts for the PDK titles that open them there by name;' \
        '     keep them out of everything else. -->' \
        '<fontconfig>' '  <selectfont>' '    <rejectfont>' > $conf
    for f in ${PDK_PALM_FONTS}; do
        ln -sf ${PDK_PREFIX}/sysroot/usr/share/fonts/$f ${D}${datadir}/fonts/$f
        printf '      <glob>%s</glob>\n' "${datadir}/fonts/$f" >> $conf
    done
    printf '%s\n' '    </rejectfont>' '  </selectfont>' '</fontconfig>' >> $conf

    install -d ${D}${sysconfdir}/profile.d
    cat > ${D}${sysconfdir}/profile.d/pdk.sh <<EOF
export PATH="\$PATH:${PDK_PREFIX}"
EOF
}

FILES:${PN} = " \
    ${bindir}/pdk-install ${bindir}/pdk-install-ifenabled \
    ${systemd_system_unitdir}/pdk-install.service ${systemd_system_unitdir}/pdk-install.path \
    ${sbindir}/pdk-hybridd ${webos_frameworksdir}/pdkhybrid \
    ${systemd_system_unitdir}/pdk-hybridd.socket ${systemd_system_unitdir}/pdk-hybridd.service \
    ${libexecdir}/pdk ${datadir}/pdk ${datadir}/proprietary-extras/pdk.conf \
    ${sysconfdir}/pdk ${sysconfdir}/profile.d/pdk.sh \
    ${PDK_PREFIX} ${base_libdir}/ld-linux.so.3 \
    ${sysconfdir}/fonts/conf.d/90-pdk-palm-fonts.conf \
    ${@' '.join('${datadir}/fonts/' + f for f in d.getVar('PDK_PALM_FONTS').split())} \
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
    luna-service2 org.webosports.app.progress pulseaudio-server proprietary-extras-confirm \
"
# Where the CPU cannot execute 32-bit ARM itself (or the kernel lacks AArch32
# support), pdk-run runs titles under qemu.
RDEPENDS:${PN}:append:x86-64 = " qemu-user-arm"
RDEPENDS:${PN}:append:x86 = " qemu-user-arm"
RDEPENDS:${PN}:append:aarch64 = " qemu-user-arm"
