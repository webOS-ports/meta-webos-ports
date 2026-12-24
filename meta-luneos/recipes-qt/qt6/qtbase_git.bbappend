# Copyright (c) 2013-2024 LG Electronics, Inc.

inherit webos_qt_global

EXTENDPRAUTO:append = "webos121"

python do_patch:append() {
    import glob
    import os

    pattern = os.path.join(d.getVar("S"), "src/plugins/platforms/andr*oid/extract.cpp")
    for path in glob.glob(pattern):
        os.remove(path)
        bb.note("removed LGPL3-only file %s" % path)
}

# Disable features we don't use in all webOS products
# Needed in LuneOS
#PACKAGECONFIG_DEFAULT:remove = "dbus"

# Enable accessibility for qtquickcontrols
PACKAGECONFIG:append = " accessibility"

# Disable widget features
# Needed in LuneOS
#PACKAGECONFIG:remove = "widgets"

# Configure to use platform harfbuzz
PACKAGECONFIG:append = " harfbuzz"

# Configure to compile with GL ES2 instead of default desktop GL
PACKAGECONFIG_GRAPHICS = "gles2 eglfs \
    ${@bb.utils.filter('DISTRO_FEATURES', 'vulkan', d)} \
    ${@bb.utils.filter('DISTRO_FEATURES', 'wayland', d)} \
"
# KMS and GBM on every machine that drives its display through DRM, which is
# every machine but the Halium ones (hwcomposer through libhybris). This used to
# be a list of machines, and the ones left off it (mido, comet-imx8mp) got a Qt
# without KMS/GBM - and, as a second mesa would, a Qt and everything built on it
# of their own instead of the one their tune shares.
LUNEOS_QT_KMS_GBM = " kms gbm"
LUNEOS_QT_KMS_GBM:halium = ""
PACKAGECONFIG_GRAPHICS:append = "${LUNEOS_QT_KMS_GBM}"
# "examples" dropped: meta-qt6 6.12 has no PACKAGECONFIG[examples] any more -
# examples moved out to qt6-examples.inc - and an unknown entry is fatal:
#   ERROR: QA Issue: qtbase: invalid PACKAGECONFIG(s): examples
# LuneOS does not ship the Qt examples, so there is nothing to carry over.
PACKAGECONFIG_DISTRO += "sql-sqlite icu glib accessibility mtdev fontconfig xkbcommon"

# We had this enabled in our old gpro/meta-qt5 recipe
PACKAGECONFIG:append = " icu"
# We had this enabled in our old gpro/meta-qt5 recipe
PACKAGECONFIG:append = " glib"
# We had this enabled in our old gpro/meta-qt5 recipe
PACKAGECONFIG:append = " fontconfig"
# We had this enabled in our old gpro/meta-qt5 recipe
PACKAGECONFIG:append = " sql-sqlite"
# No longer added automatically
PACKAGECONFIG[gif] = "-DFEATURE_gif=ON,-DFEATURE_gif=OFF"
PACKAGECONFIG:append = " gif"
# Needed since qtwayland 5.12
PACKAGECONFIG:append:class-target = " xkbcommon"
# Disable loading text in image metadata
PACKAGECONFIG[no-imageio-text-loading] = "-DFEATURE_imageio_text_loading=OFF,-DFEATURE_imageio_text_loading=ON"
PACKAGECONFIG:append = " no-imageio-text-loading"

PACKAGECONFIG[linuxfb] = "-DFEATURE_linuxfb=ON,-DFEATURE_linuxfb=OFF"
PACKAGECONFIG:remove = "linuxfb"

PACKAGECONFIG[ico] = "-DFEATURE_ico=ON,-DFEATURE_ico=OFF"
PACKAGECONFIG:remove = "ico"

PACKAGECONFIG[sessionmanager] = "-DFEATURE_sessionmanager=ON,-DFEATURE_sessionmanager=OFF"
PACKAGECONFIG:remove = "sessionmanager"

PACKAGECONFIG[xlib] = "-DFEATURE_xlib=ON,-DFEATURE_xlib=OFF"
PACKAGECONFIG:remove = "xlib"

PACKAGECONFIG[eglfs-egldevice] = "-DFEATURE_eglfs_egldevice=ON,-DFEATURE_eglfs_egldevice=OFF"
PACKAGECONFIG:remove = "eglfs-egldevice"

PACKAGECONFIG[egl_x11] = "-DFEATURE_egl_x11=ON,-DFEATURE_egl_x11=OFF"
PACKAGECONFIG:remove = "egl_x11"

PACKAGECONFIG[system-sqlite] = "-DFEATURE_system_sqlite=ON,-DFEATURE_system_sqlite=OFF"
PACKAGECONFIG:append = " system-sqlite"

PACKAGECONFIG[system-pcre2] = "-DFEATURE_system_pcre2=ON,-DFEATURE_system_pcre2=OFF"
PACKAGECONFIG:remove = "system-pcre2"

PACKAGECONFIG:remove = "libinput"

# Depending on whether LTTNG support is enabled or not for the build we need to
# depend on the LTTNG providers to not let the build fail
inherit webos_lttng
# Disable lttng until wam eliminates dependency to qtbase (See PLAT-139794 for details)
#PACKAGECONFIG:append = "${@ ' lttng' if '${WEBOS_LTTNG_ENABLED}' == '1' else '' }"

# Do not build tests/ in webos
PACKAGECONFIG:remove = "tests"

# Need this flag as we don't build qtxxx-tools packages usually.
# See https://codereview.qt-project.org/c/qt/qtbase/+/452475.
EXTRA_OECMAKE:append = " -DQT_ALLOW_MISSING_TOOLS_PACKAGES=ON"

FILESEXTRAPATHS:prepend := "${THISDIR}/${BPN}:"

PATCHTOOL = "git"

# Upstream-Status: Inappropriate
SRC_URI:append = " \
    file://9901-Disable-Faux-bolding-in-Qts-FreeType-FontEngine.patch \
"

# Qt 6.10 moved the QtWayland client from qtwayland into qtbase; this is the
# qtwayland 0004 patch retargeted at the new path.
SRC_URI:append = " file://9906-QWaylandDisplay-don-t-ignore-wayland-QT_IM_MODULE.patch;minver=6.10.0"

# Same move: the libhybris server-buffer plugin came into qtbase with the
# QtWayland client and still expects QOpenGLTexture in QtGui, where it has not
# lived since Qt 6.0. Only halium machines build it, so upstream never sees it.
SRC_URI:append = " file://9907-libhybris-egl-server-take-QOpenGLTexture-from-QtOpenG.patch;minver=6.10.0"

SRC_URI:append = " file://9908-wayland-egl-install-the-client-integration-private-headers.patch;minver=6.10.0"

# QFile::rename() and QDir::rename() fail outright on the 3.4 Halium kernels:
# Qt only falls back from renameat2() on EINVAL, and a kernel without the
# syscall (renameat2 is 3.15) returns ENOSYS.
SRC_URI:append = " file://9909-QFileSystemEngine-fall-back-when-renameat2-is-ENOSYS.patch;minver=6.12.0"

# A QML window is still 0x0 at its first render, wl_egl_window_create() returns
# NULL for a zero dimension, and the app dies with "Failed to create RHI". That
# is what kept the Settings pages from launching on Halium.
SRC_URI:append = " file://9910-wayland-egl-create-the-wl_egl_window-at-least-1x1.patch;minver=6.12.0"

# udev announces "add" again for devices already there when something
# re-triggers them (Waydroid's ueventd coldboot, after the compositor has
# started), and the evdev managers opened a second handler each time: every key
# of the Q25's keyboard was typed twice.
SRC_URI:append = " file://9911-evdev-input-do-not-open-a-device-node-twice.patch;minver=6.12.0"

# FIXME: Patches below can be dropped once all qmake-dependent components are switched to cmake.
# https://bugreports.qt.io/browse/WEBOSCI-66
# https://bugreports.qt.io/browse/WEBOSCI-81
# https://bugreports.qt.io/browse/WEBOSCI-86
SRC_URI:append:class-native = " file://9902-Revert-Remove-perl-related-functionality-from-CMake-_6.6.2-x.patch;minver=6.6.2;maxver=6.6.*"
SRC_URI:append:class-native = " file://9902-Revert-Remove-perl-related-functionality-from-CMake-_6.7.0-x.patch;minver=6.7.0;maxver=6.7.*"
SRC_URI:append:class-native = " file://9902-Revert-Remove-perl-related-functionality-from-CMake-.patch;minver=6.8.0"
# https://bugreports.qt.io/browse/WEBOSCI-73
SRC_URI:append = " file://9903-Revert-Remove-qmake-files-that-provide-support-for-b_6.5.1-6.7.x.patch;minver=6.5.1;maxver=6.7.*"
SRC_URI:append = " file://9903-Revert-Remove-qmake-files-that-provide-support-for-b.patch;minver=6.8.0"
# https://bugreports.qt.io/browse/WEBOSCI-76
SRC_URI:append = " file://9904-Revert-CMake-remove-tests-for-C-17-and-C11-and-earli_6.6.0-2.patch;minver=6.6.0;maxver=6.6.2"
SRC_URI:append = " file://9904-Revert-CMake-remove-tests-for-C-17-and-C11-and-earli_6.6.3-6.7.2.patch;minver=6.6.3;maxver=6.7.2"
SRC_URI:append = " file://9904-Revert-CMake-remove-tests-for-C-17-and-C11-and-earli.patch;minver=6.7.3"
# https://bugreports.qt.io/browse/WEBOSCI-64
SRC_URI:append:class-native = " file://9905-Revert-Remove-syncqt.pl.patch;minver=6.7.0"

# Flags needed for webOS
TARGET_CXXFLAGS:append = " \
    -DQFONTCACHE_MIN_COST=512 \
"

VIRTUAL-RUNTIME_gpu-libs ?= ""
RDEPENDS:${PN} += "${VIRTUAL-RUNTIME_gpu-libs}"

# FIXME: Since there is no libgles3-mesa package that would pull in the headers,
# webos-qt-sdk should have runtime dependency on libgles3-mesa-dev because
# /usr/include/QtGui/qtgui-config.h will either use gl3.h or gl2.h based
# on QT_FEATURE_opengles3.
# https://bugreports.qt.io/browse/WEBOSCI-82
# class-target only: on native this becomes libgles3-mesa-dev-native, which
# mesa-native does not produce, and that makes qtbase-native unbuildable.
RRECOMMENDS:${PN}-dev:append:class-target = " libgles3-mesa-dev"

# work around for issues described in:
# https://codereview.qt-project.org/c/yocto/meta-qt6/+/483660
PACKAGECONFIG[use-lld-linker] = ""
