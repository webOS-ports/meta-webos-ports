# Copyright (c) 2012-2013 LG Electronics, Inc.

SECTION = "webos/libs"
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10"

DEPENDS = "jemalloc db8 boost curl libpalmsocket libsandbox pmloglib icu json-c glib-2.0 luna-service2"

PV = "2.0.0-99+git"
PR = "r1"
# herrie/eas tip: the single consolidated EAS branch (all mail/PIM/GAL/send/delete/
# move/attachment/meeting fixes). c3a2ed9 (webOS-OSE merge) is 14 commits behind it
# and stubs those features. Build from the feature branch until it is merged to
# webOS-ports/webOS-OSE, at which point SRCREV moves to that merge and the branch
# override below is dropped.
WEBOS_GIT_PARAM_BRANCH = "herrie/eas"
SRCREV = "c1f8010a497a852814bc8403d1508134fa01cf96"

FILESEXTRAPATHS:prepend := "${THISDIR}/mojomail:"

inherit webos_ports_ose_repo
inherit webos_cmake
inherit pkgconfig

WEBOS_REPO_NAME = "mojomail"
SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"
