# Copyright (c) 2019 Christophe Chapuis <chris.chapuis@gmail.com>

DESCRIPTION = "Library used to interact with Android's binder module."
LICENSE = "BSD-3-Clause"
SECTION = "webos/support"
LIC_FILES_CHKSUM = "file://LICENSE;md5=6b4103b77e6fa766a75a1c2c3ba715c8"

DEPENDS = "glib-2.0 libglibutil"

inherit pkgconfig

# 0002-0003: reading FMQ descriptors from a reply (mer-hybris/libgbinder#173,
# NotKit), which the AIDL audio backend in pulseaudio-modules-droid needs to
# stream to an AIDL-only audio HAL (Pixel 9a, tegu). 0004-0005: fixes found
# auditing it (posted on that PR): an FMQ copy that a peer could push past
# the ring, and a HIDL fd array not checked against its native handle.
# 0006: an FMQ read the writer lapped returns no torn data, and the
# counter difference is not truncated on 32-bit (audit minor items).
# 0007: gbinder_servicemanager_get_service_sync() leaked an idle source for
# each batch of lookups (mer-hybris/libgbinder#181); about 1 kB a lookup in a
# daemon that keeps its service manager, measured on the Pixel 9a.
#
# Unit tests: with 0001, /local_reply/hidl_string, /local_request/hidl_string,
# /writer/struct and /writer/hidl_vec/*/null fail on their offset counts -
# 0001 leaves NULL buffers out of the offsets and the tests still count them.
# Everything else passes, including the FMQ tests and 0005's new one.
SRC_URI = "git://github.com/mer-hybris/libgbinder.git;branch=master;protocol=https \
    file://0001-gbinder-Don-t-record-offsets-of-NULL-buffer-objects.patch \
    file://0002-gbinder-Fix-FMQ-size-checks-and-wakeups.patch \
    file://0003-gbinder-Read-FMQ-descriptors.patch \
    file://0004-gbinder-Split-FMQ-copies-at-the-end-of-the-ring-from-the-slot.patch \
    file://0005-gbinder-Check-a-HIDL-fd-array-object-against-its-native-handle.patch \
    file://0006-gbinder-Do-not-return-FMQ-data-that-the-writer-lappe.patch \
    file://0007-gbinder-Release-the-autorelease-callbacks-once-they-.patch \
"

PV = "1.1.57+git"
# The pin moved to 2a1a957, which sorts below the previous 6faaa1c in git0+<hash>
# (version-going-backwards); the epoch keeps package feeds moving forward.
PE = "1"
PR = "r1"
SRCREV = "2e7b22216ee1004f00421ea33c16dc63218f32e3"

EXTRA_OEMAKE = "KEEP_SYMBOLS=1"
PARALLEL_MAKE = ""

do_compile:append() {
    # binder-ping and binder-list from tools/, packaged as libgbinder-tools.
    # ping tests one name, list enumerates a node; both replace lshal, which
    # SIGSEGVs before the container is up and returns nothing on some devices.
    # 40-ofono-binder uses list to find the modem's IRadio/slotN topology.
    for t in binder-ping binder-list; do
        ${CC} ${CFLAGS} ${LDFLAGS} \
            ${S}/tools/$t/$t.c \
            -o ${B}/$t \
            -I${S}/include \
            `pkg-config --cflags glib-2.0 gio-2.0 gio-unix-2.0 libglibutil` \
            -L${B}/build/release -lgbinder \
            `pkg-config --libs glib-2.0 gio-2.0 gio-unix-2.0 libglibutil`
    done
}

do_install() {
    make install DESTDIR=${D}
    make install-dev DESTDIR=${D}
    install -D -m 0755 ${B}/binder-ping ${D}${bindir}/binder-ping
    install -D -m 0755 ${B}/binder-list ${D}${bindir}/binder-list
}

PACKAGES =+ "libgbinder-tools"
FILES:libgbinder-tools = "${bindir}/binder-ping ${bindir}/binder-list"
RDEPENDS:libgbinder-tools = "libgbinder"

# Fallback only. gbinder picks a protocol preset from an API level; the level
# belongs to the vendor the device boots against, which is only knowable at
# runtime, so luneos-device-config writes /etc/gbinder.d/10-luneos-device.conf
# from the vendor properties and that overrides this file. Per-machine values
# used to live here and could never take effect - halium-arm64's rootfs is
# shared by devices with different vendor SDKs, so no baked-in number is right.
# This is used only where there is no Android container to read properties from;
# 30 is mid-range of the presets (28, 29, 30, 31, 33, 35, 36).
#
# The value is the same for every machine, so the package stays tune-arch.
# Making it MACHINE_ARCH again would rehash every tune-arch recipe above it
# (libgbinder-radio, ofono-binder-plugin, ...) on each MACHINE switch.
GBINDER_API_LEVEL ?= "30"

do_install:append() {
    install -d ${D}${sysconfdir}
    printf '[General]\nApiLevel = %s\n' "${GBINDER_API_LEVEL}" > ${D}${sysconfdir}/gbinder.conf
}

FILES:${PN} += " ${sysconfdir}"

# gnu17: gbinder_writer.c passes incompatible pointer types, fatal under gnu23.
CFLAGS += "-std=gnu17"
