SUMMARY = "On-device installer for Classic, which runs Palm OS applications"
DESCRIPTION = "Downloads and installs Classic when the owner opts in at First \
Use (the enableLegacyClassic preference) and confirms: one app package, the \
card of pdk-luneos's src/classic with MotionApps' Classic engine and Palm OS's \
ROM, installed through appinstalld. LuneOS ships only this installer (free \
software); the engine and the ROM, proprietary to MotionApps and Palm, are \
never in the image, the way pdk-installer works for the PDK games runtime, \
which Classic needs. See docs/classic.md in pdk-luneos."
AUTHOR = "Herman van Hazendonk <github.com@herrie.org>"
HOMEPAGE = "https://github.com/webOS-ports/pdk-luneos"
SECTION = "webos/base"
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://LICENSE;md5=89aea4e17d99a7cacdbeed46a0096b10"

# herrie/classic until pdk-luneos's pull request 6 is merged; main after that.
PDK_GIT_REPO ?= "git://github.com/webOS-ports/pdk-luneos.git"
SRC_URI = "${PDK_GIT_REPO};protocol=https;branch=herrie/classic"
SRCREV = "c970e335a060bcabd5b499f8b963d967e7f3a3cf"
# A plain version, raised by PR with each SRCREV move: with "+git" the hash
# is in the version and a new one can sort below the old (a rebase did).
# 1.0.1 sorts above the 1.0.0+git... packages already built.
PV = "1.0.1"
PR = "r0"

# The package: an asset of a dated release of webOS-ports/classic-engine,
# "make classic-ipk" of pdk-luneos with that repository's files. A package
# cannot carry its own checksum, so it is pinned here, and written to
# /etc/classic/sources.conf. With no URL the installer does nothing.
CLASSIC_RELEASE ?= "https://github.com/webOS-ports/classic-engine/releases/download/20261218.1"
CLASSIC_URL ?= "${CLASSIC_RELEASE}/org.webosports.app.classic_1.0.0_all.ipk"
CLASSIC_SHA256 ?= "4c0a467aefd2c1407e9b9f93b57e575bab73c118a5233f9d4d5004839572f774"
CLASSIC_SIZE ?= "4794838"

inherit allarch
inherit systemd
# The path unit runs the installer when the opt-in is set; the service also
# after each run of pdk-install.service and at each online boot, which
# covers an opt-in made offline and image updates that pin another package.
SYSTEMD_SERVICE:${PN} = "classic-install.path classic-install.service"
SYSTEMD_AUTO_ENABLE = "enable"

do_configure[noexec] = "1"
do_compile[noexec] = "1"

do_install() {
    install -d ${D}${bindir} ${D}${libexecdir}/classic ${D}${systemd_system_unitdir}
    install -m 0755 ${S}/tools/installer/classic-install           ${D}${bindir}/classic-install
    install -m 0755 ${S}/tools/installer/classic-install-ifenabled ${D}${bindir}/classic-install-ifenabled
    install -m 0755 ${S}/tools/installer/classic-setup ${D}${libexecdir}/classic/classic-setup
    install -m 0644 ${S}/tools/installer/classic-install.service ${D}${systemd_system_unitdir}/
    install -m 0644 ${S}/tools/installer/classic-install.path    ${D}${systemd_system_unitdir}/

    install -d ${D}${sysconfdir}/classic
    cat > ${D}${sysconfdir}/classic/sources.conf <<EOF
# Written by the classic-installer recipe; read by ${bindir}/classic-install.
CLASSIC_DIR='${localstatedir}/lib/classic'
CLASSIC_SETUP='${libexecdir}/classic/classic-setup'
CLASSIC_ID='org.webosports.app.classic'
CLASSIC_URL='${CLASSIC_URL}'
CLASSIC_SHA256='${CLASSIC_SHA256}'
CLASSIC_SIZE='${CLASSIC_SIZE}'
CLASSIC_PDK_RUN='/opt/pdk/pdk-run'
EOF
}

FILES:${PN} = " \
    ${bindir}/classic-install ${bindir}/classic-install-ifenabled \
    ${libexecdir}/classic ${sysconfdir}/classic \
    ${systemd_system_unitdir}/classic-install.service ${systemd_system_unitdir}/classic-install.path \
"
CONFFILES:${PN} = "${sysconfdir}/classic/sources.conf"

# classic-setup is stdlib Python: hashlib, json, subprocess, urllib + ssl.
# luna-send (in luna-service2) asks and installs, and the progress dashboard
# shows the download. Classic itself is started by pdk-run, which
# pdk-installer's download brings.
RDEPENDS:${PN} = " \
    python3-core python3-crypt python3-io python3-json python3-netclient python3-threading \
    luna-service2 org.webosports.app.progress pdk-installer \
"
