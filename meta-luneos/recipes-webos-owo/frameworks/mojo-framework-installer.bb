SUMMARY = "On-device installer for HP Palm's Mojo frameworks"
DESCRIPTION = "Downloads Palm's Mojo 1 and Mojo 2 frameworks, with the LuneOS \
adaptations, when the owner opts in at First Use (the enableLegacyMojo \
preference) and confirms, into /var/lib/mojo-framework, which \
/usr/palm/frameworks/mojo and its siblings point at. LuneOS ships only this \
installer (free software); the frameworks, proprietary to HP, are never in \
the image, the way widevine-installer works for Google's Widevine CDM and \
pdk-installer for the PDK games runtime."
AUTHOR = "Herman van Hazendonk <github.com@herrie.org>"
HOMEPAGE = "https://github.com/webOS-ports/legacy-compat"
SECTION = "webos/frameworks"
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://LICENSE;md5=89aea4e17d99a7cacdbeed46a0096b10"

# herrie/extras-confirm until https://github.com/webOS-ports/legacy-compat/pull/1 is merged
SRC_URI = "git://github.com/webOS-ports/legacy-compat.git;protocol=https;branch=herrie/extras-confirm"
SRCREV = "28984350e9d92cd55e583ab712da78104b456dd0"
PV = "1.0.0+git"
# The Mojo it downloads is set by mojo-framework-srcrev.inc, not by this recipe's own SRCREV, so
# a new Mojo leaves PV as it was: PR goes up with each Mojo pin, or devices never see the change.
PR = "r1"

# The frameworks: an asset of a dated legacy-compat release, a git archive of
# webOS-ports/mojo-framework (see legacy-compat's README), written to
# /etc/mojo-framework/sources.conf. With no URL the installer does nothing.
# The commit, its archive's SHA-256 and size, and the release are in
# mojo-framework-srcrev.inc, shared with mojo-framework.
require recipes-webos-owo/frameworks/mojo-framework-srcrev.inc
MOJO_FRAMEWORK_URL ?= "${LEGACY_COMPAT_RELEASE}/mojo-framework-${@d.getVar('MOJO_FRAMEWORK_SRCREV')[:7]}.tar.xz"

MOJO_DEST = "${localstatedir}/lib/mojo-framework"
# What the tarball holds, each linked from ${webos_frameworksdir}.
MOJO_PARTS = "mojo mojo2 mojocommon mojo.core prototype mojo-core.js"

inherit allarch
inherit webos_filesystem_paths
inherit systemd
# The path unit runs the installer when the opt-in is set; the service also at
# each online boot, which covers an opt-in made offline and image updates that
# pin another tarball.
SYSTEMD_SERVICE:${PN} = "mojo-framework-install.path mojo-framework-install.service"
SYSTEMD_AUTO_ENABLE = "enable"

do_configure[noexec] = "1"
do_compile[noexec] = "1"

do_install() {
    install -d ${D}${bindir} ${D}${libexecdir}/mojo-framework ${D}${systemd_system_unitdir}
    install -m 0755 ${S}/mojo/mojo-framework-install           ${D}${bindir}/
    install -m 0755 ${S}/mojo/mojo-framework-install-ifenabled ${D}${bindir}/
    install -m 0755 ${S}/mojo/legacy-fetch ${D}${libexecdir}/mojo-framework/legacy-fetch
    install -m 0644 ${S}/mojo/mojo-framework-install.service ${D}${systemd_system_unitdir}/
    install -m 0644 ${S}/mojo/mojo-framework-install.path    ${D}${systemd_system_unitdir}/

    install -d ${D}${sysconfdir}/mojo-framework
    cat > ${D}${sysconfdir}/mojo-framework/sources.conf <<EOF
# Written by the mojo-framework-installer recipe; read by ${bindir}/mojo-framework-install.
MOJO_DEST='${MOJO_DEST}'
MOJO_FETCH='${libexecdir}/mojo-framework/legacy-fetch'
MOJO_URL='${MOJO_FRAMEWORK_URL}'
MOJO_SHA256='${MOJO_FRAMEWORK_SHA256}'
MOJO_SIZE='${MOJO_FRAMEWORK_SIZE}'
EOF

    # Descriptor for extras-confirm, the one shared download prompt.
    install -d ${D}${datadir}/proprietary-extras
    mb=$(expr \( ${MOJO_FRAMEWORK_SIZE} + 999999 \) / 1000000)
    cat > ${D}${datadir}/proprietary-extras/mojo.conf <<EOF
TITLE='Classic webOS apps'
ENABLE_PREF='enableLegacyMojo'
CONFIRM_PREF='mojoDownloadConfirmed'
SIZE_MB='$mb'
EOF

    # /usr is read-only on an image with a read-only root: the frameworks are
    # downloaded under /var, and apps find them where webOS kept them. The
    # links dangle until the owner installs. (WebAppMgr follows them: Mojo apps
    # ran this way on the BraX3.)
    install -d ${D}${webos_frameworksdir}
    for p in ${MOJO_PARTS}; do
        ln -sf ${MOJO_DEST}/$p ${D}${webos_frameworksdir}/$p
    done
}

FILES:${PN} = " \
    ${bindir}/mojo-framework-install ${bindir}/mojo-framework-install-ifenabled \
    ${libexecdir}/mojo-framework ${sysconfdir}/mojo-framework \
    ${datadir}/proprietary-extras/mojo.conf \
    ${systemd_system_unitdir}/mojo-framework-install.service \
    ${systemd_system_unitdir}/mojo-framework-install.path \
    ${webos_frameworksdir} \
"
CONFFILES:${PN} = "${sysconfdir}/mojo-framework/sources.conf"

# mojo-framework puts the frameworks into the image at the same paths; this
# downloads them instead. One or the other.
RCONFLICTS:${PN} = "mojo-framework"

# legacy-fetch is stdlib Python: tarfile, lzma, hashlib, json, urllib + ssl.
# luna-send (in luna-service2) asks, and the progress dashboard shows the
# download. Then what mojo-framework itself needs: mojo.core is reached
# through mojoloader, Mojo 2's builtins load underscore and foundations, and
# mojo-compat.js loads WebSQL (openDatabase) from websql-framework.
RDEPENDS:${PN} = " \
    python3-core python3-compression python3-crypt python3-io python3-json python3-netclient \
    luna-service2 org.webosports.app.progress proprietary-extras-confirm \
    mojoloader underscore foundation-frameworks websql-framework \
"
