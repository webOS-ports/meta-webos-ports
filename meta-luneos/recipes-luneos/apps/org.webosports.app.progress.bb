SUMMARY = "Shared notification-list progress dashboard for webOS Ports"
DESCRIPTION = "One entry in the notification list that shows how far a \
background job - a download, an install - has got, driven by a JSON state file \
the job keeps current. Generic: one installed app serves every job (the \
Widevine CDM installer is the first user). The UI is \
LuneOS.Components.ProgressDashboard; this app is the floating-window host the \
card shell docks into the notification list."
HOMEPAGE = "https://github.com/webOS-ports/org.webosports.app.progress"
SECTION = "webos/apps"
LICENSE = "GPL-3.0-only"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/GPL-3.0-only;md5=c79ff39f19dfec6d293b95dea7b07891"
PV = "1.0.0+git"

SRCREV = "1e58ade611c449a658ee97c3c856f16a6b0fa79a"

# The dashboard UI is LuneOS.Components.ProgressDashboard, from luneos-components.
RDEPENDS:${PN} = "luneos-components"

inherit webos_ports_repo
inherit cmake webos_cmake webos_application webos_filesystem_paths

SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"

FILES:${PN} += " \
    ${webos_applicationsdir}/org.webosports.app.progress \
"
