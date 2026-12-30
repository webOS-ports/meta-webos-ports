DESCRIPTION = "This QPA plugin allows rendering on top of libhybris-based hwcomposer EGL \
platforms. The hwcomposer API is specific to a given Droid release, and \
sometimes also SoC type (generic, qcom, exynos4, ...)."
LICENSE = "LGPL-2.1-only"
LIC_FILES_CHKSUM = "file://hwcomposer_backend.cpp;beginline=1;endline=40;md5=09c08382077db2dbc01b1b5536ec6665"

PV = "6.3.0+git"
PR = "r1"
SRCREV = "41e7bda3bc7a87a1cffd45d44bf6abef90460b38"

DEPENDS = "qtbase libhybris qtwayland virtual/android-headers"

# We need to be ${MACHINE_ARCH} as we need to compile the source against a specific
# Android version we select per machine
PACKAGE_ARCH = "${MACHINE_ARCH}"

# Depends on libhybris which has this restriction
COMPATIBLE_MACHINE = "^halium$"

SRC_URI = " \
    git://github.com/mer-hybris/qt5-qpa-hwcomposer-plugin.git;branch=master;protocol=https \
    file://0001-Follow-Qt-s-qgenericunixtheme_p.h-rename.patch \
    file://0002-hwcomposer-always-pass-the-buffer-to-set_client_targe.patch \
    file://0003-hwcomposer-do-not-render-while-the-display-is-off.patch \
    file://0004-hwcomposer-v11-log-a-prepare-or-set-failure-once.patch \
    file://0005-hwcomposer-v20-a-protected-video-plane-under-the-UI.patch \
    file://0006-hwcomposer-the-doze-power-modes-for-a-low-power-disp.patch \
    file://0007-hwcomposer-v20-draw-a-frame-when-the-composer-asks-f.patch \
    file://0008-hwcomposer-v20-change-the-power-mode-between-frames.patch \
    file://0009-hwcomposer-v20-see-a-validated-frame-through-to-prese.patch \
"
S = "${UNPACKDIR}/${BB_GIT_DEFAULT_DESTSUFFIX}/hwcomposer"

inherit webos_ports_fork_repo
inherit qt6-qmake pkgconfig

# WARNING: The recipe qt5-qpa-hwcomposer-plugin is trying to install files into a shared area when those files already exist. Those files and their manifest location are:
#   /OE/build/owpb/webos-ports/tmp-eglibc/sysroots/tenderloin/usr/lib/cmake/Qt5Gui/Qt5Gui_QEglFSIntegrationPlugin.cmake
#   Matched in manifest-tenderloin-qtbase.populate_sysroot
#   Please verify which package should provide the above files.
do_install:append() {
    rm -vf ${D}${libdir}/cmake/Qt5Gui/Qt5Gui_QEglFSIntegrationPlugin.cmake
}

FILES:${PN} += "${OE_QMAKE_PATH_PLUGINS}/platforms/libhwcomposer.so"
FILES:${PN}-dev += "${libdir}/cmake"
