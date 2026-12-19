SUMMARY = "Compatibility shims for legacy webOS PDK/SDL applications"
DESCRIPTION = "libpdl.so, the webOS SDL 1.2 extension shim, the GLES1 extension \
shim and the SDL_cinema stub - the Palm-only libraries that the 2010-2012 native \
webOS game catalogue links against, reimplemented against Mesa, SDL2/sdl12-compat \
and current LuneOS services."
HOMEPAGE = "https://github.com/webOS-ports/pdk-luneos"
SECTION = "libs"

LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://LICENSE;md5=89aea4e17d99a7cacdbeed46a0096b10"

PV = "1.0.0+git"

# Pin this to a release commit before shipping. AUTOREV is only appropriate while
# the shims are still moving.
SRCREV = "c970e335a060bcabd5b499f8b963d967e7f3a3cf"

# Plain git fetch rather than meta-luneos's webos_ports_repo class, so this layer
# parses standalone without meta-webos-ports present.
PDK_GIT_REPO ?= "git://github.com/webOS-ports/pdk-luneos.git"
# herrie/classic (pull request 6) until it is merged, as classic-installer is;
# main after that.
SRC_URI = "${PDK_GIT_REPO};protocol=https;branch=herrie/classic"
# These are the Palm-named replacements, so they must be built with the same ABI
# as the applications that load them. That is what the pdk-armel multiconfig is
# for - building this recipe in the main LuneOS build produces hard-float
# libraries that will corrupt every float crossing into them.
COMPATIBLE_MACHINE = "pdk-armel"

DEPENDS = "sdl12-compat libsdl2 virtual/egl virtual/libgles1 virtual/libgles2 \
           curl openssl sqlite3 wayland"

inherit pkgconfig

# B defaults to S, which has the standalone build's Makefile in it; base
# do_configure would run "oe_runmake clean" through it on any reconfigure.
do_configure[noexec] = "1"

# The Makefile in the repository targets a standalone clang cross-build against a
# Debian armel sysroot. Under BitBake the toolchain is already correct, so the
# shims are compiled directly and the Makefile's cross-compilation machinery is
# bypassed entirely.
do_compile() {
    o=${B}/out
    mkdir -p $o/glfwd $o/hwgl
    # libpdl.so: --no-as-needed is load-bearing. The original libpdl pulled in
    # libcurl/libssl/libcrypto/libsqlite3, and other Palm libraries reached those
    # symbols transitively through it. Dropping them breaks 7+ titles at load with
    # "undefined symbol: curl_easy_init". With it: the hybrid app bridge, System V
    # shared memory in /dev/shm, PmLogLib's lock and the 32-bit /proc/meminfo.
    ${CC} ${CFLAGS} ${LDFLAGS} -fPIC -shared -Wl,-soname,libpdl.so \
        -o $o/libpdl.so ${S}/src/libpdl.c ${S}/src/present_geom.c ${S}/src/pmlog_lock.c \
        ${S}/src/pdl_js.c ${S}/src/hybrid_wire.c ${S}/src/sysv_shm.c ${S}/src/meminfo.c \
        -ldl -lpthread -Wl,--no-as-needed -lcurl -lssl -lcrypto -lsqlite3 -Wl,--as-needed
    # The webOS SDL extensions, chained to the renamed sdl12-compat, which is
    # reached only through dlsym(RTLD_NEXT): --no-as-needed keeps it.
    ${CC} ${CFLAGS} ${LDFLAGS} -fPIC -shared -Wl,-soname,libSDL-1.2.so.0 \
        -o $o/libSDL-1.2.so.0 ${S}/src/sdl_webos_shim.c ${S}/src/present_geom.c \
        ${S}/src/palm_glattr.c ${S}/src/accel.c ${S}/src/swframe.c ${S}/src/hugepages.c \
        ${S}/src/sdl_rwops.c ${S}/src/deadhosts.c ${S}/src/card_fullscreen.c \
        -Wl,--no-as-needed -l:libSDL12compat.so.0 -Wl,--as-needed -ldl -pthread
    # GLES1 extension entry points that Mesa only exposes via eglGetProcAddress,
    # the ATC/PVRTC texture decoder (texdecode.c) and the title's own
    # framebuffer, drawn onto the card with present_geom.c's geometry.
    #
    # --no-as-needed on libGLESv1_CM is load-bearing. This shim resolves every
    # symbol it forwards through eglGetProcAddress/dlsym, so it never references
    # a GLESv1 symbol at link time - and OE puts -Wl,--as-needed in LDFLAGS by
    # default, which then drops the library from NEEDED entirely. Applications
    # link libGLES_CM.so expecting core GLES1 to resolve *through* it, so the
    # chain has to be recorded even though this object does not use it:
    #   ./giddy3: symbol lookup error: undefined symbol: glMatrixMode
    ${CC} ${CFLAGS} ${LDFLAGS} -fPIC -shared -Wl,-soname,libGLES_CM.so \
        -o $o/libGLES_CM.so ${S}/src/gles_oes_shim.c ${S}/src/texdecode.c \
        ${S}/src/present_geom.c \
        -Wl,--no-as-needed -lGLESv1_CM -lEGL -Wl,--as-needed -ldl
    # Stub for Palm's media-service video library. NB: CIN_Init returns non-zero
    # for success; see docs/architecture.md.
    ${CC} ${CFLAGS} ${LDFLAGS} -fPIC -shared -Wl,-soname,libSDL_cinema.so \
        -o $o/libSDL_cinema.so ${S}/src/sdl_cinema_stub.c -pthread
    # LD_PRELOAD fault reporter. See PDK_PRELOAD in docs/running.md.
    ${CC} ${CFLAGS} ${LDFLAGS} -fPIC -shared -funwind-tables \
        -o $o/crashcatch.so ${S}/src/crashcatch.c -ldl
    # Preloaded by pdk-run: VFP short vectors in software for CPUs that
    # dropped them (VMLA must round twice, and the square root must not set
    # errno in a signal handler); the frame for GLES 2 titles; one-word
    # fixes to single titles; /proc/self/exe as the title through the loader.
    ${CC} ${CFLAGS} ${LDFLAGS} -fPIC -fvisibility=hidden -ffp-contract=off -fno-math-errno \
        -shared -Wl,-soname,libvfpvec.so -o $o/libvfpvec.so \
        ${S}/src/vfpvec_preload.c ${S}/src/vfpvec.c -lm
    ${CC} ${CFLAGS} ${LDFLAGS} -fPIC -fvisibility=hidden -shared -Wl,-soname,libgles2frame.so \
        -o $o/libgles2frame.so ${S}/src/gles2_frame.c ${S}/src/present_geom.c \
        ${S}/src/texdecode.c ${S}/src/glsl_fixup.c -ldl
    ${CC} ${CFLAGS} ${LDFLAGS} -fPIC -fvisibility=hidden -shared -Wl,-soname,libtitlefix.so \
        -o $o/libtitlefix.so ${S}/src/titlefix.c
    ${CC} ${CFLAGS} ${LDFLAGS} -fPIC -fvisibility=hidden -shared -Wl,-soname,libselfexe.so \
        -o $o/libselfexe.so ${S}/src/selfexe.c -ldl
    # libstdc++'s symbols at Debian armel's versions, for titles that bring
    # their own libstdc++.
    ${CC} ${CFLAGS} ${LDFLAGS} -fPIC -shared -Wl,-soname,libcxxarmel.so \
        -Wl,--version-script=${S}/src/cxxarmel.map -o $o/libcxxarmel.so \
        ${S}/src/cxxarmel.c -lstdc++ -ldl
    # For titles that dlsym GL on a handle of their own: libgles2frame in
    # front of libGLESv2, libGLES_CM as libGLESv1_CM, and libEGL for SDL2.
    # Each is needed in that order though nothing is linked for a symbol.
    ${CC} ${CFLAGS} ${LDFLAGS} -fPIC -shared -Wl,-soname,libGLESv2.so -o $o/glfwd/libGLESv2.so \
        ${S}/src/gl_forward.c -Wl,--no-as-needed $o/libgles2frame.so -lGLESv2 -Wl,--as-needed
    ${CC} ${CFLAGS} ${LDFLAGS} -fPIC -shared -Wl,-soname,libGLESv1_CM.so -o $o/glfwd/libGLESv1_CM.so \
        ${S}/src/gl_forward.c -Wl,--no-as-needed $o/libGLES_CM.so -Wl,--as-needed
    ${CC} ${CFLAGS} ${LDFLAGS} -fPIC -shared -Wl,-soname,libEGL_title.so -o $o/glfwd/libEGL_title.so \
        ${S}/src/egl_forward.c -Wl,--no-as-needed -lEGL -Wl,--as-needed -ldl
    # hwgl: the title's side, which sends its GL to pdk-hwgl (pdk-installer
    # builds that for the device), and stand-ins with the names titles load.
    h=${S}/src/hwgl
    ${CC} ${CFLAGS} ${LDFLAGS} -fPIC -fvisibility=hidden -I$h -I$h/gen -I$h/include \
        -shared -Wl,-soname,libhwgl.so -Wl,-z,defs -Wl,-Bsymbolic-functions -o $o/hwgl/libhwgl.so \
        $h/guest.c $h/compsize.c $h/gen/hwgl_gen_guest.c $h/gen/wayland-android-protocol.c \
        -lwayland-client -ldl -lpthread
    for l in libEGL.so.1 libGLESv1_CM.so.1 libGLESv2.so.2; do
        ${CC} ${CFLAGS} ${LDFLAGS} -fPIC -shared -Wl,-soname,$l -o $o/hwgl/$l $h/standin.c \
            -Wl,--no-as-needed $o/hwgl/libhwgl.so -Wl,--as-needed
    done
}

do_install() {
    o=${B}/out
    install -d ${D}${libdir}/glfwd ${D}${libdir}/hwgl
    for l in libpdl.so libSDL-1.2.so.0 libGLES_CM.so libSDL_cinema.so crashcatch.so \
             libvfpvec.so libgles2frame.so libtitlefix.so libselfexe.so libcxxarmel.so; do
        install -m 0644 $o/$l ${D}${libdir}/
    done
    install -m 0644 $o/glfwd/libGLESv2.so $o/glfwd/libGLESv1_CM.so $o/glfwd/libEGL_title.so \
        ${D}${libdir}/glfwd/
    install -m 0644 $o/hwgl/libhwgl.so $o/hwgl/libEGL.so.1 $o/hwgl/libGLESv1_CM.so.1 \
        $o/hwgl/libGLESv2.so.2 ${D}${libdir}/hwgl/
    ln -sf libEGL.so.1 ${D}${libdir}/hwgl/libEGL.so
    ln -sf libGLESv2.so.2 ${D}${libdir}/hwgl/libGLESv2.so
    # Palm's device carried unversioned .so symlinks and plenty of packages link
    # those names directly - including libPDL.so with a capital PDL. Without them
    # the loader gives up before the application runs.
    ln -sf libSDL-1.2.so.0 ${D}${libdir}/libSDL.so
    ln -sf libSDL-1.2.so.0 ${D}${libdir}/libSDL-1.2.so
    ln -sf libpdl.so       ${D}${libdir}/libPDL.so
}

PACKAGES = "${PN} ${PN}-dbg"

FILES:${PN} = " \
    ${libdir}/libpdl.so \
    ${libdir}/libPDL.so \
    ${libdir}/libSDL-1.2.so.0 \
    ${libdir}/libSDL-1.2.so \
    ${libdir}/libSDL.so \
    ${libdir}/libGLES_CM.so \
    ${libdir}/libSDL_cinema.so \
    ${libdir}/crashcatch.so \
    ${libdir}/libvfpvec.so \
    ${libdir}/libgles2frame.so \
    ${libdir}/libtitlefix.so \
    ${libdir}/libselfexe.so \
    ${libdir}/libcxxarmel.so \
    ${libdir}/glfwd \
    ${libdir}/hwgl \
"

# crashcatch.so ships in the main package, not -dbg. It is a 16KB LD_PRELOAD
# fault reporter and the moment you want it is when a title is crashing on a
# device - which is exactly when the -dbg package will not be installed:
#   ERROR: ld.so: object '/usr/lib/crashcatch.so' from LD_PRELOAD cannot be
#   preloaded (cannot open shared object file): ignored.

RDEPENDS:${PN} = "sdl12-compat"

# Deliberately unversioned .so files in a runtime package - these are replacements
# for libraries that shipped with those exact names, not development symlinks.
INSANE_SKIP:${PN} += "dev-so"

# The shims resolve some symbols lazily through dlopen/eglGetProcAddress rather
# than by linking, which the link-time checks read as under-linkage.
INSANE_SKIP:${PN} += "ldflags"
