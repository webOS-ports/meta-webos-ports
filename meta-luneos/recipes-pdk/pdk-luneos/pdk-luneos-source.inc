# The one pdk-luneos commit that pdk-luneos, pdk-tools, pdk-installer and
# classic-installer are all built from.
#
# Plain git fetch rather than meta-luneos's webos_ports_repo class, so this layer
# parses standalone without meta-webos-ports present.
PDK_GIT_REPO ?= "git://github.com/webOS-ports/pdk-luneos.git"
# herrie/classic until pdk-luneos's pull request 6 is merged; main after that.
PDK_GIT_BRANCH ?= "herrie/classic"
SRC_URI = "${PDK_GIT_REPO};protocol=https;branch=${PDK_GIT_BRANCH}"
SRCREV = "c970e335a060bcabd5b499f8b963d967e7f3a3cf"
