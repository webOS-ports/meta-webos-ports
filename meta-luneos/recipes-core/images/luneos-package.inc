DESCRIPTION = ""
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10"

INHIBIT_DEFAULT_DEPS = "1"
DEPENDS = "zip-native coreutils-native"
PACKAGE_ARCH = "${MACHINE_ARCH}"

IMAGE_BASENAME = "luneos"
IMAGE_NAME = "${IMAGE_BASENAME}-image"

ZIP_BASENAME = "${IMAGE_BASENAME}-package-${MACHINE}"
ZIP_NAME = "${ZIP_BASENAME}${IMAGE_VERSION_SUFFIX}"

FILESEXTRAPATHS:prepend := "${THISDIR}/luneos-package:"

inherit webos_ports_repo kernel-artifact-names deploy nopackages

# Offset at which lk2nd expects the real Android boot image; it is padded to
# exactly this so lk2nd does not read into the image it hands control to. The
# msm8953-mainline fork (tissot, rosy, mido) uses 1 MiB; upstream lk2nd on
# msm8916-mainline uses 512 KiB, so those machines override it.
LK2ND_BOOT_IMAGE_OFFSET ?= "1M"

PV = "1.0.3+git"
SRCREV = "d5a78e050dd43f62d70c8bf254cbaa2eba880c5a"

WEBOS_REPO_NAME = "android-update-package"
SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"

do_deploy() {
    IMG="${DEPLOY_DIR_IMAGE}/${IMAGE_NAME}-${MACHINE}${IMAGE_NAME_SUFFIX}.tar.gz"
    FASTBOOT="${DEPLOY_DIR_IMAGE}/${KERNEL_IMAGETYPE}.fastboot"
    LK2ND="${DEPLOY_DIR_IMAGE}/lk2nd-${MACHINE}.img"
    if [ ! -e $IMG ] ; then
        bbfatal "Required base image is not available as tar.gz image! $IMG doesn't exist."
    fi
    if [ ! -e $FASTBOOT ] ; then
        bbfatal "Required kernel image is not available as zImage fastboot image! $FASTBOOT doesn't exist."
    fi
    if [ -e $LK2ND ] ; then
        bbnote "Found lk2nd bootloader image, packing fastboot image and lk2nd together."

        cp $LK2ND ${WORKDIR}/lk2nd-${MACHINE}.img.tmp
        truncate -s ${LK2ND_BOOT_IMAGE_OFFSET} ${WORKDIR}/lk2nd-${MACHINE}.img.tmp
        cat ${WORKDIR}/lk2nd-${MACHINE}.img.tmp $FASTBOOT > ${WORKDIR}/${KERNEL_IMAGETYPE}.fastboot-lk2nd
        
        FASTBOOT=${WORKDIR}/${KERNEL_IMAGETYPE}.fastboot-lk2nd
    fi

    rm -rf ${WORKDIR}/build
    mkdir -p ${WORKDIR}/build
    ln -sf $IMG ${WORKDIR}/build/webos-rootfs.tar.gz
    ln -sf $FASTBOOT ${WORKDIR}/build/boot.img

    cp -r ${S}/* ${WORKDIR}/build
    chmod +x ${WORKDIR}/build/webos_deploy.sh

    cp ${DEPLOY_DIR_IMAGE}/busybox-static ${WORKDIR}/build/

    # The space the unpacked rootfs takes on /data, in KiB: every regular file
    # rounded up to 4 KiB blocks, plus a block per directory. webos_deploy.sh
    # uses it to decide whether the old rootfs can stay while the new one is
    # unpacked, has to go first, or whether the new one does not fit at all.
    # Not a pipe, so that a tar failure fails the task.
    tar -tvz --numeric-owner -f $IMG > ${WORKDIR}/rootfs-listing.txt
    awk '/^-/ { kb += int(($3 + 4095) / 4096) * 4 } /^d/ { kb += 4 } END { print kb }' \
        ${WORKDIR}/rootfs-listing.txt > ${WORKDIR}/build/webos-rootfs.size

    sed -i -e s:\#\#\#BOOT_PARTITION\#\#\#:${ANDROID_BOARD_BOOTIMAGE_PARTITION}:g \
        ${WORKDIR}/build/META-INF/com/google/android/updater-script

    (cd ${WORKDIR}/build ; zip -r ${DEPLOYDIR}/${ZIP_NAME}.zip *)
}

do_deploy[sstate-outputdirs] = "${DEPLOY_DIR_IMAGE}"
do_deploy[depends] += "${IMAGE_NAME}:do_image_complete virtual/kernel:do_deploy busybox-static:do_deploy"

addtask deploy after do_install before do_package
