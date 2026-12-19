# Copyright (c) 2026 Herman van Hazendonk

SUMMARY = "The webOS media extensions for legacy apps, on HTML5 media"
DESCRIPTION = "webOS's browser gave legacy apps Media.Event, Media.AudioClass, \
AudioTag/VideoTag.extendElement, a .palm object on media elements and the \
x-palm-connect event, and MojoLoader gave them the mediaextension 1.0 \
library. None of it is in Chromium, so an app that names any of it stops. \
media.js (/usr/palm/frameworks/media, where apps load it from; Mojo's \
mojo-compat.js loads it too) and mediaextension put them back over \
Chromium's own media elements."
SECTION = "webos/frameworks"

LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10"

SRC_URI = " \
    file://media.js \
    file://mediaextension.js \
    file://mediaextension-manifest.json \
"

S = "${UNPACKDIR}"

inherit webos_filesystem_paths
inherit allarch

do_configure[noexec] = "1"
do_compile[noexec] = "1"

do_install() {
    install -d ${D}${webos_frameworksdir}/media
    install -m 0644 ${S}/media.js ${D}${webos_frameworksdir}/media/media.js

    # MojoLoader.require({name: "mediaextension", version: "1.0"}) reads
    # <name>/version/<version>/manifest.json and the files it lists
    install -d ${D}${webos_frameworksdir}/mediaextension/version/1.0/javascript
    install -m 0644 ${S}/mediaextension-manifest.json \
        ${D}${webos_frameworksdir}/mediaextension/version/1.0/manifest.json
    install -m 0644 ${S}/mediaextension.js \
        ${D}${webos_frameworksdir}/mediaextension/version/1.0/javascript/mediaextension.js
}

FILES:${PN} += " \
    ${webos_frameworksdir}/media \
    ${webos_frameworksdir}/mediaextension \
"
