SUMMARY = "Enyo 2 Contacts App for LuneOS"
SECTION = "webos/apps"
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10"

inherit webos_ports_repo
inherit allarch
inherit webos_enyodev_application
inherit webos_filesystem_paths
inherit webos_application
inherit webos_app

PV = "0.0.1+git"
# Temporary override: build the contacts list-fill + GAL auto-search fix from its
# WIP branch. Revert to webOS-ports/master once the PR is merged and move SRCREV
# to the merge commit.
WEBOS_GIT_PARAM_BRANCH = "herrie/contacts-gal-autosearch-list-fill"
SRCREV = "7032d3f5320e446da2133149310253b2699cc3d4"

# For compatibility reasons we have to name the app internally as the old palm contacts
# app. Maybe possible to switch that later.
WEBOS_APPLICATION_NAME = "com.palm.app.contacts"

SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"

# Workaround for network access issue during do_compile task
# unfortunately enyo-dev fetches the dependencies during the do_compile
# instead of proper OE dependencies fetched during do_fetch
do_compile[network] = "1"
