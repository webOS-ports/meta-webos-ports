SUMMARY = "Launcher and install tooling for legacy webOS PDK applications"
DESCRIPTION = "pdk-run, which executes a PDK application against the soft-float \
sysroot with the Wayland, audio and GL environment it expects."
HOMEPAGE = "https://github.com/webOS-ports/pdk-luneos"

LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://LICENSE;md5=89aea4e17d99a7cacdbeed46a0096b10"

# Plain git fetch rather than meta-luneos's webos_ports_repo class, so this layer
# parses standalone without meta-webos-ports present.
PDK_GIT_REPO ?= "git://github.com/webOS-ports/pdk-luneos.git"
# herrie/classic (pull request 6) until it is merged, as classic-installer is;
# main after that.
SRC_URI = "${PDK_GIT_REPO};protocol=https;branch=herrie/classic"
SRCREV = "c970e335a060bcabd5b499f8b963d967e7f3a3cf"
PV = "1.0.0+git"

# Shell scripts only. Without these, the default tasks run against the repository
# root - which has a Makefile, so base do_compile calls oe_runmake and tries to
# cross-build the ARM shims with a clang invocation meant for a standalone
# checkout:  make: clang: No such file or directory
inherit allarch

do_configure[noexec] = "1"
do_compile[noexec] = "1"

PDK_PREFIX = "/opt/pdk"

do_install() {
    install -d ${D}${PDK_PREFIX}
    install -m 0755 ${S}/tools/pdk-run ${D}${PDK_PREFIX}/pdk-run

    # install-games.sh is not shipped. It runs on a development host, unpacks
    # IPKs and pushes them to a target over ssh - it is not a device-side tool,
    # and being bash (it uses mapfile) it would drag bash into the image for
    # nothing:
    #   QA Issue: /opt/pdk/install-games.sh ... requires /bin/bash, but no
    #             providers found in RDEPENDS:pdk-tools

    # On ARMv7 targets the emulator is unnecessary - a hard-float CPU executes
    # soft-float code natively; only the calling convention differs, not the
    # instruction set. pdk-run notices the absence of /opt/pdk/qemu-arm and execs
    # the binary directly.
    # The interpreter the games name, /lib/ld-linux.so.3, so pdk-run can exec a
    # title itself and /proc/self/exe is the game, not the loader (engines find
    # their data from it). A hard-float or 64-bit LuneOS has nothing at this
    # soft-float path. nonarch_base_libdir, as /lib may be a link to /usr/lib.
    install -d ${D}${nonarch_base_libdir}
    ln -sf ${PDK_PREFIX}/sysroot/lib/ld-linux.so.3 ${D}${nonarch_base_libdir}/ld-linux.so.3

    install -d ${D}${sysconfdir}/profile.d
    cat > ${D}${sysconfdir}/profile.d/pdk.sh <<EOF
export PATH="\$PATH:${PDK_PREFIX}"
EOF
}

FILES:${PN} = "${PDK_PREFIX} ${sysconfdir}/profile.d/pdk.sh ${nonarch_base_libdir}/ld-linux.so.3"

# ld-linux.so.3 points into the armel sysroot; it is not this package's own
# loader and must not be checked as one.
INSANE_SKIP:${PN} += "libdir"

RDEPENDS:${PN} = "pdk-sysroot"

# pdk-sysroot skips itself when there is no PDK userland to install, so this
# has to as well, or it RDEPENDS on a recipe that does not exist.
python () {
    if not d.getVar('PDK_SYSROOT_TARBALL') and \
            'pdk-armel' not in (d.getVar('BBMULTICONFIG') or '').split():
        raise bb.parse.SkipRecipe('needs BBMULTICONFIG = "pdk-armel" or PDK_SYSROOT_TARBALL')
}

# The qemu-user-arm dependency lives in packagegroup-luneos-pdk, not here.
# allarch.bbclass sets TARGET_ARCH = "allarch", so TRANSLATED_TARGET_ARCH is
# "allarch" too and architecture overrides (:x86-64, :aarch64) silently never
# match in this recipe - the dependency would be dropped on every machine.

# luna-send ships inside luna-service2; there is no luna-send package.
RDEPENDS:${PN} += "luna-service2"
