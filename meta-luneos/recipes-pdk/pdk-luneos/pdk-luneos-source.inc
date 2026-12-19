# The one pdk-luneos commit that pdk-luneos, pdk-tools, pdk-installer and
# classic-installer are all built from.
#
# Plain git fetch rather than meta-luneos's webos_ports_repo class, so this layer
# parses standalone without meta-webos-ports present.
PDK_GIT_REPO ?= "git://github.com/webOS-ports/pdk-luneos.git"
PDK_GIT_BRANCH ?= "main"
SRC_URI = "${PDK_GIT_REPO};protocol=https;branch=${PDK_GIT_BRANCH}"
SRCREV = "887bc9b707667289262b1a2f8353ea2b331809d2"
