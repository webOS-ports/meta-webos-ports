FILESEXTRAPATHS:prepend := "${THISDIR}/${PN}:"

# start-android-hals.sh (with its linker config repair), 75-ramoops-keys,
# 80-mtk-epo-config, 85-system-cacerts and the pstore saver are ours, on top
# of the recipe's PR.
PR:append = ".6"

SRC_URI += " \
    file://change-before-dependencies.conf \
    file://75-ramoops-keys \
    file://80-mtk-epo-config \
    file://85-system-cacerts \
    file://save-pstore.sh \
    file://pstore-save.service \
"

do_install:append() {
    install -d ${D}${systemd_unitdir}/system/android-system.service.d
    install -m 0644 ${UNPACKDIR}/change-before-dependencies.conf \
        ${D}${systemd_unitdir}/system/android-system.service.d

    # Key directory for the vendor's encrypted ramoops; see the hook.
    install -m 0755 ${UNPACKDIR}/75-ramoops-keys ${D}${localstatedir}/lib/lxc/android/pre-start.d/

    # MediaTek: let mnld fetch EPO on Wi-Fi without a GPS session; see the hook.
    install -m 0755 ${UNPACKDIR}/80-mtk-epo-config ${D}${localstatedir}/lib/lxc/android/pre-start.d/

    # A CA directory where the GSI has none; see the hook.
    install -m 0755 ${UNPACKDIR}/85-system-cacerts ${D}${localstatedir}/lib/lxc/android/pre-start.d/

    # Copy the last boot's crash records out of pstore.
    install -m 0755 ${UNPACKDIR}/save-pstore.sh ${D}${bindir}
    install -m 0644 ${UNPACKDIR}/pstore-save.service ${D}${systemd_system_unitdir}
}

FILES:${PN} += "${systemd_unitdir}/system/android-system.service.d"
FILES:${PN} += "${systemd_system_unitdir}/pstore-save.service"

# Enabled by hand, like the recipe's own units: in SYSTEMD_SERVICE the class
# would also add it to the package's restart-on-upgrade postinst.
pkg_postinst:${PN}:append() {
    if type systemctl >/dev/null 2>/dev/null; then
        OPTS=""
        if [ -n "$D" ]; then
            OPTS="--root=$D"
        fi
        systemctl $OPTS enable pstore-save.service
    fi
}
