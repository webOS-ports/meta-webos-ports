# Use gallium for rendering 
PACKAGECONFIG:append:class-target = " gallium"
# Use gallium and llvmpipe for rendering in qemu
PACKAGECONFIG:append:class-target:qemuall = " gallium-llvm"

# The emulator runs on virtual GPUs: VMSVGA/vmwgfx under VirtualBox and VMware
# (gallium "svga"), virtio-gpu under qemu (gallium "virgl"). oe-core's mesa
# pulled both in implicitly on x86-64 once gallium-llvm was set, but
# meta-mainline's mesa 26.x requires them to be requested explicitly, so they
# have to be listed here or the emulator ends up with freedreno/lima/llvmpipe
# only and surface-manager crashes on a failed EGL init.
PACKAGECONFIG:append:class-target:qemuall = " svga virtio"

PACKAGECONFIG:append:class-target = " gbm"

# Every GPU driver a LuneOS machine needs, on every machine:
#
#   freedreno  Adreno (tissot, mido, rosy, a3-2015, hammerhead, ...)
#   etnaviv    Vivante (Mecha Comet, i.MX8M Plus)
#   lima       Mali-400/450 (PinePhone)
#   panfrost   Mali Midgard/Bifrost/Valhall (PinePhone Pro, PineTab2, Comet i.MX95)
#   libclc     the OpenCL C library panfrost needs
#
# All machines on one tune share their target packages, webruntime included,
# but only while mesa's task hashes agree, and bitbake hashes PACKAGECONFIG as
# a string: a driver more or less, a different order or the same driver twice
# all give a different mesa and so a separate webruntime. One list in one place
# keeps it identical; a machine layer must not add drivers of its own.
# meta-rockchip's mesa.bbappend would add panfrost and libclc a second time on
# the Rockchip machines, so it is masked (meta-luneui/conf/layer.conf) and its
# one other line, the rk3588s firmware, is carried below.
PACKAGECONFIG:append = " freedreno etnaviv lima panfrost libclc"
GALLIUMDRIVERS:append = ",freedreno"
RRECOMMENDS:mesa-megadriver:append:rk3588s = " linux-firmware-mali-csffw-arch108"

# mesa-native has to build the CLC compiler itself (libclc sets -Dmesa-clc=enabled
# there), and mesa refuses that with "Feature llvm cannot be disabled: CLC requires
# LLVM" unless -Dllvm=enabled, which only PACKAGECONFIG[gallium-llvm] sets.
#
# Keep it class-native: the target build uses -Dmesa-clc=system and just consumes
# the mesa-clc that mesa-native installs, so it does not need llvm itself. Adding
# gallium-llvm unconditionally instead would make libgallium depend on llvm at
# runtime and pull LLVM into every device image.
PACKAGECONFIG:append:class-native = " gallium-llvm"

FILESEXTRAPATHS:prepend := "${THISDIR}/${PN}:"

SRC_URI += " \
           file://0001-gallivm-check-ExecutionEngine-create-for-NULL-before-.patch \
           file://0002-gallivm-handle-a-failed-execution-engine-instead-of-a.patch \
           file://0003-egl-dri2-do-not-strdup-a-NULL-device_name-when-binding-a-wayland-display.patch \
           file://0004-freedreno-add-Adreno-418.patch \
"

EXTRA_OEMESON:append:class-target = " -Dlegacy-wayland=bind-wayland-display"
