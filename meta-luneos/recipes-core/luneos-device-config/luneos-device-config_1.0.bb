DESCRIPTION = "Derive device configuration at runtime so one rootfs boots on any device"
PR = "r83"

LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10"
SECTION = "base"

# Deliberately not MACHINE_ARCH: the whole point is that this package is the
# same on every device. The per-device data it reads is content, not build
# configuration, and all adaptations ship together - the entire set is a few
# hundred KB.
PACKAGE_ARCH = "${TUNE_PKGARCH}"

# udevadm for input capability queries, and the container's getprop. kmod for
# the modules a boot image stages. python3 for elf-weaken-imports, which
# generators/05-vendor-weak-imports runs for an adaptation that asks for it.
# e2fsprogs for debugfs, which generators/70-pulseaudio-env uses to read a file
# off the stock system partition without mounting it.
RDEPENDS:${PN} = "udev kmod python3-core e2fsprogs"

inherit systemd

# The generators and adaptations live in the ${BPN} files directory and are
# listed here rather than copied out of ${THISDIR} at do_install time. A file
# bitbake does not know about does not contribute to the task signature, so
# editing a generator produced no rebuild at all and the previous one stayed in
# the image - silently, because nothing failed.
SRC_URI = " \
    file://luneos-device-config \
    file://luneos-adaptation \
    file://luneos-device-config.service \
    file://generators \
    file://adaptations \
    file://pulseaudio.conf \
    file://bluebinder-luneos-device.conf \
    file://hardware-keys.json \
    file://sim-hotplug.json \
    file://elf-weaken-imports \
    file://pulseaudio-stock-libcgrouprc.conf \
    file://pulseaudio-vendor-libtinyxml2.conf \
"

# Everything in SRC_URI is a local file, so nothing lands in the default
# ${UNPACKDIR}/${BP}. Point S at the unpack directory itself instead of leaving
# bitbake to warn about a directory that will never exist.
S = "${UNPACKDIR}"

do_install() {
    install -d ${D}${bindir}
    install -m 0755 ${UNPACKDIR}/luneos-device-config ${D}${bindir}
    install -m 0755 ${UNPACKDIR}/luneos-adaptation ${D}${bindir}

    install -d ${D}${systemd_unitdir}/system
    install -m 0644 ${UNPACKDIR}/luneos-device-config.service ${D}${systemd_unitdir}/system
    # Binds what generators/70-pulseaudio-env may leave in /run; a no-op otherwise.
    install -d ${D}${systemd_unitdir}/system/pulseaudio.service.d
    install -m 0644 ${UNPACKDIR}/pulseaudio-stock-libcgrouprc.conf \
        ${D}${systemd_unitdir}/system/pulseaudio.service.d/50-luneos-stock-libcgrouprc.conf
    install -m 0644 ${UNPACKDIR}/pulseaudio-vendor-libtinyxml2.conf \
        ${D}${systemd_unitdir}/system/pulseaudio.service.d/50-luneos-vendor-libtinyxml2.conf

    install -d ${D}${datadir}/luneos/adaptations
    cp -r ${UNPACKDIR}/adaptations/* ${D}${datadir}/luneos/adaptations/
    # The KEY2's vendor sets ro.product.vendor.device to bbf100, its model number,
    # and that is the codename luneos-adaptation looks up.
    ln -sf athena ${D}${datadir}/luneos/adaptations/bbf100

    install -d ${D}${libdir}/luneos-device-config/generators
    install -m 0755 ${UNPACKDIR}/generators/* ${D}${libdir}/luneos-device-config/generators/
    # Beside the generators, not among them: every executable in generators/
    # is run as one.
    install -m 0755 ${UNPACKDIR}/elf-weaken-imports ${D}${libdir}/luneos-device-config/

    # Ship the configd override layer directory empty. /etc/configd/layers.json
    # already declares it at priority 900; shipping the mount point means the
    # runtime bind does not have to mkdir into the rootfs.
    install -d ${D}${sysconfdir}/configd/layers/overlay

    # Empty target for generators/70-pulseaudio-env to shadow.
    install -d ${D}${sysconfdir}/default
    install -m 0644 ${UNPACKDIR}/pulseaudio.conf ${D}${sysconfdir}/default/pulseaudio.conf

    # Empty target for generators/76-hardware-keys to shadow. The shell reads this
    # for per-device hardware key actions; "{}" - what a device that overrides
    # nothing gets - leaves it on the defaults the shell itself ships.
    install -d ${D}${sysconfdir}/luneos
    install -m 0644 ${UNPACKDIR}/hardware-keys.json ${D}${sysconfdir}/luneos/hardware-keys.json

    # Empty target for generators/41-sim-hotplug to shadow; "{}" keeps the
    # shell's SIM restart prompt off.
    install -m 0644 ${UNPACKDIR}/sim-hotplug.json ${D}${sysconfdir}/luneos/sim-hotplug.json

    # Empty target for the generated gbinder API level to shadow. Empty, it
    # changes nothing: libgbinder reads it as a keyfile without groups and keeps
    # /etc/gbinder.conf's fallback.
    install -d ${D}${sysconfdir}/gbinder.d
    install -m 0644 /dev/null ${D}${sysconfdir}/gbinder.d/10-luneos-device.conf

    # Empty target for generators/80-bluebinder-env to shadow.
    install -d ${D}${localstatedir}/lib/environment/bluebinder
    install -m 0644 ${UNPACKDIR}/bluebinder-luneos-device.conf \
        ${D}${localstatedir}/lib/environment/bluebinder/luneos-device.conf
}

FILES:${PN} += "${systemd_unitdir}/system/pulseaudio.service.d ${datadir}/luneos/adaptations ${libdir}/luneos-device-config ${sysconfdir}/configd/layers/overlay ${sysconfdir}/default/pulseaudio.conf ${localstatedir}/lib/environment/bluebinder/luneos-device.conf ${sysconfdir}/luneos/hardware-keys.json ${sysconfdir}/luneos/sim-hotplug.json ${sysconfdir}/gbinder.d/10-luneos-device.conf"

SYSTEMD_SERVICE:${PN} = "luneos-device-config.service"

# Empty targets for the Tier 2 (sparse/) binds. luneos-device-config binds each
# file of an adaptation's sparse/etc and sparse/usr/lib/luneos/device over the
# same path in the rootfs, and a bind needs something to mount onto. It used to
# create an empty file there at the first boot, which a read-only rootfs
# refuses: on q25 /etc/libncicore.conf was made that way. Shipping the empty
# files instead keeps the rootfs unwritten.
#
# Generated after the whole do_install, bbappends included (meta-zinwa adds
# Q25's libncicore.conf there), from the sparse files actually installed. An
# empty file has to read the same as no file to everyone else: libncicore
# applies each key only if present, and camera-droid-heal (gst-droid) gates on
# its file being non-empty. A path another package ships is left out here:
# the bind then mounts onto that package's file, as it always did.
do_install[postfuncs] += "luneos_sparse_placeholders"
luneos_sparse_placeholders() {
    for sparse in ${D}${datadir}/luneos/adaptations/*/sparse; do
        [ -d "$sparse" ] || continue
        for sub in etc usr/lib/luneos/device; do
            [ -d "$sparse/$sub" ] || continue
            (cd "$sparse/$sub" && find . -type f) | while read -r rel; do
                target="${D}/$sub/${rel#./}"
                [ -e "$target" ] && continue
                install -d "$(dirname "$target")"
                install -m 0644 /dev/null "$target"
            done
        done
    done
}
FILES:${PN} += "${nonarch_libdir}/luneos/device"
