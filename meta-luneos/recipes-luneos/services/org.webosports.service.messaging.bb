SUMMARY = "webOS Ports Messaging service"
SECTION = "webos/services"
LICENSE = "Apache-2.0"
LIC_FILES_CHKSUM = "file://../COPYING-Apache-2.0;md5=3b83ef96387f14655fc854ddc3c6bd57"

inherit webos_ports_repo
inherit allarch
inherit webos_system_bus
inherit webos_filesystem_paths

PE = "4"
PV = "0.1.0+git"
# Temporary override: Teams rooms-ordering (lastMessageTimestamp + backfill),
# webOS-ports/org.webosports.messaging PR for herrie/threader-channel-time-max
# (adds, on top of herrie/teams-room-order, taking the max when carrying a
# channel's time to its imchannel). Drop the branch override and move SRCREV to
# the merge commit once merged.
WEBOS_GIT_PARAM_BRANCH = "herrie/threader-channel-time-max"
SRCREV = "8c91596d86aba7b63cf8f32dda6ab2845ec0e2b0"

WEBOS_REPO_NAME = "org.webosports.messaging"

SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"
S = "${UNPACKDIR}/${BB_GIT_DEFAULT_DESTSUFFIX}/service"

WEBOS_SYSTEM_BUS_FILES_LOCATION = "${S}/../files/sysbus"
WEBOS_SYSTEM_BUS_SKIP_DO_TASKS = "1"

do_install() {
    # Install service files
    install -d ${D}${webos_servicesdir}/${PN}
    cp -rv ${S}/* ${D}${webos_servicesdir}/${PN}

    install -d ${D}${webos_sysconfdir}/db/kinds
    install -m 0644 ${S}/configuration/db/kinds/* ${D}${webos_sysconfdir}/db/kinds

    install -d ${D}${webos_sysconfdir}/db/permissions
    install -v -m 644 ${S}/configuration/db/permissions/* ${D}${webos_sysconfdir}/db/permissions

    install -d ${D}${webos_sysconfdir}/activities
    cp -rv ${S}/configuration/activities/org.webosports.service.messaging ${D}${webos_sysconfdir}/activities/

    # Registered with the backup service, which calls restoreFinished after a restore only
    # for the services in /etc/palm/backup
    install -d ${D}${webos_sysconfdir}/backup
    install -m 0644 ${S}/configuration/backup/*.json ${D}${webos_sysconfdir}/backup/

    # Install the ACG configuration
    install -d ${D}${webos_sysbus_servicedir}
    install -d ${D}${webos_sysbus_permissionsdir}
    install -d ${D}${webos_sysbus_rolesdir}
    install -d ${D}${webos_sysbus_apipermissionsdir}
    install -d ${D}${webos_sysbus_groupsdir}
    install -v -m 0644 ${WEBOS_SYSTEM_BUS_FILES_LOCATION}/${BPN}.service ${D}${webos_sysbus_servicedir}/${BPN}.service
    install -v -m 0644 ${WEBOS_SYSTEM_BUS_FILES_LOCATION}/${BPN}.perm.json ${D}${webos_sysbus_permissionsdir}/${BPN}.perm.json
    install -v -m 0644 ${WEBOS_SYSTEM_BUS_FILES_LOCATION}/${BPN}.role.json ${D}${webos_sysbus_rolesdir}/${BPN}.role.json
    install -v -m 0644 ${WEBOS_SYSTEM_BUS_FILES_LOCATION}/${BPN}.api.json ${D}${webos_sysbus_apipermissionsdir}/${BPN}.api.json
    install -v -m 0644 ${WEBOS_SYSTEM_BUS_FILES_LOCATION}/${BPN}.groups.json ${D}${webos_sysbus_groupsdir}/${BPN}.groups.json
    
    # Remove things we don't want on the device
    rm -rf ${D}${webos_servicesdir}/${PN}/files
}

FILES:${PN} += "${webos_servicesdir}/${PN}"
