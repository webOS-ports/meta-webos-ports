SUMMARY = "Video servers for Videos: Jellyfin, Emby, Plex, PeerTube, UPnP/DLNA media servers, M3U playlists, Mediathek, the Internet Archive and Owncast; YouTube opt-in"
DESCRIPTION = "org.webosports.service.videos, the node service that gives Videos the video \
servers of the accounts (capability Video, subtype STREAMING): Jellyfin, Emby, PeerTube instances and \
the UPnP/DLNA media servers on the network. With its account templates and the shared sign-in \
app org.webosports.app.videoauth."

# The repository's video/ family: one service with a provider module per connector
# (video/<name>/provider -> providers/<name>.js), the templates (video/<name>/account) and the
# sign-in app. One recipe for all of them, as they are one service: one manifest, one bus name.
require cloud-synergy.inc

# The Accounts service only sees a new or removed template after a restart; see there.
require synergy-accounts-reload.inc

VIDEO_SERVICE = "org.webosports.service.videos"
# emby is Jellyfin's provider with Emby's differences: providers/emby.js requires providers/jellyfin.js.
# Every name in config.js's PROVIDERS must be here: the service requires each one at start, and a
# missing one stops the whole service ("org.webosports.service.videos is not running" for every
# account). do_install checks this.
VIDEO_PROVIDERS = "archive emby jellyfin m3u mediathek owncast peertube plex upnp"

# YouTube is opt-in: it uses YouTube's unofficial interface, against YouTube's terms of service,
# and may stop working. Its provider and template go in a package of their own,
# synergy-video-youtube, which no packagegroup pulls in; add it to an image or opkg install it.
# config.js lists it in OPTIONAL_PROVIDERS, so the service starts without it. It plays through
# the Music service (luneos-synergy-music, 127.0.0.1:8730).
VIDEO_OPTIONAL_PROVIDERS = "youtube"

do_install() {
    src=${S}/video

    # The service. Its core.js requires the shared runtime as ../_cloudcore/node, which
    # synergy-cloudcore installs into the same directory.
    install -d ${D}${webos_servicesdir}/${VIDEO_SERVICE}/providers
    cp -R --no-preserve=ownership $src/_core/service/${VIDEO_SERVICE}/. ${D}${webos_servicesdir}/${VIDEO_SERVICE}/
    for p in ${VIDEO_PROVIDERS}; do
        install -m 0644 $src/$p/provider/index.js ${D}${webos_servicesdir}/${VIDEO_SERVICE}/providers/$p.js
        t=org.webosports.video.$p
        install -d ${D}${webos_accttemplatesdir}/$t
        cp -R --no-preserve=ownership $src/$p/account/$t/. ${D}${webos_accttemplatesdir}/$t/
        grep -q '"appId"[[:space:]]*:[[:space:]]*"org.webosports.app.videoauth"' ${D}${webos_accttemplatesdir}/$t/$t.json || \
            bbfatal "$t.json does not name org.webosports.app.videoauth as its validator app"
    done
    for p in ${VIDEO_OPTIONAL_PROVIDERS}; do
        grep -q "OPTIONAL_PROVIDERS:.*\"$p\"" $src/_core/service/${VIDEO_SERVICE}/config.js || \
            bbfatal "$p is not in config.js OPTIONAL_PROVIDERS: the service would not start without its package"
        install -m 0644 $src/$p/provider/index.js ${D}${webos_servicesdir}/${VIDEO_SERVICE}/providers/$p.js
        t=org.webosports.video.$p
        install -d ${D}${webos_accttemplatesdir}/$t
        cp -R --no-preserve=ownership $src/$p/account/$t/. ${D}${webos_accttemplatesdir}/$t/
        grep -q '"appId"[[:space:]]*:[[:space:]]*"org.webosports.app.videoauth"' ${D}${webos_accttemplatesdir}/$t/$t.json || \
            bbfatal "$t.json does not name org.webosports.app.videoauth as its validator app"
    done
    wanted=$(sed -n 's/^[[:space:]]*PROVIDERS:[[:space:]]*\[\(.*\)\].*/\1/p' $src/_core/service/${VIDEO_SERVICE}/config.js | tr -d '" ' | tr ',' ' ')
    [ -n "$wanted" ] || bbfatal "no PROVIDERS list found in ${VIDEO_SERVICE}/config.js"
    for p in $wanted; do
        [ -f ${D}${webos_servicesdir}/${VIDEO_SERVICE}/providers/$p.js ] || \
            bbfatal "config.js lists provider $p but VIDEO_PROVIDERS does not install it; the service would not start"
    done

    install -d ${D}${webos_applicationsdir}
    cp -R --no-preserve=ownership $src/_core/apps/org.webosports.app.videoauth ${D}${webos_applicationsdir}/

    # ACG, from the family's own files.
    sysbus=$src/_core/files/sysbus
    install -d ${D}${webos_sysbus_servicedir} ${D}${webos_sysbus_rolesdir} \
               ${D}${webos_sysbus_apipermissionsdir} ${D}${webos_sysbus_groupsdir} \
               ${D}${webos_sysbus_permissionsdir}
    install -m 0644 $sysbus/${VIDEO_SERVICE}.service     ${D}${webos_sysbus_servicedir}/
    install -m 0644 $sysbus/${VIDEO_SERVICE}.role.json   ${D}${webos_sysbus_rolesdir}/
    install -m 0644 $sysbus/${VIDEO_SERVICE}.api.json    ${D}${webos_sysbus_apipermissionsdir}/
    install -m 0644 $sysbus/${VIDEO_SERVICE}.groups.json ${D}${webos_sysbus_groupsdir}/
    install -m 0644 $sysbus/${VIDEO_SERVICE}.perm.json   ${D}${webos_sysbus_permissionsdir}/
}

RDEPENDS:${PN} = "synergy-cloudcore"

PACKAGES =+ "${PN}-youtube"
SUMMARY:${PN}-youtube = "YouTube search and live streams for Videos (opt-in, unofficial interface)"
DESCRIPTION:${PN}-youtube = "The YouTube provider of org.webosports.service.videos and its account \
template: search, and the Live News and Live Music sections. It talks to YouTube through the \
unofficial interface of the Music service (luneos-synergy-music), against YouTube's terms of \
service, and may stop working when YouTube changes it."
FILES:${PN}-youtube = " \
    ${webos_servicesdir}/${VIDEO_SERVICE}/providers/youtube.js \
    ${webos_accttemplatesdir}/org.webosports.video.youtube \
"
RDEPENDS:${PN}-youtube = "${PN} luneos-synergy-music"

# The Accounts service sees the template, and the video service the provider, only after a
# restart. The video service is started on demand, so stopping it is enough. These are the base
# scripts, shebang first; synergy-accounts-reload.inc appends the Accounts restart to them.
SYNERGY_ACCOUNTS_RELOAD_PACKAGES = "${PN} ${PN}-youtube"
pkg_postinst:${PN}-youtube() {
#!/bin/sh
if [ -z "$D" ]; then
    pkill -f '^org\.webosports\.service\.videos( |$)|/usr/palm/services/org\.webosports\.service\.videos( |$)' || true
fi
}
pkg_postrm:${PN}-youtube() {
#!/bin/sh
if [ -z "$D" ]; then
    pkill -f '^org\.webosports\.service\.videos( |$)|/usr/palm/services/org\.webosports\.service\.videos( |$)' || true
fi
}
