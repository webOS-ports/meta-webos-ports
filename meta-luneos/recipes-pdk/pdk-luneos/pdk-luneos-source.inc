# The one pdk-luneos commit that pdk-luneos, pdk-tools, pdk-installer and
# classic-installer are all built from.
#
# Plain git fetch rather than meta-luneos's webos_ports_repo class, so this layer
# parses standalone without meta-webos-ports present.
PDK_GIT_REPO ?= "git://github.com/webOS-ports/pdk-luneos.git"
# herrie/extras-confirm until https://github.com/webOS-ports/pdk-luneos/pull/7 is merged
PDK_GIT_BRANCH ?= "herrie/extras-confirm"
SRC_URI = "${PDK_GIT_REPO};protocol=https;branch=${PDK_GIT_BRANCH}"
SRCREV = "5a58249870227841ef3b1042f087272277e82764"
