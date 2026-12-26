SUMMARY = "Instant Messaging service"
SECTION = "webos/services"
LICENSE = "GPL-2.0-only"
LIC_FILES_CHKSUM = " \
    file://COPYING;md5=263f341c01743dbd6b06ae75369dbeed \
    file://COPYRIGHT;md5=2ce083d13f0f21e5207b4115c8926450 \
"

# libopus/libogg are for src/OpusEncoder.cpp, the WAV -> Ogg/Opus voice-note encoder. Note that
# CMakeLists.txt neither looks for them nor links them -- only the device build compensates, with a
# hand-written "-lopus -logg" in build.sh -- so the flags have to come from EXTRA_OECMAKE below.
# Worth fixing upstream with a pkg_check_modules(OPUS REQUIRED opus ogg) instead.
#
# GStreamer is for src/VoiceNote.cpp, which decodes the Messaging app's M4A voice recordings before
# they are encoded to Ogg/Opus: CMakeLists.txt requires gstreamer-1.0 and gstreamer-app-1.0 (the
# latter from gstreamer1.0-plugins-base). Its pipeline is built at run time, so the elements it
# names are listed in RDEPENDS below.
DEPENDS = "glib-2.0 db8 pidgin luna-service2 tidy-html5 libopus libogg gstreamer1.0 gstreamer1.0-plugins-base"

PV = "3.0.5+git"
PE = "3"

inherit webos_ports_ose_repo
inherit webos_cmake
inherit pkgconfig
inherit webos_system_bus
# The LS2 .service declares Type=static, so the hub will not launch the transport. Without this
# the unit in files/systemd ships nowhere and nothing starts it at all.
inherit webos_systemd

LUNEOS_SYSTEMD_SERVICE = "imlibpurpleservice.service"

# TEMP build-from-fork pin for the imchannel pagination fix (PR pending on
# webOS-ports/webOS-OSE). Revert to the webOS-OSE SRCREV once the PR merges.
WEBOS_PORTS_GIT_REPO = "git://github.com/Herrie82"
WEBOS_GIT_PARAM_BRANCH = "herrie/imchannel-pagination"
SRCREV = "1ba021232eafd1d7695da5b3e7204cbae6aa506a"

SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"

# See the DEPENDS note: OpusEncoder.cpp includes <opus/opus.h> and <ogg/ogg.h>, but CMakeLists.txt
# adds neither to target_link_libraries, so the link fails on the encoder symbols without this.
#
# CMAKE_CXX_STANDARD_LIBRARIES rather than CMAKE_EXE_LINKER_FLAGS: the latter is emitted ahead of
# the object files, where --as-needed drops both libraries again because nothing has referenced
# them yet. Standard libraries go last, after the objects that need them.
EXTRA_OECMAKE += "-DCMAKE_CXX_STANDARD_LIBRARIES='-lopus -logg'"
# The voice-note pipeline: filesrc ! qtdemux ! aacparse ! avdec_aac ! audioconvert ! audioresample
# ! capsfilter ! appsink.
RDEPENDS:${PN} += " \
    gstreamer1.0-libav \
    gstreamer1.0-plugins-base-app \
    gstreamer1.0-plugins-base-audioconvert \
    gstreamer1.0-plugins-base-audioresample \
    gstreamer1.0-plugins-good-audioparsers \
    gstreamer1.0-plugins-good-isomp4 \
"
RRECOMMENDS:${PN} += " \
    pidgin-sipe \
    purple-discord \
    purple-googlechat \
    synergy-im-irc \
    purple-teams \
    purple-combined \
    purple-presage \
    tdlib-purple \
    funyahoo-plusplus \
    icyque \
    libpurple-plugin-autoaccept \
    libpurple-plugin-buddynote \
    libpurple-plugin-idle \
    libpurple-plugin-joinpart \
    libpurple-plugin-log_reader \
    libpurple-plugin-newline \
    libpurple-plugin-offlinemsg \
    libpurple-plugin-psychic \
    libpurple-plugin-ssl \
    libpurple-plugin-ssl-gnutls \
    libpurple-plugin-statenotify \
    libpurple-protocol-bonjour \
    libpurple-protocol-gg \
    libpurple-protocol-irc \
    libpurple-protocol-novell \
    libpurple-protocol-simple \
    libpurple-protocol-xmpp \
    libpurple-protocol-zephyr \
"

# All seven recipes-support/pidgin plug-ins are enabled. purple-combined provides TWO prpls from one
# shared object -- prpl-hehoe-whatsmeow (WhatsApp) and prpl-gometa (Facebook Messenger) -- because
# they share a Go runtime.
#
# Three of them are heavier or more fragile than the rest, so if an image build breaks these are
# the ones to drop first:
#
#   tdlib-purple     pulls in tdlib, a very large C++ build and the most likely thing to OOM a
#                    constrained builder (its recipe caps PARALLEL_MAKE at 2 for that reason).
#   purple-combined  needs network access in do_compile to fetch Go modules through GOPROXY,
#                    the same way influxdb and etcd do in this layer set.
#   purple-presage   (Signal) a cargo build of about 400 crates, with SQLCipher and ring
#                    compiled through cc-rs. It was left out while the layer set only had rust
#                    1.75; the rust 1.94 of wrynose builds it (see purple-presage_git.bb). It
#                    brings signal-call-media, the engine for com.palm.signal.call.

do_install:append() {
    cp -R --no-dereference --preserve=mode,links -v ${S}/files/etc ${D}
}

CXXFLAGS += "-fpermissive"
