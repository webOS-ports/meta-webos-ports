DESCRIPTION = ""
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10"

INHIBIT_DEFAULT_DEPS = "1"
DEPENDS = "zip-native unzip-native coreutils-native openssl-native cpio-native"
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

# A LineageOS recovery of a user build refuses an unsigned package, with no way
# to confirm it. So the package is signed, and the machine's initramfs adds
# luneos-recovery.x509.pem to the recovery's otacerts.zip (see meta-brax's
# initramfs-scripts-halium). The private key is in luneos-secrets; this is its path.
RECOVERY_PACKAGE_SIGNING_KEY ??= ""

# The Android system image the initramfs mounts. A machine whose rootfs carries it
# (VIRTUAL-RUNTIME_android-system-image names a recipe) needs nothing here. A
# machine that sets that variable empty - the GSI is not in the rootfs, as on q25 -
# gets the pinned GSI next to rootfs.img as android-rootfs.img, the halium
# "file_layout" name halium-boot.sh looks for. Without it the container has no
# /android/system and the phone boots to nothing.
RECOVERY_IMAGE_ANDROID_ROOTFS ?= "${@'halium-gsi-${MACHINE}.img' if d.getVar('VIRTUAL-RUNTIME_android-system-image') == '' else ''}"

# The recovery's unzip holds a whole entry in memory, so userdata goes into the
# zip in pieces of this many MiB. The installer writes them back to back.
RECOVERY_PACKAGE_PART_MIB ?= "256"

# Needed to detect if the certificate is present
INITRAMFS_NAME = "initramfs-android-image-${MACHINE}.cpio.gz"

# safe default values
FASTBOOT_VBMETA_IMAGE ?= "vbmeta-disabled.img"
FASTBOOT_VBMETA_PARTITION ?= ""
FASTBOOT_BOOT_IMAGE ?= "${KERNEL_IMAGETYPE}.fastboot"
FASTBOOT_DEBUG_BOOT_IMAGE ?= ""
FASTBOOT_INIT_BOOT_IMAGE ?= ""
RECOVERY_PACKAGE_DEVICE ?= "${MACHINE}"
RECOVERY_UPDATE_BINARY_SHELL ?= "/sbin/sh"

PV = "1.0.3+git"
SRCREV = "88ffdeb625e02513943d1f3f0d115ca629a264c6"

WEBOS_REPO_NAME = "android-update-package"
WEBOS_GIT_PARAM_BRANCH = "tofe/script-based-targz"
SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE} \
    file://sign-recovery-zip.py \
"

do_deploy() {
    rm -rf ${WORKDIR}/build
    mkdir -p ${WORKDIR}/build

    #### boot/fastboot image
    FASTBOOT="${DEPLOY_DIR_IMAGE}/${FASTBOOT_BOOT_IMAGE}"
    LK2ND="${DEPLOY_DIR_IMAGE}/lk2nd-${MACHINE}.img"
    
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

    ln -sf $FASTBOOT ${WORKDIR}/build/boot.img
    ####

    #### rootfs image. tar.gz image is mandatory, plain fs needed for ostree support
    IMG="${DEPLOY_DIR_IMAGE}/${IMAGE_NAME}-${MACHINE}${IMAGE_NAME_SUFFIX}.tar.gz"
    if [ -e "$IMG" ] ; then
      ln -sf "$IMG" ${WORKDIR}/build/webos-rootfs.tar.gz
    else
      bbfatal "Required base image is not available as tar.gz archive! $IMG doesn't exist."
    fi
    ####

    #### (optional) halium GSI image
    if [ -n "${RECOVERY_IMAGE_ANDROID_ROOTFS}" ] ; then
        ANDROID_IMG="${DEPLOY_DIR_IMAGE}/${RECOVERY_IMAGE_ANDROID_ROOTFS}"
        if [ ! -e "$ANDROID_IMG" ] ; then
            bbfatal "No Android system image at $ANDROID_IMG"
        fi
        ln -sf "$ANDROID_IMG" ${WORKDIR}/build/android-rootfs.img
    fi
    ####

    #### (optional) init_boot image
    if [ -n "${FASTBOOT_INIT_BOOT_IMAGE}" ] ; then
        [ -e "${DEPLOY_DIR_IMAGE}/${FASTBOOT_INIT_BOOT_IMAGE}" ] || \
            bbfatal "init_boot image ${DEPLOY_DIR_IMAGE}/${FASTBOOT_INIT_BOOT_IMAGE} doesn't exist."
        ln -sf "${DEPLOY_DIR_IMAGE}/${FASTBOOT_INIT_BOOT_IMAGE}" ${WORKDIR}/build/init_boot.img
    fi
    ####

    #### (optional) vbmeta image
    
    # The installer writes vbmeta as it is, without fastboot's --disable-verity
    # --disable-verification, so the flags have to be 3 in the image itself.
    if [ -n "${FASTBOOT_VBMETA_PARTITION}" ] ; then
        [ "${FASTBOOT_VBMETA_PARTITION}" = "vbmeta" ] || bbfatal "The installer only writes a partition named vbmeta."
        VBMETA="${DEPLOY_DIR_IMAGE}/${FASTBOOT_VBMETA_IMAGE}"
        [ -e "$VBMETA" ] || VBMETA=""
        python3 - ${WORKDIR}/build/vbmeta.img $VBMETA <<'PYEOF'
import struct, sys
if len(sys.argv) > 2:
    image = bytearray(open(sys.argv[2], 'rb').read())
    if image[:4] != b'AVB0':
        sys.exit('not a vbmeta image: ' + sys.argv[2])
else:
    fmt = '>4sIIQQI10QQII48s80x'
    image = bytearray(struct.pack(fmt, b'AVB0', 1, 0, 0, 0, 0,
                                  0, 0, 0, 0, 0, 0, 0, 0, 0, 0,
                                  0, 0, 0, b'avbtool 1.2.0').ljust(4096, b'\0'))
# AvbVBMetaImageHeader.flags: HASHTREE_DISABLED | VERIFICATION_DISABLED
struct.pack_into('>I', image, 120, 3)
open(sys.argv[1], 'wb').write(image)
PYEOF
    fi
    ####

    #### stage the whole repo for zip inclusion
    cp -r ${S}/* ${WORKDIR}/build
    ####

    #### busybox, always useful to have
    cp ${DEPLOY_DIR_IMAGE}/busybox-static ${WORKDIR}/build/
    ####

    #### machine specifics, included by the installer script
    MACHINE_SETUP_FILE="${WORKDIR}/build/machine-setup.inc"
    echo "# device specific variables for $MACHINE" > "$MACHINE_SETUP_FILE"
    echo "DEVICE=${RECOVERY_PACKAGE_DEVICE}" >> "$MACHINE_SETUP_FILE"
    echo "PART_MIB=${RECOVERY_PACKAGE_PART_MIB}" >> "$MACHINE_SETUP_FILE"
    if [ -n "${ANDROID_BOARD_BOOTIMAGE_PARTITION}" ] ; then
      echo "BOOT_PARTITION=${ANDROID_BOARD_BOOTIMAGE_PARTITION}" >> "$MACHINE_SETUP_FILE"
    fi
    ####

    #### configure shell used by the script. /sbin/sh isn't necessarily available in all recovery shells
    sed -i -e s:\#\#\#STARTUP_SCRIPT\#\#\#:${RECOVERY_UPDATE_BINARY_SHELL}:g \
            ${WORKDIR}/build/META-INF/com/google/android/update-binary
    ####

    # "<sha256> <size> <parts> <name>", which the installer checks each partition
    # against. The sum is of the whole image, as it ends up on the partition.
    (cd ${WORKDIR}/build
     # for rootfs, what we want is the ungzipped size, as a good estimation of space needs
     echo "$(sha256sum $IMG | cut -d' ' -f1) $(gzip -ql webos-rootfs.tar.gz | awk '{ print $2 }') 0 webos-rootfs" > SHA256SUMS
     for image in *.img ; do
         [ -e "$image" ] || continue
         echo "$(sha256sum $image | cut -d' ' -f1) $(stat -L -c %s $image) 0 $image"
     done >> SHA256SUMS)
    ####

    #### create recovery's zip !
    (cd ${WORKDIR}/build ; zip -r ${DEPLOYDIR}/${ZIP_NAME}.zip *)
    ####

    #### if a certificate was included in initramfs image, use it to sign recovery's zip
    rm -rf ${WORKDIR}/luneos-recovery.x509.pem ${WORKDIR}/system
    gunzip -c ${DEPLOY_DIR_IMAGE}/${INITRAMFS_NAME} | cpio -id -D ${WORKDIR} system/etc/security/otacerts.zip
    if unzip "${WORKDIR}/system/etc/security/otacerts.zip" "luneos-recovery.x509.pem" -d ${WORKDIR} > /dev/null ; then
      bbnote "Found luneos-recovery.x509.pem in initramfs, signing recovery package."
      if [ -n "${RECOVERY_PACKAGE_SIGNING_KEY}" ] ; then
        python3 ${UNPACKDIR}/sign-recovery-zip.py "${RECOVERY_PACKAGE_SIGNING_KEY}" \
            ${WORKDIR}/luneos-recovery.x509.pem ${DEPLOYDIR}/${ZIP_NAME}.zip
      else
        bbfatal "RECOVERY_PACKAGE_SIGNING_KEY is not set (luneos-secrets)"
      fi
    else
      bbnote "No luneos-recovery.x509.pem, leave recovery package unsigned."
    fi
    ####
}

do_deploy[sstate-outputdirs] = "${DEPLOY_DIR_IMAGE}"
do_deploy[depends] += "${IMAGE_NAME}:do_image_complete virtual/kernel:do_deploy initramfs-android-image:do_image_complete busybox-static:do_deploy"

addtask deploy after do_install before do_package
