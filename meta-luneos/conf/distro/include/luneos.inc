# Copyright (c) 2012-2014 LG Electronics, Inc.

require conf/distro/include/luneos-preferred-providers.inc
require conf/distro/include/luneos-recipe-blacklist.inc
require conf/distro/include/luneos-preferred-versions.inc
require conf/distro/include/luneos-features.inc
require conf/distro/include/luneos-toolchain.inc
require conf/distro/include/luneos-sdk.inc
require conf/distro/include/luneos-sbom.inc

#
# Form the codename of a release (WEBOS_DISTRO_RELEASE_CODENAME) from a codename
# that represents the major set of features of the platform
# (WEBOS_DISTRO_PLATFORM_CODENAME) and a codename that represents the features
# of the particular DISTRO_VERSION being released (WEBOS_DISTRO_VERSION_CODENAME).
# The two more or less correspond the the major and minor versions of
# DISTRO_VERSION, but allow there to be a name for them ahead of the assignment
# of actual version numbers. It is expected that there will be several version
# codenames with the same platform codename under active development at the same
# time.
#
# It is expected that other distros will override these definitions based on
# their codename schemes.
#

# It is expected that other distros will override these definitions.
WEBOS_PORTS_CODENAME = "ports"
# WEBOS_DISTRO_PLATFORM_CODENAME ?= "${DISTRO}-${WEBOS_PORTS_CODENAME}"
WEBOS_DISTRO_PLATFORM_CODENAME ?= "luneos"
WEBOS_DISTRO_VERSION_CODENAME ?= "Espressino"
WEBOS_DISTRO_RELEASE_CODENAME ?= "${WEBOS_DISTRO_PLATFORM_CODENAME}${@oe.utils.conditional( 'WEBOS_DISTRO_VERSION_CODENAME', '', '', '-${WEBOS_DISTRO_VERSION_CODENAME}', d) }"

# This is the codename for the series of builds that are made from a branch.
# It appears in the image filenames. It is expected that other distros will
# override this based on their codename schemes.
# A "/" would become a directory in every image path: a webos-ports-setup topic
# branch such as herrie/bucket-cache failed do_rootfs writing
# ...rootfs-herrie/bucket-cache-testing-0-38.testdata.json (luneos-ci job
# 18515307790). Other branch names are unchanged.
WEBOS_DISTRO_BUILD_CODENAME ?= "${@(d.getVar('WEBOS_DISTRO_TOPDIR_BRANCH') or '').replace('/', '-')}"

# "devel" builds luna-service2, pmloglib and nyx-modules with their development
# options (for luna-service2: asserts, and validation of replies and of its
# configuration files). A release build turns them off by setting LUNEOS_RELEASE_BUILD = "1" (or
# WEBOS_DISTRO_PRERELEASE = "" directly) in local.conf. Packages are shared by
# every image of a build, so this is per build, not per image.
LUNEOS_RELEASE_BUILD ??= "0"
WEBOS_DISTRO_PRERELEASE ?= "${@'' if d.getVar('LUNEOS_RELEASE_BUILD') == '1' else 'devel'}"

#
# All of the types of official build jobs should override WEBOS_DISTRO_BUILD_ID
# in the following format: "[[<prefix>.]<site>-]<build-number>", where the
# optional <site> identifies the build server site, and the optional <prefix>
# distinguishes the different types of build jobs, for example, verification
# builds. <prefix> is left off for the "official" build and <site> is dropped
# for the authoritative "official" build. <build-number> is expected to be an
# integer. Note that WEBOS_DISTRO_BUILD_CODENAME is never included in
# WEBOS_DISTRO_BUILD_ID.
#
WEBOS_DISTRO_BUILD_ID ?= "unofficial"

# use WEBOS_DISTRO_BUILD_ID.
IMAGE_VERSION_SUFFIX = "${@oe.utils.conditional( 'WEBOS_DISTRO_BUILD_CODENAME', '', '', '-${WEBOS_DISTRO_BUILD_CODENAME}', d) }"
IMAGE_VERSION_SUFFIX .= "${@oe.utils.conditional( 'WEBOS_DISTRO_BUILD_ID', 'unofficial', '-${DATETIME}', '-${WEBOS_DISTRO_BUILD_ID}', d) }"
# Only a name: keep it out of task signatures, as oe-core does with DATETIME.
# The kernel's (and u-boot's) do_deploy names its files with this suffix, so
# with the build ID in the signature every CI pipeline, which sets its own
# WEBOS_DISTRO_BUILD_ID, missed their deploy sstate and recompiled the kernel
# of every machine, and so did every local build against the CI cache.
IMAGE_VERSION_SUFFIX[vardepsexclude] += "WEBOS_DISTRO_BUILD_CODENAME WEBOS_DISTRO_BUILD_ID DATETIME"

# Add WEBOS_DISTRO_RELEASE_CODENAME and WEBOS_DISTRO_BUILD_ID to what's displayed
# as the "build configuration".
BUILDCFG_VARS += "WEBOS_DISTRO_RELEASE_CODENAME WEBOS_DISTRO_BUILD_ID"

# Branch, revision and description of TOPDIR (webos-ports-setup repository)
SETUP_COMMON_DIR = "${TOPDIR}/../common/"
WEBOS_DISTRO_TOPDIR_BRANCH ?= "${@oe.buildcfg.get_metadata_git_branch('${SETUP_COMMON_DIR}').strip()}"
WEBOS_DISTRO_TOPDIR_REVISION ?= "${@oe.buildcfg.get_metadata_git_revision('${SETUP_COMMON_DIR}').strip()}"
# Depends on https://lists.openembedded.org/g/openembedded-core/message/190292 or webos_base.bbclass removed in https://github.com/webOS-ports/meta-webos-ports/commit/20884dd8b7e78cbfa3b5e485bdfca24584c644b3
# WEBOS_DISTRO_TOPDIR_DESCRIBE ?= "${@oe.buildcfg.get_metadata_git_describe('${SETUP_COMMON_DIR}').strip()}"
BUILDCFG_VARS += "WEBOS_DISTRO_TOPDIR_BRANCH WEBOS_DISTRO_TOPDIR_REVISION"

# The webOS platform level LuneOS presents to applications.
#
# Legacy webOS applications commonly branch on deviceInfo's platformVersion /
# platformVersionMajor to pick which of their bundled builds to load, e.g.
#     if (deviceInfo["platformVersionMajor"] < 3) load the Mojo build
# LuneOS's own DISTRO_VERSION is 1.0, which reads to those applications as
# webOS 1.x and sends them to their oldest build - typically one that wants
# frameworks LuneOS does not carry. Report the level we actually implement
# instead; LuneOS is webOS 3.0.5 derived and ships Enyo.
#
# WAM prefers this over DISTRO_VERSION when it is present in /etc/buildinfo.
WEBOS_COMPAT_VERSION ?= "3.0.5"
BUILDCFG_VARS += "WEBOS_COMPAT_VERSION"

# Add build timestamp to what's displayed in build-id.txt for use in pruning script
BUILDCFG_VARS += "DATETIME"

# Add the same variables from BUILDCFG_VARS to /etc/buildinfo as well
IMAGE_BUILDINFO_VARS = "${BUILDCFG_VARS}"

# Override these in webOS based distros to modify DISTRO_EXTRA_R*
WEBOS_DEFAULT_EXTRA_RDEPENDS = ""
WEBOS_DEFAULT_EXTRA_RRECOMMENDS = ""

DISTRO_EXTRA_RDEPENDS += " ${WEBOS_DEFAULT_EXTRA_RDEPENDS}"
DISTRO_EXTRA_RRECOMMENDS += " ${WEBOS_DEFAULT_EXTRA_RRECOMMENDS}"

# The boot-time hardware state dump, on every machine.
#
# It used to be opted into per machine, by the three Pine64 boards and the Mecha
# Comet, which meant each new device had to remember. Nothing in it is
# board-specific - it is generic sysfs (dwc3/UDC/gadget, Type-C and tcpm, extcon,
# power supplies, DRM, regdb) and just as useful on a Halium device as a mainline
# one, so the sensible default is everywhere.
#
# A recommendation rather than a dependency, so an image that does not want it
# can drop it with BAD_RECOMMENDATIONS.
#
# Two things were fixed in the script before switching it on fleet-wide, both of
# which would have hurt Halium devices specifically: it enabled dwc3 dynamic
# debug unconditionally and never turned it off (now behind
# LUNEOS_DIAG_DWC3_DEBUG=1), and the udev-triggered event dump appended without
# limit, which on an Android kernel means growth for as long as a cable is in,
# because power_supply "change" fires every few seconds while charging (now
# capped at LUNEOS_DIAG_MAX_BYTES).
DISTRO_EXTRA_RRECOMMENDS += " luneos-diag"

DISTRO_EXTRA_RDEPENDS:append:qemuall = " kernel-module-vboxvideo kernel-module-vboxguest kernel-module-uvesafb kernel-module-virtio-gpu"
# Our video.cfg asks for CONFIG_DRM_VMWGFX=m, but on the 64bit BSPs
# yocto-kernel-cache's features/drm-bochs/drm-bochs-64.cfg is merged after it and
# forces CONFIG_DRM_VMWGFX=y, so there is no kernel-module-vmwgfx package there.
# 32bit qemux86 does not pull in that fragment and still builds it as a module.
DISTRO_EXTRA_RDEPENDS:append:qemux86 = " kernel-module-vmwgfx"

MACHINE_ESSENTIAL_EXTRA_RDEPENDS:remove:qemuall = "v86d"

KERNEL_MODULE_AUTOLOAD:append:qemux86 = " vmwgfx vboxguest vboxsf"
KERNEL_MODULE_PROBECONF:append:qemux86 = " vmwgfx"
# vmwgfx is built into the kernel on qemux86-64, so it needs no autoloading
KERNEL_MODULE_AUTOLOAD:append:qemux86-64 = " vboxguest vboxsf"
KERNEL_MODULE_PROBECONF:append:qemux86-64 = " vmwgfx"

# Prevent vboxvideo from loading, it conflicts with vmwgfx
KERNEL_MODULE_PROBECONF:append:qemux86 = " vboxvideo"
KERNEL_MODULE_PROBECONF:append:qemux86-64 = " vboxvideo"
module_conf_vboxvideo:qemux86 = "blacklist vboxvideo"
module_conf_vboxvideo:qemux86-64 = "blacklist vboxvideo"

# The emulator boots through the mainline initramfs (initramfs-scripts-simple,
# bundled into the kernel, which syslinux then loads), so that the rootfs can
# be read-only with /var and /home on the luneos-data partition
# (luneos-image.wks). The kernel has its disk and ext4 drivers built in.
INITRAMFS_IMAGE:qemux86-64 = "initramfs-simple-image"
INITRAMFS_IMAGE_BUNDLE:qemux86-64 = "1"
# And that layout, which is LuneOS's own: oe-core's qemux86-64.conf sets
# WKS_FILE ?= "qemux86-directdisk.wks", and as the machine is parsed before the
# image, luneos-image.inc's own ?= never took effect.
WKS_FILE:qemux86-64 = "luneos-image.wks"

USER_CLASSES ?= ""

# Configure Bluetooth service classes we want to support
WEBOS_BLUETOOTH_ENABLED_SERVICE_CLASSES ?= "FTP"

# WEBOS_EXTRA_MACHINEOVERRIDES will appear in OVERRIDES before what's added by
# the machine architecture .inc file, which appears before MACHINE.
# WEBOS_EXTRA_MACHINEOVERRIDES is set in webos_machine_impl_dep.bbclass . Do it
# this way instead of just in the bbclass so that the position in OVERRIDES is
# fixed.
WEBOS_EXTRA_MACHINEOVERRIDES ?= ""
MACHINEOVERRIDES =. "${WEBOS_EXTRA_MACHINEOVERRIDES}"
MACHINEOVERRIDES[vardepsexclude] += "WEBOS_EXTRA_MACHINEOVERRIDES"
OVERRIDES[vardepsexclude] += "WEBOS_EXTRA_MACHINEOVERRIDES"

INHERIT_DISTRO ?= "debian devshell sstate license remove-libtool create-spdx uninative buildstats buildstats-summary image-buildinfo"

# The source tarballs luneos-ci publishes. Weak, so that site.conf or
# local.conf can point elsewhere; SOURCE_MIRROR_URL = "" fetches from upstream
# only.
SOURCE_MIRROR_URL ?= "https://s3.osuosl.org/luneos-sstate/downloads/"
# Release tarballs and other single files come from the mirror first: upstream
# moves and deletes them, and the mirror keeps them. Git repositories come
# from upstream first and from the mirror only when upstream fails. On
# 2026-12-02, from a home line in Europe, one download from the bucket ran at
# about 0.45 MiB/s, while git.yoctoproject.org gave 19 MiB/s and GitHub
# 11 MiB/s, and the linux-yocto mirror tarball alone is 4.2 GB. This used to
# be INHERIT += "own-mirrors", which also tries the mirror first for git.
LUNEOS_MIRROR_FIRST = "https?://.*/.* ftp://.*/.* npm://.*/?.* crate://.*/.* s3://.*/.* gs://.*/.* svn://.*/.* hg://.*/.* p4://.*/.*"
LUNEOS_MIRROR_LAST = "git://.*/.* gitsm://.*/.*"
PREMIRRORS:prepend = "${@' '.join('%s %s' % (p, d.getVar('SOURCE_MIRROR_URL')) for p in d.getVar('LUNEOS_MIRROR_FIRST').split()) if d.getVar('SOURCE_MIRROR_URL') else ''} "
MIRRORS:prepend = "${@' '.join('%s %s' % (p, d.getVar('SOURCE_MIRROR_URL')) for p in d.getVar('LUNEOS_MIRROR_LAST').split()) if d.getVar('SOURCE_MIRROR_URL') else ''} "

WARN_QA:append = " version-going-backwards"
WEBOS_ERROR_QA_AUTOREV ?= "webos-enh-sub-autorev-error"
ERROR_QA:append = " webos-enh-sub-warning webos-enh-sub-error ${WEBOS_ERROR_QA_AUTOREV}"
ERROR_QA:remove = " version-going-backwards"

# Move all default WARN_QA from insane.bbclass to ERROR_QA to prevent silently re-introducing these issues
DEFAULT_WARN_QA = "\
    libdir xorg-driver-abi \
    textrel incompatible-license files-invalid \
    infodir build-deps src-uri-bad symlink-to-sysroot multilib \
    invalid-packageconfig host-user-contaminated uppercase-pn patch-fuzz \
    mime mime-xdg unlisted-pkg-lics unhandled-features-check \
    missing-update-alternatives native-last missing-ptest \
    license-exists license-no-generic license-syntax license-format \
    license-incompatible license-file-missing obsolete-license \
"
# patch-status is by default enabled only for oe-core layer
ERROR_QA:append = " ${DEFAULT_WARN_QA} patch-status"
WARN_QA:remove = "${DEFAULT_WARN_QA}"

# https://bugreports.qt.io/browse/QTBUG-105913
ERROR_QA:remove:layer-qt6-layer = "buildpaths"
WARN_QA:append:layer-qt6-layer = " buildpaths"

# Default WEBOS_TARGET_* values (see webos_cmake.bbclass)
WEBOS_TARGET_CORE_OS ?= "rockhopper"

# The Open webOS distro is packaged into these image types:
IMAGE_FSTYPES ?= "tar.gz"

# Only create a vmdk image when we're building for x86 emulator,
# i.e. when MACHINE is qemux86 or qemux86-64
# If IMAGE_FSTYPES:append:qemux86 = " vmdk" is used, the inherit of
# image-vmdk.bbclass in image.bbclass doesn't happen, because IMAGE_FSTYPES
# overrides are expanded too late.
IMAGE_FSTYPES := "${@ '${IMAGE_FSTYPES} wic.vmdk' if '${MACHINE}'.startswith('qemux86') else '${IMAGE_FSTYPES}' }"

# Give our emulator images some more space so developers have some more room
# for various things they are doing
IMAGE_ROOTFS_EXTRA_SPACE := "${@ '2097152' if '${MACHINE}'.startswith('qemux86') else '${IMAGE_ROOTFS_EXTRA_SPACE}' }"

# "tar.bz2 ext3" is added by qemu.inc, replace tar.bz2 with tar.gz in it
IMAGE_FSTYPES := "${@ ' ${IMAGE_FSTYPES} '.replace(' tar.bz2 ',' tar.gz ') }"

# Redirect console output to keep it from spewing all over the VirtualBox window
# (This is added to qemux86 kernel cmdline by openembedded-core/meta/classes/syslinux.bbclass)
APPEND:append:qemuall = " console=ttyS0"

# The CONNECTIVITY_CHECK_URI's are used to test whether we can succesfully
# fetch from the network (and warn you if not). To disable the test set
# the variable to be empty.
CONNECTIVITY_CHECK_URIS ?= "https://github.com"

# TODO can check on all these host machines.
SANITY_TESTED_DISTROS ?= " \
    ubuntu-22.04 \n \
    ubuntu-23.04 \n \
    ubuntu-23.10 \n \
    ubuntu-24.04 \n \
    ubuntu-26.04 \n \
"

# no interactive resolving, better to fail and report later
PATCHRESOLVE = "noop"

# save statistical info on images
INHERIT += "buildhistory"

# fail on private keys in SRC_URI and on unsigned out-of-tree kernel modules
INHERIT += "luneos_signing_qa"

# enable Hash Equivalence Server
# read https://lwn.net/Articles/804640/ for details
BB_SIGNATURE_HANDLER ?= "OEEquivHash"
BB_HASHSERVE ??= "auto"

# to build stuff with commercial licenses
# LICENSE_FLAGS_ACCEPTED is now used instead of COMMERCIAL_LICENSE, see:
# http://git.openembedded.org/?p=openembedded-core.git&a=commit;h=a66fdbda548fab367cada035c49a32d9bf8ea528
# we are not commercial project, we can whitelist them all
# RPi firmware has some very specific license (synaptics-killswitch) that needs whitelisting as well
LICENSE_FLAGS_ACCEPTED = "commercial synaptics-killswitch"

LICENSE_CREATE_PACKAGE = "1"

require conf/distro/include/defaulttunes.inc

#############################################################################
# Ensure MACHINE_CLASS is in OVERRIDES and is not empty as :: in OVERRIDES
# breaks order of OVERRIDES ie in FILESPATH
#############################################################################
MACHINE_CLASS ?= "${MACHINE}"
MACHINEOVERRIDES .= ":${MACHINE_CLASS}"
MACHINEOVERRIDES[vardepsexclude] = "MACHINE MACHINE_CLASS"
OVERRIDES[vardepsexclude] = "MACHINE MACHINE_CLASS"

inherit android_image_types

# To build lapack(blas) for snowboy
FORTRAN:forcevariable = ",fortran"

# Override 64bit time_t on armv7a, as there are still many cases where things
# like printf("[%5ld.%09ld]", time.tv_sec, time.tv_nsec) is done and provokes crashes
GLIBC_64BIT_TIME_FLAGS:remove:armv7a = "-D_TIME_BITS=64"
INSANE_SKIP:append:armv7a = " 32bit-time"

#############################################################################
# LS2 access control group (ACG) validation, see
# meta-luneos/classes/webos_ls2_conf_validate.bbclass
#
# Components carry client-permissions for services that webOS OSE ships but
# LuneOS does not. The referenced groups therefore do not exist in our images,
# which is harmless (ls-hubd simply grants nothing for them) but makes
# do_validate_ls2_acg complain. List them here so the check stays useful for
# real mistakes. Drop an entry as soon as the providing service is added.
#############################################################################
WEBOS_LS2_CONF_VALIDATE_SKIP_NO_OUTBOUND = " \
    com.webos.service.audiooutput \
    com.webos.service.cec \
    com.webos.service.peripheralmanager \
    com.webos.service.nettools \
    com.webos.booster \
"

WEBOS_LS2_CONF_VALIDATE_SKIP_GROUP = " \
    esim.operation \
    nfc.operation \
    fingerprint.query \
    account.query \
    media.displayControl \
    media.displayInfo \
    session.management \
"

# Groups whose service LuneOS has, but not on every image. The grant is right
# and takes effect where the service is installed; it grants nothing elsewhere.
# This is what is left after every name was checked against its provider, so a
# name that appears here is not a misspelling:
#   camera.operation, .query      com.webos.service.camera (left out where the
#                                 machine has no camera, e.g. mindphone)
#   eink.operation                org.webosports.service.eink (mp01)
#   faceunlock.identify,          luneos-faced (front-facing camera)
#   .operation, .query
#   filemanager-service.operation org.webosports.app.filemanager (no image): the
#                                 fallback of a Documents ipk without its service
#   fingerprint.identify          webos-fingerprint-adapter (MACHINE_FEATURES
#                                 fingerprint), once herrie/identify-group is in
#   fingerprint.lockout           webos-fingerprint-adapter, as above
#   fingerprint.operation         webos-fingerprint-adapter, as above
#   fmradio.operation             org.webosports.service.fmradio (MACHINE_FEATURES
#                                 fm-radio): the Music app's FM radio
#   killswitch.query              org.webosports.service.killswitch
#                                 (MACHINE_FEATURES killswitch)
#   office.operation              org.webosports.service.office (no image yet):
#                                 Documents uses LibreOffice when it is installed
WEBOS_LS2_CONF_VALIDATE_SKIP_GROUP += " \
    camera.operation \
    camera.query \
    eink.operation \
    faceunlock.identify \
    faceunlock.operation \
    faceunlock.query \
    filemanager-service.operation \
    fingerprint.identify \
    fingerprint.lockout \
    fingerprint.operation \
    fmradio.operation \
    killswitch.query \
    office.operation \
"
