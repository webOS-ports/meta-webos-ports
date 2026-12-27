SUMMARY = "Messaging app written from scratch for webOS ports"
SECTION = "webos/apps"
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10"

PE = "3"
PV = "0.0.1-2+git"
# Temporary override: Teams rooms-ordering (lastMessageTimestamp + backfill),
# webOS-ports/org.webosports.messaging PR for herrie/threader-channel-time-max
# (adds, on top of herrie/teams-room-order, taking the max when carrying a
# channel's time to its imchannel). Drop the branch override and move SRCREV to
# the merge commit once merged.
WEBOS_GIT_PARAM_BRANCH = "herrie/threader-channel-time-max"
SRCREV = "8c91596d86aba7b63cf8f32dda6ab2845ec0e2b0"

inherit webos_ports_repo
inherit webos_filesystem_paths
inherit webos_enyodev_application
inherit webos_app

WEBOS_REPO_NAME = "org.webosports.messaging"
SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"
S = "${UNPACKDIR}/${BB_GIT_DEFAULT_DESTSUFFIX}/app"

# Workaround for network access issue during do_compile task
# unfortunately enyo-dev fetches the dependencies during the do_compile
# instead of proper OE dependencies fetched during do_fetch
do_compile[network] = "1"
