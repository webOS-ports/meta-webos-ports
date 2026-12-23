require mojomail.inc

SUMMARY = "Exchange ActiveSync (EAS) sync transport for Open webOS"

DEPENDS += "mojomail-common libxml2 openssl"

# EAS lives on a feature branch until it is merged to webOS-OSE.
WEBOS_GIT_PARAM_BRANCH = "herrie/eas"
SRCREV = "67c972c0f164636882139e973c3c738cdc5ad146"

inherit webos_filesystem_paths
inherit webos_system_bus

S = "${UNPACKDIR}/${BB_GIT_DEFAULT_DESTSUFFIX}/eas"

FILES:${PN} += "${webos_accttemplatesdir}"
