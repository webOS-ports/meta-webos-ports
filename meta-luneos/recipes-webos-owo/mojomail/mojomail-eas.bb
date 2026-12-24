require mojomail.inc

SUMMARY = "Exchange ActiveSync (EAS) sync transport for Open webOS"

DEPENDS += "mojomail-common libxml2 openssl"

inherit webos_filesystem_paths
inherit webos_system_bus

S = "${UNPACKDIR}/${BB_GIT_DEFAULT_DESTSUFFIX}/eas"

FILES:${PN} += "${webos_accttemplatesdir}"
