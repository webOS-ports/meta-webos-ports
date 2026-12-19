# Copyright (c) 2012-2014 LG Electronics, Inc.

DESCRIPTION = "Reference Open webOS image"
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10"

# IMAGE_FEATURES control content of the webOS reference images
#
# By default we install packagegroup-core-boot and packagegroup-webos-extended packages
# this gives full working Open webOS image.
#
# Available IMAGE_FEATURES:
#
# - webos-test          - QA
# - webos-extended      - webOS components
#
# and IMAGE_FEATURES from core-image

FEATURE_PACKAGES_webos-extended = "packagegroup-webos-extended"
FEATURE_PACKAGES_webos-test = "packagegroup-webos-test"

WEBOS_IMAGE_DEFAULT_SSH_IMAGE_FEATURE = "ssh-server-dropbear"
WEBOS_IMAGE_DEFAULT_FEATURES = "package-management"

WEBOS_IMAGE_DEFAULT_FEATURES:append = "${@ ' ${WEBOS_IMAGE_DEFAULT_SSH_IMAGE_FEATURE}' if d.getVar('WEBOS_DISTRO_PRERELEASE') != '' else ''}"

WEBOS_IMAGE_DEFAULT_FEATURES:append = "${@ ' webos-production-image' if d.getVar('WEBOS_DISTRO_PRERELEASE') == '' else ''}"

WEBOS_IMAGE_BASE_INSTALL = '\
    packagegroup-core-boot \
    packagegroup-webos-extended \
    \
    ${WEBOS_IMAGE_EXTRA_INSTALL} \
    '

WEBOS_IMAGE_EXTRA_INSTALL ?= ""

IMAGE_INSTALL ?= "${WEBOS_IMAGE_BASE_INSTALL}"

# Perform validation for all ls2 security configuration jsons
IMAGE_CLASSES += "webos_ls2_conf_validate"

# Add ${webos_sysconfdir}/build/image-name during image construction that contains the image name
ROOTFS_POSTPROCESS_COMMAND += "rootfs_set_image_name clean_python_installation verify_acg"

# Can be used to echo image name to ${webos_sysconfdir}/build/image-name
rootfs_set_image_name () {
    mkdir -p ${IMAGE_ROOTFS}${webos_sysconfdir}/build
    echo ${IMAGE_BASENAME} > ${IMAGE_ROOTFS}${webos_sysconfdir}/build/image-name
}

# cleanup python installation
clean_python_installation () {
    for p in `find ${IMAGE_ROOTFS}${libdir} -name "*pyo" `
    do
        rm -f $p
    done
}

# run LS2 ACG verification code
python verify_acg () {
    def herror(c, m):
        oe.qa.handle_error(c, m, d)

    webos.verify_ls2_acg.handle_error = herror
    if not webos.verify_ls2_acg.Verify("${IMAGE_ROOTFS}"):
        bb.note("LS2 hub config not found, ACG verification skipped")
}

# A hook function to support read-only-rootfs IMAGE_FEATURES.
#
# oe-core's read_only_rootfs_hook sets / to "ro" in fstab only on a line that
# starts with /dev/root, as did the webOS original of this hook. Ours starts
# with "rootfs" (base-files' fstab in meta-luneos), so the feature left /
# at "defaults", and systemd-remount-fs mounted it read-write again right
# after the initramfs had mounted it read-only (seen on q25, December 2026).
# Like oe-core, this also sets the root's fsck pass to 0. The rcS part of the
# original went: it is for sysvinit, which oe-core's hook covers.
webos_read_only_rootfs_hook () {
    sed -i -e '/^rootfs[[:space:]]\+\/[[:space:]]/{s/defaults/ro/;s/\([[:space:]]*[[:digit:]]\)\([[:space:]]*\)[[:digit:]]$/\1\20/}' \
        ${IMAGE_ROOTFS}${sysconfdir}/fstab
    if ! grep -qE '^rootfs[[:space:]]+/[[:space:]]+[^[:space:]]+[[:space:]]+ro[[:space:]]+[0-9]+[[:space:]]+0$' \
            ${IMAGE_ROOTFS}${sysconfdir}/fstab; then
        bbfatal "read-only-rootfs: no read-only / in ${sysconfdir}/fstab"
    fi

    # Without host keys in the image, oe-core's hook (which runs after this
    # one) switches sshd to sshd_config_readonly and appends
    # SYSCONFDIR=${SYSCONFDIR:-/var/run/ssh} to /etc/default/ssh. Set ours
    # first, so it keeps the persistent directory the openssh bbappend puts
    # the HostKey lines in (OPENSSH_HOST_KEY_DIR_READONLY_CONFIG), and not a
    # tmpfs that would make new host keys at every boot.
    if [ -d ${IMAGE_ROOTFS}${sysconfdir}/ssh ] && [ ! -e ${IMAGE_ROOTFS}${sysconfdir}/ssh/ssh_host_rsa_key ]; then
        install -d ${IMAGE_ROOTFS}${sysconfdir}/default
        echo "SYSCONFDIR=${localstatedir}/lib/ssh" >> ${IMAGE_ROOTFS}${sysconfdir}/default/ssh
    fi
}
ROOTFS_POSTPROCESS_COMMAND += '${@bb.utils.contains("IMAGE_FEATURES", "read-only-rootfs", "webos_read_only_rootfs_hook ", "", d)}'

# Luna-service2 services should be executable only by user and group,
# otherwise it is possible to hijack them with LD_PRELOAD and
# fool the hub daemon to raise own LS2-security permissions.
luna_service2_check_permissions () {
    # Look for exeName in LS2 roles files, extract paths to service binaries
    # Those in ${sbindir} can be ignored as they are protected by the directory's permissions.
    dirs='${IMAGE_ROOTFS}${webos_sysbus_prvrolesdir} ${IMAGE_ROOTFS}${webos_sysbus_pubrolesdir}'
    services=`find $dirs -name '*.json' | \
              xargs grep exeName | \
              sed -n -r 's/^.*"exeName"\s*:\s*"([^"]+)".*$/\1/p' | \
              grep -v ${sbindir} | sort -u`
    for f in $services
    do
        # js is a special service
        if [ "$f" = 'js' ] ; then
            continue
        fi
        # luna-send-pub and ls-monitor-pub should be executable by everybody
        if [ "$f" = '${bindir}/luna-send-pub' -o "$f" = '${bindir}/ls-monitor-pub' ] ; then
            continue
        fi

        # Check file permissions of the file. We want that the file isn't
        # executable or writable by others:
        # -rwxr-x--- (0750)
        if ! perms=`stat -L -c %a ${IMAGE_ROOTFS}$f` 2>/dev/null ; then
            bbwarn "QA Issue: Unable to check the binary $f mentioned in LS2 role files"
            continue
        fi
        # Get the "other" part of octal permissions, and show warning if it's more than readable
        world_bits=`echo $perms | cut -c 3-`
        if [ $world_bits != 0 -a $world_bits != 4 ]; then
            bbwarn "QA Issue: LS2 service $f is writable or executable for the whole world"
        fi
    done
}
# Since many components restrict permissions only for the real hardware,
# the permissions of luna services should be checked only for the relevant target.
ROOTFS_POSTPROCESS_COMMAND += '${@oe.utils.conditional("WEBOS_TARGET_MACHINE_IMPL", "hardware", "luna_service2_check_permissions ; ", "", d)}'

inherit core-image
inherit webos_machine_impl_dep
inherit webos_filesystem_paths
