SUMMARY = "Waydroid uses a container-based approach to boot a full Android system"
DESCRIPTION = "Runtime for Android applications which runs a full Android system \
    in a container using Linux namespaces (user, ipc, net, mount) to \
    separate the Android system fully from the host."
LICENSE = "GPL-3.0-only"
LIC_FILES_CHKSUM = "file://LICENSE;md5=1ebbd3e34237af26da5dc08a4e440464"

SECTION = "webos/support"

# Upstream, not a fork. The LuneOS additions - the install target, the launcher
# entry and the webOS application generation - are the patches below, so they
# are reviewable here rather than carried in a personal branch.
SRCREV = "c75abd082a028ab58d0cba1d450ebe919dde8dc0"
SPV = "1.6.3"
PV = "${SPV}"
# Bumped whenever the shipped patches or helper scripts change: they alter what
# the package contains without moving SRCREV or PV, so without this an already
# installed waydroid stays at the previous build. Reset at the 1.6.3 move.
PR = "r63"

# Pre-installed images, for machines whose system/vendor pairing is frozen.
#
# Waydroid disables OTA once it finds images under
# /usr/share/waydroid-extra/images: it sets system_ota and vendor_ota to
# "None". That is what we want on tissot and mido, whose HALIUM_9 vendor line
# upstream stopped building, and the opposite of what a Treble target wants -
# there the vendor type is a property of whichever device booted the image,
# known only at runtime, so the images have to come from the OTA channel.
#
# Caveat for the 1.4.2 pinned above, measured on tissot: 1.4.2 still contacts
# the channel first and only falls back to "None" after the request fails, and
# http.retrieve() catches just ValueError and HTTPError - a DNS failure raises
# URLError and aborts "waydroid init". So on 1.4.2 a pre-installed machine
# still needs working DNS to initialise. 1.6.3 returns before any network call,
# which is one more reason to land that rebase.
#
# Machines that should resolve their own images set this empty.
WAYDROID_IMAGE_RDEPENDS ?= "waydroid-data"
# mindphone has no room for them: its rootfs is a 2.4G loop image with a few
# hundred MB free, while /var lives on userdata with tens of GB. The images
# have to come from the OTA channel into /var/lib/waydroid/images, or be
# placed there and bind mounted over a preinstalled path.
WAYDROID_IMAGE_RDEPENDS:mindphone = ""
# Every other Halium machine resolves its images at runtime as well. The vendor
# type is a property of the device (vndk), and the frozen pairs only exist for
# the HALIUM_9 line, which only tissot-halium and mido-halium need. Anywhere
# else WAYDROID_HALIUM_LEVEL is empty and waydroid-data's vendor URL comes out as
#   .../lineage-16.0-20250809--waydroid_arm64-vendor.zip
# which is a 404, failing do_fetch for the whole image (seen on sargo).
# Measured on sargo, which reports vndk 32 and therefore HALIUM_13: the channel
# serves a current lineage-20.0 pair for waydroid_arm64, so the OTA path is both
# correct and maintained here, unlike the frozen HALIUM_9 line. halium-arm64 and
# halium-arm are the generic GSI rootfs images and fall under the same rule.
# tissot-halium and mido-halium were pinned to waydroid-data while upstream's
# channel had nothing for HALIUM_9. LuneOS's own channel (waydroid-channels.cfg)
# serves the Android 17 image for every vendor type, HALIUM_9 included, so they
# resolve theirs at runtime too, and keep getting updates.
WAYDROID_IMAGE_RDEPENDS:halium = ""

# python3-pyclip is still required: clipboard_manager.py imports it at module
# level in 1.6.3 and gates the whole clipboard thread on the import succeeding,
# so dropping it silently removes Android<->host copy/paste. (It has never been
# removed upstream - the only commit touching it since the initial import just
# reworded a warning.) It is not sufficient on its own; see the wl-clipboard
# note below.
#
# The rest are things waydroid calls at runtime that only happened to be on the
# image already: python3-dbus is imported all through tools/interfaces and
# tools/services, and waydroid-net.sh shells out to dnsmasq, iptables and ip to
# bring up waydroid0 and NAT the container out. Declaring them keeps a future
# image that drops one of them from silently taking Android's networking with it.
RDEPENDS:${PN} += "${WAYDROID_IMAGE_RDEPENDS} lxc python3-gbinder python3-pygobject \
    libgbinder python3-pyclip python3-dbus dnsmasq iptables iproute2"

# The first-start download (0011, waydroid-luneos-download): luna-send to ask
# notificationmgr and downloadmgr, the JSON both answer in, zipfile for the
# images and the look inside them, shlex for the launcher's summary of the
# plan, and flock so that two taps do not ask twice. zipfile was needed before
# too and only happened to be on the image. Its progress shows in the shared
# dashboard app (org.webosports.app.progress), launched with the state file.
RDEPENDS:${PN} += "luna-service2 python3-json python3-compression python3-shell \
    util-linux-flock org.webosports.app.progress"
# debugfs reads files out of system.img without mounting it: the jar the
# NetworkStats fix is matched against, and Android's Generic key maps that
# waydroid-luneos-keymap builds the phone keyboard's map from.
RDEPENDS:${PN} += "e2fsprogs"
# The LuneOS media folders shared with Android (waydroid-luneos-shares).
RDEPENDS:${PN} += "bindfs"
# waydroid-luneos-microg downloads microG and checks its sha256.
RDEPENDS:${PN} += "python3-netclient python3-crypt"
# downloadmgr does the transfer when it is there; without it Waydroid falls
# back to fetching the images itself, as upstream does, with no progress shown.
RRECOMMENDS:${PN} += "luna-downloadmgr"
# F-Droid in Android from the first boot, as a system app with the privileged
# extension. Recommended rather than required, so an image can leave it out
# with BAD_RECOMMENDATIONS.
RRECOMMENDS:${PN} += "waydroid-fdroid"
# Without a GPU render node Android renders through llvmpipe, which overruns
# gralloc.default's buffers and kills SurfaceFlinger (0020). This is the
# padded gralloc that stops it; Waydroid uses it only when it is installed.
RRECOMMENDS:${PN} += "waydroid-gralloc"

# The package varies by machine - WAYDROID_IMAGE_RDEPENDS decides whether it
# pulls waydroid-data, and mindphone gets a config file nothing else does. That
# only has to become a per-machine PACKAGE_ARCH where a COMPATIBLE_MACHINE entry
# shares its TUNE_PKGARCH with another one that disagrees on content:
#
#   - tissot-halium, mido-halium and halium-arm64 all share TUNE_PKGARCH
#     aarch64-halium, but only halium-arm64 sets WAYDROID_IMAGE_RDEPENDS empty -
#     tissot-halium and mido-halium both keep the default. Left alone, building
#     tissot after halium-arm64 overwrites the aarch64-halium feed entry with a
#     package that demands waydroid-data, and the GSI machine's opkg then
#     refuses it with "nothing provides waydroid-data". halium-arm64 is the odd
#     one out, so it is the one that needs pulling into its own arch.
#   - pinephone, pinephonepro and pinetab2 are deliberately pinned to the plain
#     "aarch64" DEFAULTTUNE (see their machine .conf files) specifically so
#     they can reuse each other's prebuilt packages instead of rebuilding Qt
#     and WebEngine per device. None of them override WAYDROID_IMAGE_RDEPENDS,
#     so forcing MACHINE_ARCH on them would defeat that sharing for no reason.
#   - raspberrypi3 and raspberrypi4 (32-bit) likewise share the cortexa7
#     tune and take the default content, so the same applies under :rpi.
#   - mindphone's TUNE_PKGARCH (cortexa8 + the "-halium" suffix) is shared
#     with hammerhead-halium and tenderloin-halium for sstate reuse, but
#     neither of those two builds waydroid, so that pairing alone would need
#     nothing here. halium-arm deliberately joins the same cortexa8 tune too
#     (see halium-arm.conf) so it can share sstate with mindphone - which
#     reopens the collision: mindphone's do_install:append:mindphone ships an
#     extra config file halium-arm's package does not. mindphone is the one
#     pulled into its own arch, not halium-arm, so any future device that
#     lands on this tune with the plain content (the common case, matching
#     how tissot-halium/mido-halium stayed the default above) keeps sharing
#     with halium-arm without needing its own line here.
# Content differs from tissot-halium/mido-halium, which share the tune, so every
# other Halium machine gets its own arch. halium-arm stays on the cortexa8 tune
# it shares with mindphone, as explained above.
PACKAGE_ARCH:halium = "${MACHINE_ARCH}"
PACKAGE_ARCH:tissot-halium = "${TUNE_PKGARCH}"
PACKAGE_ARCH:mido-halium = "${TUNE_PKGARCH}"
PACKAGE_ARCH:halium-arm = "${TUNE_PKGARCH}"
PACKAGE_ARCH:mindphone = "${MACHINE_ARCH}"

# these modules are directly included in android-flavored kernels
# Note: Waydroid requires kernel >= 3.18 !
RRECOMMENDS:${PN} += " \
    kernel-module-ashmem-linux \
    kernel-module-binder-linux \
"

SRC_URI = "git://github.com/waydroid/waydroid.git;branch=main;protocol=https \
    file://0001-lxc-copy-host-permissions-on-non-Treble-hosts-too.patch \
    file://0003-Makefile-add-a-LuneOS-install-target.patch \
    file://0004-data-add-the-LuneOS-application-files.patch \
    file://0005-user_manager-give-every-Android-app-a-webOS-app.patch \
    file://0006-notification_manager-post-to-com.webos.notification.patch \
    file://0008-lxc-do-not-claim-NFC-the-container-cannot-reach.patch \
    file://0009-appinfo-request-the-ACGs-Waydroid-actually-uses.patch \
    file://0010-container_manager-leave-the-host-s-nfcd-alone.patch \
    file://0011-images-say-what-a-download-will-take-and-fetch-it-th.patch \
    file://0012-data-pass-SAM-s-launch-parameters-on-to-the-LuneOS-l.patch \
    file://0013-notification_manager-leave-Android-s-own-system-noti.patch \
    file://0014-user_manager-ask-SAM-to-rescan-changed-apps-instead-.patch \
    file://0015-drivers-take-the-first-binder-node-that-exists.patch \
    file://0016-upgrader-pick-the-binder-nodes-again-on-upgrade.patch \
    file://0017-images-bind-the-host-s-EGL-and-ODM-only-for-HALIUM-v.patch \
    file://0019-container_manager-stop-every-waydroid-sensord-not-on.patch \
    file://0020-images-let-a-padded-gralloc.waydroid-take-over-from-.patch \
    file://0021-user_manager-copy-an-app-s-icon-once-Android-has-wri.patch \
    file://0022-data-do-not-let-a-missing-CHECKSUM-target-stop-waydr.patch \
    file://0023-interfaces-build-the-service-manager-again-while-wai.patch \
    file://0024-notification_manager-import-what-the-icon-writer-use.patch \
    file://0025-config-take-images-the-user-put-in-var-lib-waydroid-.patch \
    file://0026-http-give-up-on-a-fetch-that-stalls.patch \
    file://0027-notification_manager-no-empty-buttons-and-a-title-al.patch \
    file://0029-http-resume-a-luna-download-a-server-timeout-interru.patch \
    file://0030-lxc-Mount-writable-tmpfs-at-metadata-for-aconfig-sto.patch \
    file://0031-lxc-Declare-host-HALs-via-a-generated-VINTF-fragment.patch \
    file://0032-lxc-Mount-the-host-binder-node-for-AIDL-passthrough.patch \
    file://0033-lxc-Factor-out-the-host-VINTF-scan.patch \
    file://0034-lxc-Declare-the-host-AIDL-camera-provider.patch \
    file://0035-lxc-Declare-the-host-AIDL-Codec2-stores.patch \
    file://0028-lxc-images-take-the-host-s-vendor-from-a-prepared-vi.patch \
    file://0036-lxc-tell-binder-when-the-container-is-frozen.patch \
    file://0037-lxc-read-the-VINTF-fragments-of-the-host-Android-s-APEXes.patch \
    file://0038-seccomp-refuse-PTRACE_TRACEME-as-Android-s-SELinux-does.patch \
    file://0039-gnss-implement-GNSS-AIDL-HAL-and-add-location-provid.patch \
    file://0040-gnss-Always-report-horizontal-accuracy.patch \
    file://0041-gnss-Log-Lomiri-position-updates-at-debug-level.patch \
    file://0042-gnss-Close-the-Lomiri-session-when-stopping.patch \
    file://0043-gnss-Keep-the-provider-running-for-60-s-after-Androi.patch \
    file://0044-gnss-add-a-LuneOS-location-provider.patch \
    file://0045-luneos_lock-give-Android-a-credential-while-LuneOS-h.patch \
    file://0046-luneos_lock-the-LuneOS-passcode-for-Android-s-creden.patch \
    file://0047-notification_manager-messages-with-actions-are-notif.patch \
    file://0048-images-bind-the-overlay-s-files-where-the-kernel-has.patch \
    file://0049-lxc-bind-the-LuneOS-KeyMint-bridge-socket-directory.patch \
    file://0050-images-bind-the-host-s-EGL-only-where-the-image-has.patch \
    file://0051-appinfo-ask-SAM-for-30-MB-when-an-Android-app-launch.patch \
    file://0052-lxc-the-host-s-identity-for-attestation-and-the-fing.patch \
    file://0053-lxc-mount-selinuxfs-when-the-host-has-loaded-a-policy.patch \
    file://service-connectivity-netstats-fix.jar;unpack=0 \
    file://org.lineageos.platform-notification-fix.jar;unpack=0 \
    file://services-flagsecure-fix.jar;unpack=0 \
    file://waydroid-luneos-prepare.sh \
    file://waydroid-luneos-nfc-handoff \
    file://waydroid-container-nfc-handoff.conf \
    file://luneos-waydroid-enabled.conf \
    file://waydroid-luneos-prepare.service \
    file://waydroid-luneos-session.sh \
    file://waydroid-luneos-session-env.sh \
    file://waydroid-luneos-app.sh \
    file://waydroid-luneos-download.sh \
    file://waydroid-luneos-manage.sh \
    file://waydroid-luneos-shares.sh \
    file://waydroid-luneos-keymap.py \
    file://waydroid-luneos-hostgpu.py \
    file://waydroid-luneos-microg.sh \
    file://waydroid-luneos-gapps.sh \
    file://waydroid-register/appinfo.json \
    file://waydroid-register/index.html \
    file://waydroid-luneos-init.service \
    file://waydroid-luneos-launchd \
    file://waydroid-luneos-launchd.service \
    file://waydroid-luneos-thaw \
    file://waydroid-luneos-thaw.service \
    file://waydroid-luneos-selinux-enforce.sh \
    file://waydroid-selinux-enforce.service \
    file://waydroid-luneos-mount-private.sh \
    file://waydroid-mount-private.service \
    file://mkpriv.c \
    file://waydroid-luneos-session.service \
    file://waydroid-luneos.conf.mindphone \
    file://waydroid-luneos.conf.brax3-iode \
    file://waydroid-luneos.conf.m6t \
    file://zramswap.conf.m6t \
    file://zram-on-m6t.conf \
    file://waydroid-luneos.conf.hammerhead \
    file://zramswap.conf.hammerhead \
    file://waydroid-channels.cfg \
"

# Needs quite new kernel (probably >= 3.18) and from LuneOS supported machines
# only qemux86, qemux86-64, rpi, Pine64 and other mainline) MACHINEs have it
# Unlink ashmem, binder drop qemux86 here, because waydroid-data is available only
# for following 4 archs (x86-64, armv7a, armv7ve, aarch64)
COMPATIBLE_MACHINE ?= "(^$)"
COMPATIBLE_MACHINE:qemux86-64 = "(.*)"
COMPATIBLE_MACHINE:rpi = "(.*)"
COMPATIBLE_MACHINE:pinephone = "(.*)"
COMPATIBLE_MACHINE:pinephonepro = "(.*)"
COMPATIBLE_MACHINE:pinetab2 = "(.*)"
# Every halium machine, via the "halium" MACHINEOVERRIDES entry that
# meta-android-halium.inc sets. A container and binder are exactly what waydroid
# needs, so that is the real condition; the per-machine list this replaces missed
# q25, athena, mp01 and radon, which build their own rootfs rather than running
# halium-arm64's and so never got it.
COMPATIBLE_MACHINE:halium = "(.*)"

inherit pkgconfig
inherit webos_app
inherit webos_filesystem_paths
inherit webos_systemd

# waydroid-luneos-prepare recreates the host state Waydroid needs but does not
# create itself - binder nodes on a binderfs kernel, the image bind mount, host
# GPU HAL bridging - none of which survives a reboot. waydroid-luneos-session
# starts the per-user session against the LuneOS compositor; see the script for
# why that is interim.
# Deliberately no waydroid-init.service.
#
# Running "waydroid init" from a boot-time unit is wrong on a machine that
# fetches its images over the network: on a freshly flashed device there is no
# network yet, so the unit fails, and because waydroid-container.service was
# ordered After= it, the container then failed too - which is exactly the state
# tissot was found in. Initialising is a user action, and it now happens on
# demand from the launcher, which is also the only place that can wait for it.

# Keep waydroid-container.service in files/: webos_systemd.bbclass synthesises a
# SRC_URI entry per unit name, so deleting it fails the build at fetch time.
WEBOS_SYSTEMD_SERVICE = "waydroid-container.service \
    waydroid-luneos-prepare.service waydroid-luneos-session.service \
    waydroid-luneos-launchd.service waydroid-luneos-thaw.service \
    waydroid-selinux-enforce.service waydroid-mount-private.service"

# Android fills the memory of the M6T (1.75 GB) by itself, so there it starts
# with the first Android app and not with the phone: waydroid-luneos-app starts
# both units when they are not running.
SYSTEMD_SERVICE:${PN}:m6t-halium = "waydroid-luneos-prepare.service \
    waydroid-luneos-launchd.service waydroid-luneos-thaw.service"
# The same on the Nexus 5 (1.8 GB).
SYSTEMD_SERVICE:${PN}:hammerhead-halium = "waydroid-luneos-prepare.service \
    waydroid-luneos-launchd.service waydroid-luneos-thaw.service"

CLEANBROKEN = "1"

# No USE_NFTABLES: it only patches LXC_USE_NFT=true into waydroid-net.sh, and
# the script still gates on finding an nft binary that answers "list ruleset".
# None of our machines ship nft (the emulator and Pine64 kernels build NF_TABLES,
# the others do not), so every device falls through to the iptables path
# regardless - verified on tissot, mindphone and sargo, all of which NAT the
# container correctly. Setting a flag
# that nothing can honour only invites someone to believe it.
EXTRA_OEMAKE = "SYSD_DIR=${systemd_system_unitdir} WAYDROID_VERSION=${SPV}"

# waydroid-luneos-mkpriv is a tiny helper that runs INSIDE the Android container
# (nsenter into the zygotes' mount namespaces, to drop shared mount propagation).
# The container has no glibc, so it must be fully static - no dynamic deps. -no-pie
# because the webOS security CFLAGS default to -pie, which -static rejects.
do_compile:append() {
    ${CC} -O2 -static -no-pie -o ${B}/waydroid-luneos-mkpriv ${UNPACKDIR}/mkpriv.c
}
# A static ELF has no .dynamic/GNU_HASH; silence the related QA checks for it.
INSANE_SKIP:${PN} += "ldflags textrel"

do_install() {
    # oe_runmake, not make: EXTRA_OEMAKE carries WAYDROID_VERSION, which is what
    # replaces __VERSION__ in the launcher entry. Called as plain make it never
    # arrived, and every build shipped an app declaring version 0.0.0.
    oe_runmake install_luneos DESTDIR=${D}

    install -d ${D}${libexecdir}
    install -m 0755 ${UNPACKDIR}/waydroid-luneos-prepare.sh ${D}${libexecdir}/waydroid-luneos-prepare
    install -m 0755 ${UNPACKDIR}/waydroid-luneos-nfc-handoff ${D}${libexecdir}/waydroid-luneos-nfc-handoff
    # Drop-in so the NFC handoff wires onto the upstream waydroid-container.service
    # that install_luneos ships, without shadowing the unit itself.
    install -d ${D}${systemd_system_unitdir}/waydroid-container.service.d
    install -m 0644 ${UNPACKDIR}/waydroid-container-nfc-handoff.conf ${D}${systemd_system_unitdir}/waydroid-container.service.d/nfc-handoff.conf
    # Skip every Waydroid unit on a device whose deviceinfo turns Waydroid off
    # (luneos-device-config's generators/39-waydroid).
    for unit in waydroid-container waydroid-luneos-prepare waydroid-luneos-init \
                waydroid-luneos-session waydroid-luneos-launchd waydroid-luneos-thaw \
                waydroid-selinux-enforce waydroid-mount-private; do
        install -d ${D}${systemd_system_unitdir}/$unit.service.d
        install -m 0644 ${UNPACKDIR}/luneos-waydroid-enabled.conf \
            ${D}${systemd_system_unitdir}/$unit.service.d/50-luneos-waydroid-enabled.conf
    done
    install -m 0755 ${UNPACKDIR}/waydroid-luneos-session.sh ${D}${libexecdir}/waydroid-luneos-session
    install -m 0644 ${UNPACKDIR}/waydroid-luneos-session-env.sh ${D}${libexecdir}/waydroid-luneos-session-env
    install -m 0755 ${UNPACKDIR}/waydroid-luneos-app.sh ${D}${libexecdir}/waydroid-luneos-app
    install -m 0644 ${UNPACKDIR}/waydroid-luneos-download.sh ${D}${libexecdir}/waydroid-luneos-download
    install -m 0644 ${UNPACKDIR}/waydroid-luneos-manage.sh ${D}${libexecdir}/waydroid-luneos-manage
    install -m 0755 ${UNPACKDIR}/waydroid-luneos-shares.sh ${D}${libexecdir}/waydroid-luneos-shares
    install -m 0755 ${UNPACKDIR}/waydroid-luneos-keymap.py ${D}${libexecdir}/waydroid-luneos-keymap
    install -m 0755 ${UNPACKDIR}/waydroid-luneos-hostgpu.py ${D}${libexecdir}/waydroid-luneos-hostgpu
    install -m 0755 ${UNPACKDIR}/waydroid-luneos-microg.sh ${D}${libexecdir}/waydroid-luneos-microg
    install -m 0755 ${UNPACKDIR}/waydroid-luneos-gapps.sh ${D}${libexecdir}/waydroid-luneos-gapps

    # Google's registration page in a WAM window, for waydroid-luneos-gapps:
    # Google refuses sign-in in the browser but takes it there.
    install -d ${D}${webos_applicationsdir}/org.webosports.app.waydroid-register
    install -m 0644 ${UNPACKDIR}/waydroid-register/appinfo.json ${UNPACKDIR}/waydroid-register/index.html \
        ${D}${webos_applicationsdir}/org.webosports.app.waydroid-register/
    ln -sf ../Waydroid/icon.png ${D}${webos_applicationsdir}/org.webosports.app.waydroid-register/icon.png
    install -m 0755 ${UNPACKDIR}/waydroid-luneos-launchd ${D}${libexecdir}/waydroid-luneos-launchd
    install -m 0755 ${UNPACKDIR}/waydroid-luneos-thaw ${D}${libexecdir}/waydroid-luneos-thaw
    install -m 0755 ${UNPACKDIR}/waydroid-luneos-selinux-enforce.sh ${D}${libexecdir}/waydroid-luneos-selinux-enforce
    install -m 0755 ${UNPACKDIR}/waydroid-luneos-mount-private.sh ${D}${libexecdir}/waydroid-luneos-mount-private
    install -m 0755 ${B}/waydroid-luneos-mkpriv ${D}${libexecdir}/waydroid-luneos-mkpriv

    # Prebuilt framework jar for the NetworkStats bpf-null fix, applied into the
    # Waydroid system overlay by waydroid-luneos-prepare. Named after the
    # sha256 of the service-connectivity.jar it replaces, which is what the
    # script matches the image against. That original is the same in all six
    # lineage-20 images of 26-27 Sep 2026 (VANILLA and GAPPS, arm, arm64 and
    # x86_64), so this one jar covers every choice the launcher offers.
    install -d ${D}${datadir}/waydroid-luneos/netstats-fix
    install -m 0644 ${UNPACKDIR}/service-connectivity-netstats-fix.jar \
        ${D}${datadir}/waydroid-luneos/netstats-fix/4cdd8de6c8508672ee6c3940e08ee136706b657956ba40a47f8c141b8214f09f.jar

    # The same for the notification text fix: org.lineageos.platform.jar with
    # WayDroidService reading notification text as CharSequence and skipping
    # group summaries. Filed under the sha256 of the jar in the arm64 GAPPS
    # image built 26 Sep 2026 (UTC), the only one it was checked against; an image
    # with any other jar runs without it.
    install -d ${D}${datadir}/waydroid-luneos/notification-fix
    install -m 0644 ${UNPACKDIR}/org.lineageos.platform-notification-fix.jar \
        ${D}${datadir}/waydroid-luneos/notification-fix/a45e4836805df5d11530f1f424565a86a0540a88989d00a8c3ab327b7ec21af2.jar

    # The FLAG_SECURE fix (opt-in, WAYDROID_HCE): services.jar with
    # WindowState.isSecureLocked() patched to always return false, so banking,
    # payment and DRM windows render in Waydroid instead of a black screen that
    # aborts the compositor. Filed under the sha256 of services.jar in the arm64
    # GAPPS image built 26-27 Sep 2026, the only one it was built against; an
    # image with any other services.jar runs without it.
    install -d ${D}${datadir}/waydroid-luneos/flagsecure-fix
    install -m 0644 ${UNPACKDIR}/services-flagsecure-fix.jar \
        ${D}${datadir}/waydroid-luneos/flagsecure-fix/2634ae4c9f2d8fcb9e3cf269606bd8f0e99ae8b53dd04beaa409dde7842a72cb.jar

    install -d ${D}${systemd_system_unitdir}
    install -m 0644 ${UNPACKDIR}/waydroid-luneos-prepare.service ${D}${systemd_system_unitdir}
    install -m 0644 ${UNPACKDIR}/waydroid-luneos-session.service ${D}${systemd_system_unitdir}
    install -m 0644 ${UNPACKDIR}/waydroid-luneos-launchd.service ${D}${systemd_system_unitdir}
    install -m 0644 ${UNPACKDIR}/waydroid-luneos-thaw.service ${D}${systemd_system_unitdir}
    install -m 0644 ${UNPACKDIR}/waydroid-selinux-enforce.service ${D}${systemd_system_unitdir}
    install -m 0644 ${UNPACKDIR}/waydroid-mount-private.service ${D}${systemd_system_unitdir}
    # Not in WEBOS_SYSTEMD_SERVICE: that would have it enabled, and it is
    # started on demand only. See the unit.
    install -m 0644 ${UNPACKDIR}/waydroid-luneos-init.service ${D}${systemd_system_unitdir}

    # The OTA channel "waydroid init" asks for images: LuneOS's own.
    install -d ${D}${datadir}/waydroid-extra
    install -m 0644 ${UNPACKDIR}/waydroid-channels.cfg ${D}${datadir}/waydroid-extra/channels.cfg
}

# Device specifics for waydroid-luneos-prepare. Only machines that need one
# ship a file; the script no-ops on every step when it is absent.
do_install:append:mindphone() {
    install -d ${D}${sysconfdir}/default
    install -m 0644 ${UNPACKDIR}/waydroid-luneos.conf.mindphone ${D}${sysconfdir}/default/waydroid-luneos
}

do_install:append:m6t-halium() {
    install -d ${D}${sysconfdir}/default
    install -m 0644 ${UNPACKDIR}/waydroid-luneos.conf.m6t ${D}${sysconfdir}/default/waydroid-luneos

    # Swap for LuneOS and Android together.
    install -d ${D}${sysconfdir}/default/zram ${D}${systemd_system_unitdir}/zram-on.service.d
    install -m 0644 ${UNPACKDIR}/zramswap.conf.m6t ${D}${sysconfdir}/default/zram/zramswap.conf
    install -m 0644 ${UNPACKDIR}/zram-on-m6t.conf ${D}${systemd_system_unitdir}/zram-on.service.d/50-m6t.conf
}

do_install:append:hammerhead-halium() {
    install -d ${D}${sysconfdir}/default
    install -m 0644 ${UNPACKDIR}/waydroid-luneos.conf.hammerhead ${D}${sysconfdir}/default/waydroid-luneos

    # Swap for LuneOS and Android together; zram-on-m6t.conf only points zram-on.sh at the file.
    install -d ${D}${sysconfdir}/default/zram ${D}${systemd_system_unitdir}/zram-on.service.d
    install -m 0644 ${UNPACKDIR}/zramswap.conf.hammerhead ${D}${sysconfdir}/default/zram/zramswap.conf
    install -m 0644 ${UNPACKDIR}/zram-on-m6t.conf ${D}${systemd_system_unitdir}/zram-on.service.d/50-hammerhead.conf
}

# The HALIUM_13 vendor image on the host's Mali driver, through the host
# vendor view waydroid-luneos-hostgpu prepares. Tested with iodeOS's Android
# 16 vendor only; BaseOS's has not been tried.
do_install:append:brax3-iode() {
    install -d ${D}${sysconfdir}/default
    install -m 0644 ${UNPACKDIR}/waydroid-luneos.conf.brax3-iode ${D}${sysconfdir}/default/waydroid-luneos
}

FILES:${PN} += " \
    ${sysconfdir} \
    ${libdir} \
    ${datadir}/dbus-1 \
    ${datadir}/polkit-1 \
    ${datadir}/waydroid-luneos \
    ${datadir}/waydroid-extra/channels.cfg \
    ${prefix}/libexec \
    ${webos_applicationsdir}/Waydroid \
    ${webos_applicationsdir}/org.webosports.app.waydroid-register \
"

# Usage
# =====
# Below is obsolete since Waydroid can now just be started from Launcher, however it's good to keep for reference
#
# mkdir -p /run/luna-session/
# mount --bind /tmp/luna-session /run/luna-session/
# export XDG_RUNTIME_DIR=/run/luna-session
# export XDG_SESSION_TYPE=wayland
# -- /etc/gbinder.conf comes from libgbinder, and luneos-device-config sets
#    the API level from the vendor in /etc/gbinder.d/10-luneos-device.conf
#
# Then:
# 0. waydroid init (just once, but needs network !)
# 1. either
#      waydroid show-full-ui
#    or
#      waydroid session start
#      waydroid app launch com.android.settings
