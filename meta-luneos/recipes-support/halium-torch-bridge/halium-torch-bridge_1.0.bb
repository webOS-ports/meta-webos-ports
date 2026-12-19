SUMMARY = "Torch bridge: the flash LED through the Android camera HAL"
DESCRIPTION = "Turns writes to /run/torch-bridge/switch into ICameraDevice.setTorchMode() on the Android camera \
provider, over gbinder, for AIDL (/dev/binder) and HIDL (/dev/hwbinder) providers. For devices whose flash LED can \
only be reached through the camera HAL (Pixel 6a and 7: an LM3644 behind Google's LWIS framework, no \
/sys/class/leds node). nyx's torch module drives a torch_path that names a plain file as an on/off switch, so \
torchd and the Torch app need no change: the device's adaptation names the file with deviceinfo_torch_sysfs_path, \
and the service starts only when luneos-device-config has put it in /etc/nyx.conf. First written by the bluejay \
port (achunt2143) for the AIDL provider."
SECTION = "webos/support"
LICENSE = "GPL-3.0-or-later"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/GPL-3.0-or-later;md5=1c76c4cc354acaac30ed4d5eefea7245"

DEPENDS = "libgbinder libglibutil glib-2.0"

# The camera provider lives in the Android container.
COMPATIBLE_MACHINE = "^halium$"

inherit pkgconfig systemd

SRC_URI = " \
    file://halium-torch-bridge.c \
    file://halium-torch-bridge.service \
    file://halium-torch-bridge.tmpfiles \
"

# Everything in SRC_URI is a local file.
S = "${UNPACKDIR}"

do_compile() {
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra \
        ${UNPACKDIR}/halium-torch-bridge.c \
        $(pkg-config --cflags --libs libgbinder glib-2.0 libglibutil) \
        -o ${B}/halium-torch-bridge
}

do_install() {
    install -d ${D}${sbindir}
    install -m 0755 ${B}/halium-torch-bridge ${D}${sbindir}/halium-torch-bridge

    install -d ${D}${systemd_system_unitdir}
    install -m 0644 ${UNPACKDIR}/halium-torch-bridge.service ${D}${systemd_system_unitdir}/

    # The switch file has to exist before torchd opens nyx, which is before this service runs.
    install -d ${D}${nonarch_libdir}/tmpfiles.d
    install -m 0644 ${UNPACKDIR}/halium-torch-bridge.tmpfiles ${D}${nonarch_libdir}/tmpfiles.d/halium-torch-bridge.conf
}

SYSTEMD_SERVICE:${PN} = "halium-torch-bridge.service"
SYSTEMD_AUTO_ENABLE = "enable"

FILES:${PN} += "${nonarch_libdir}/tmpfiles.d"
