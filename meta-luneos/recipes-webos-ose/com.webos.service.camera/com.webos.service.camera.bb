# Copyright (c) 2019-2025 LG Electronics, Inc.

SUMMARY = "Camera service framework to control camera devices"
AUTHOR = "Sungho Lee <shl.lee@lge.com>"
SECTION = "webos/services"

require com.webos.service.camera.inc

RRECOMMENDS:${PN}:append:halium = " gst-droid"
PR = "${INC_PR}.0"

DEPENDS = "glib-2.0 luna-service2 json-c alsa-lib pmloglib udev nlohmann-json camera-utils gstreamer1.0"

# depends on edgeai-vision
PACKAGECONFIG ??= " \
    ${@bb.utils.filter('DISTRO_FEATURES', 'webos-aiframework', d)}\
"

PACKAGECONFIG[webos-aiframework] = "-DWITH_AIFRAMEWORK=ON,-DWITH_AIFRAMEWORK=OFF,edgeai-vision"
# Where camera-registry.sh writes the plugin registry and where the camera
# service, its .hal and .solution processes and camera-plugin-inspect read it.
# Upstream's default is webOS TV's /mnt/lg/cmn_data/camera, which on LuneOS is
# on the rootfs: read-only on the mainline machines and the emulator, so no
# registry was written and the service loaded no camera plugins ("registry
# parsing error"). On Halium /mnt is a tmpfs, so it worked there by chance and
# was rebuilt at every boot. CAMERA_REGISTRY_PATH in the environment still
# overrides it.
CAMERA_REGISTRY_PATH = "${localstatedir}/lib/camera/camera_plugin_registry.json"

do_configure:prepend() {
    sed -i -e 's|"/mnt/lg/cmn_data/camera/camera_plugin_registry.json"|"${CAMERA_REGISTRY_PATH}"|' \
        ${S}/include/public/camera/plugin/plugin_factory.hpp.in
    grep -qF '"${CAMERA_REGISTRY_PATH}"' ${S}/include/public/camera/plugin/plugin_factory.hpp.in || \
        bbfatal "plugin_factory.hpp.in: the registry path default was not found to replace"
}

inherit webos_systemd
WEBOS_SYSTEMD_SERVICE = "com.webos.service.camera.service camera-registry.service"
WEBOS_SYSTEMD_SCRIPT = "camera-registry.sh"

# To scan the plugins used by the camera service in /usr/lib/camera.
FILES:${PN}-dev += "${libdir}/camera/lib*${SOLIBSDEV}"
FILES:${PN} += "${libdir}/camera/lib*${SOLIBS}"

inherit useradd
USERADD_PACKAGES = "${PN}"

USERADD_PARAM:${PN} = " \
    -u 1006 -d /var -s /usr/sbin/nologin -G video -U camera; \
"

GROUPMEMS_PARAM:${PN} = " \
    -a camera -g video; \
"
