DESCRIPTION = "LuneOS image"
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10"

IMAGE_FEATURES += "${LUNEOS_IMAGE_DEFAULT_FEATURES}"

# Read-only rootfs on Halium devices: the Halium initramfs binds /var and /home
# from the data partition, keeps the machine ID and the staged kernel modules
# there, and the image's own writers have moved to /var, /home or /run (see the
# read-only-rootfs notes in the LuneOS OTA plan). The feature sets / to "ro" in
# fstab (webos_read_only_rootfs_hook), leaves /etc/machine-id empty for the
# initramfs to bind over, and puts the ssh host keys in /var/lib/ssh.
#
# luneos-dev-image too, so the images built and tested every day are the ones
# that ship: opkg and on-device edits need "mount -o remount,rw /" first. Not
# other machines, apart from the emulator below: without the Halium initramfs
# nothing makes /var or /home writable.
IMAGE_FEATURES:append:halium = " read-only-rootfs"
# The emulator: its disk has a luneos-data partition (luneos-image.wks) and its
# initramfs (initramfs-scripts-simple) does the same from there.
IMAGE_FEATURES:append:qemux86-64 = " read-only-rootfs"
# The PineTab2: its disk has a luneos-data partition (meta-pine64-luneos's
# wks) and it boots initramfs-scripts-simple.
IMAGE_FEATURES:append:pinetab2 = " read-only-rootfs"
# The PinePhone Pro, the same way.
IMAGE_FEATURES:append:pinephonepro = " read-only-rootfs"

inherit luneos_image

WKS_FILE ?= "luneos-image.wks"

# During build the pulse-access group is not available to wam, therefore add it here in the end of the image

inherit extrausers
EXTRA_USERS_PARAMS = " \
    usermod -a -G pulse-access wam; \
"
