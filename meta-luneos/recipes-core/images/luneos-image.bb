require luneos-image.inc

# Read-only rootfs on Halium devices: the Halium initramfs binds /var and /home
# from the data partition, keeps the machine ID and the staged kernel modules
# there, and the image's own writers have moved to /var, /home or /run (see the
# read-only-rootfs notes in the LuneOS OTA plan). The feature sets / to "ro" in
# fstab (webos_read_only_rootfs_hook), leaves /etc/machine-id empty for the
# initramfs to bind over, and puts the ssh host keys in /var/lib/ssh.
#
# Not luneos-dev-image: that one touches /.writable_image to stay writable, for
# opkg and on-device work. Not other machines: without the Halium initramfs
# nothing makes /var or /home writable.
IMAGE_FEATURES:append:halium = " read-only-rootfs"
