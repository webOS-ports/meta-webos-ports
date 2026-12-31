SUMMARY = "Microsoft Teams protocol plug-in for libpurple"
LICENSE = "GPL-3.0-or-later"
LIC_FILES_CHKSUM = "file://LICENSE;md5=30441c91ba0022ea994b5dae832bd063"

require purple-connectors.inc

# EionRobb's master as of 7de325d. It has #99, the opt-in calling framework, TEAMS_CALLING, with its
# PurpleMedia engine, on #85's personal/consumer accounts and the fix PRs #92-#98; #104, which lets
# the Teams Android app see the video of a call we place; #115, which moves a one-to-one chat that
# was first shown as a group chat to its IM (the old 0007); and #118, which sends a work account's
# requests to its tenant's own region (the old 0014). It also shows reactions as emoji, reply quotes
# as a line and history pictures inside their messages, all through Pidgin's conversation window:
# 0002 and 0003 keep those three going to the webOS Messaging app instead. One feature per patch: 0001 is
# the history dedup meant for upstream; 0002-0005 adapt the plug-in to imlibpurpletransport, the
# webOS Messaging app and, through #99's teams_calling_set_*_cb hooks, the webOS Phone app; 0006
# keeps the picture we send in a video call upright as the phone turns (TURN to the media engine,
# teams-media from luneos-synergy-connectors). Upstream's .c files and Makefile have CRLF line
# endings and so do the patches against them: keep the .patch files byte-exact.
SRC_URI += " \
    git://github.com/EionRobb/purple-teams.git;branch=master;protocol=https;name=upstream;destsuffix=purple-teams \
    file://0001-Drop-history-re-delivered-across-logins-behind-TEAMS.patch \
    file://0002-webOS-reactions-and-replies-through-the-transport.patch \
    file://0003-webOS-Show-received-media-inline-and-send-voice-note.patch \
    file://0004-webOS-Always-report-the-account-as-active-and-Availa.patch \
    file://0005-webOS-Ring-and-drive-Teams-calls-from-the-webOS-Phon.patch \
    file://0006-webOS-Keep-the-picture-we-send-upright-as-the-phone-.patch \
    file://0008-webOS-thread-1-1-chats-as-people-and-order-Rooms-by-.patch \
    file://0009-webOS-fetch-work-refresh-token-from-the-LuneOS-token.patch \
    file://0010-webOS-sanitize-CESU-8-emoji-from-Teams-JSON-to-valid.patch \
    file://0011-webOS-show-a-channel-sender-s-name-not-the-raw-orgid.patch \
    file://0012-webOS-don-t-leak-a-Giphy-image-URL-into-the-message-.patch \
    file://0013-webOS-strip-mention-markup-so-its-schema-URL-can-t-l.patch \
    file://0014-Poll-for-messages-on-a-work-account-too.patch \
    file://0015-Do-not-report-a-presence-that-shows-nothing-new.patch \
    file://0016-Renew-the-registrations-alone-every-five-minutes.patch \
    file://0017-webOS-push-presence-for-the-people-talked-to-lately.patch \
    file://0018-Do-not-sign-in-again-when-a-token-is-renewed.patch \
    file://0019-Do-not-log-a-critical-for-a-conversation-not-open.patch \
    file://0020-Fetch-the-friend-list-once-at-sign-in.patch \
    file://0021-Fetch-messages-when-the-server-says-it-left-some-out.patch \
    file://0022-Subscribe-to-presence-again-when-a-token-is-renewed.patch \
    file://0023-Do-not-queue-a-picture-that-is-there-already.patch \
    file://0024-Do-not-free-the-values-of-a-conversation-twice.patch \
    file://0025-Join-a-meeting.patch \
    file://teams-token-bridge.service \
"
PE = "4"
SRCREV_upstream = "7de325d9cb3056d06d796b9f532a7125fd376864"

DEPENDS = "pidgin json-glib glib-2.0 zlib luna-service2"

S = "${UNPACKDIR}/purple-teams"

# TEAMS_WEBOS turns on 0001's dedup of history that Teams re-delivers across logins; the webOS
# Messaging app would otherwise show it twice.
CFLAGS:append = " -DTEAMS_WEBOS"

# libpurple only looks up purple_init_plugin (G_MODULE_EXPORT); keep the rest, including the
# bundled purple2compat http/socket code other plug-ins also carry, out of the dynamic symbol table.
CFLAGS:append = " -fvisibility=hidden"

# The default target builds both variants: libteams.so (commercial) and libteams-personal.so
# (consumer). webOS uses the consumer one; both are installed, as upstream does.
#
# TEAMS_CALLING builds #99's calling framework (teams_calling.c) and, with 0005, the webOS front
# end on its hooks (teams_call_luna.c, teams_call_video.c). With 0025 both plug-ins have it: the
# personal one for 1:1 calls and meetings, the work one for joining a meeting only. The one whose
# account signs in registers com.palm.teams.call; they link luna-service2. Each call's audio and
# video run in teams_media (teams-media_git.bb), which the plug-in spawns from TEAMS_MEDIA_BIN.
#
# TEAMS_PURPLEMEDIA=0 leaves out the in-process engine on libpurple's PurpleMedia (Farstream),
# which upstream's Makefile builds by default: in-process, a stuck camera or a crashing codec would
# take imlibpurpleservice, and every IM account with it, down. teams_media keeps that in its own
# process. pidgin is built with --disable-vv here anyway.
EXTRA_OEMAKE = " \
    CC='${CC}' \
    PKG_CONFIG='${STAGING_BINDIR_NATIVE}/pkg-config' \
    TEAMS_CALLING=1 \
    TEAMS_PURPLEMEDIA=0 \
    TEAMS_MEDIA_BIN=${libexecdir}/teams_media \
"

RDEPENDS:${PN} += "teams-media"

# teams-token-bridge, the daemon 0009 asks for a managed work account's sign-in token
# (127.0.0.1:8732/mint). It is in its own package and nothing pulls it in: it is of use only where
# the Waydroid work profile holds the Microsoft Auth Broker and the EAS bridge's keys are
# provisioned (luneos-synergy-mail, /etc/eas-token-bridge), which it reads too. Without it the
# plug-in signs in with its stored credential.
inherit systemd
PACKAGES =+ "${PN}-token-bridge"
SUMMARY:${PN}-token-bridge = "Sign-in tokens for a managed Teams work account, from the Waydroid broker"
FILES:${PN}-token-bridge = "${libexecdir}/teams-token-bridge ${systemd_system_unitdir}/teams-token-bridge.service"
SYSTEMD_PACKAGES = "${PN}-token-bridge"
SYSTEMD_SERVICE:${PN}-token-bridge = "teams-token-bridge.service"
# python3 with urllib/ssl/http.server/json from the stdlib, and the openssl CLI for the AES-CBC
# decrypt, as the EAS bridge.
RDEPENDS:${PN}-token-bridge = "python3-core python3-modules openssl-bin"

do_compile() {
    oe_runmake
}

# Installed by hand rather than with `make install`, so no Pidgin pixmaps are shipped -- see
# purple-connectors.inc.
do_install() {
    install -d ${D}${libdir}/purple-2
    install -m 0755 ${S}/libteams.so          ${D}${libdir}/purple-2/libteams.so
    install -m 0755 ${S}/libteams-personal.so ${D}${libdir}/purple-2/libteams-personal.so

    # Account template, so Teams can actually be added as an account.
    install -d ${D}${webos_accttemplatesdir}
    cp -rf ${CONNECTORS_DIR}/im/teams/account/com.palm.teams ${D}${webos_accttemplatesdir}/

    # Validator app named by the template's validator.customUI.appId.
    install -d ${D}${webos_applicationsdir}
    cp -rf ${CONNECTORS_DIR}/im/teams/apps/com.palm.app.teams ${D}${webos_applicationsdir}/

    # The teams call service (0005's teams_call_luna.c): its bus name is listed, never activated --
    # imlibpurpleservice, which loads this plug-in, registers com.palm.teams.call itself, so the
    # .service file is Type=static -- and the Phone app is granted imlibpurple-call.operation to
    # call it. The role letting imlibpurpleservice own the name, and the api-permissions/groups
    # behind that group, ship with imlibpurpleservice. webos_configure_manifest lists both files
    # in this package's manifest.
    install -d ${D}${webos_sysbus_servicedir} ${D}${webos_sysbus_permissionsdir}
    install -m 0644 ${CONNECTORS_DIR}/im/teams/files/sysbus/com.palm.teams.call.service \
        ${D}${webos_sysbus_servicedir}/
    install -m 0644 ${CONNECTORS_DIR}/im/teams/files/sysbus/com.palm.teams.call.perm.json \
        ${D}${webos_sysbus_permissionsdir}/

    # The token bridge and its unit. The connectors repository ships no unit, so it is carried
    # here and templated, as luneos-synergy-mail does for the EAS bridge.
    install -d ${D}${libexecdir} ${D}${systemd_system_unitdir}
    install -m 0755 ${CONNECTORS_DIR}/im/teams/service/teams-token-bridge ${D}${libexecdir}/teams-token-bridge
    sed -e 's|@BINDIR@|${bindir}|g' -e 's|@LIBEXECDIR@|${libexecdir}|g' \
        ${UNPACKDIR}/teams-token-bridge.service \
        > ${D}${systemd_system_unitdir}/teams-token-bridge.service
    chmod 0644 ${D}${systemd_system_unitdir}/teams-token-bridge.service
}
