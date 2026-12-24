SUMMARY = "Native O365/Exchange mail for LuneOS via the Waydroid-managed broker token"
DESCRIPTION = "eas-token-bridge, a small daemon that mints Exchange Online OAuth2 access tokens \
from the refresh token held by the Waydroid work-profile's Microsoft Auth Broker (Company Portal) \
and feeds them to native mojomail-eas (com.palm.eas); plus the 'Exchange (Intune)' account type \
(com.palm.eas.bridge) and its sign-in app org.webosports.app.easbridgeauth, which adds the account \
through the daemon's localhost mint endpoint (127.0.0.1:8731). The Exchange backend itself is \
mojomail-eas; this only supplies the token and the account type."
SECTION = "webos/services"

require luneos-synergy-connectors.inc

# mail/eas-bridge is the repository's own code.
LICENSE = "GPL-3.0-or-later"
LIC_FILES_CHKSUM = "file://LICENSE;md5=1ebbd3e34237af26da5dc08a4e440464"

PV = "1.0.0+git"
PE = "1"

S = "${LSC_SRCDIR}"
SRC_URI += "file://eas-token-bridge.service"

# A python daemon, a JSON account template and an Enyo 1 validator app: nothing is compiled, so
# one package serves every machine (as the cloud connectors do).
inherit allarch
inherit systemd
inherit webos_filesystem_paths
inherit webos_system_bus
inherit webos_app
WEBOS_SYSTEM_BUS_SKIP_DO_TASKS = "1"

do_configure[noexec] = "1"
do_compile[noexec] = "1"

EASBRIDGE_SRC = "${S}/mail/eas-bridge"
EASBRIDGE_TEMPLATE = "com.palm.eas.bridge"
EASBRIDGE_AUTH_APP = "org.webosports.app.easbridgeauth"

# The MSAL "U001" keys and the account UPN are the user's own and never belong in this layer or the
# connectors repository -- exactly as luneos-synergy-music keeps SPOTIFY_CLIENT_ID out of it. Set
# EAS_CP_KEY (base64 AES-256 key), optionally EAS_AUTH_KEY, and EAS_UPN (the work e-mail address)
# in a local.conf, or a file it includes that no repository holds. When set they are installed into
# ${sysconfdir}/eas-token-bridge/ at 0600, which the daemon reads (its conf()); unset, nothing is
# installed and they must be provisioned on the device before the account can sign in (the daemon
# logs a warning and /mint returns an error). They become part of do_install's task hash, so an
# sstate cache built with them is as private as they are.
EAS_CP_KEY ?= ""
EAS_AUTH_KEY ?= ""
EAS_UPN ?= ""
do_install[vardeps] += "EAS_CP_KEY EAS_AUTH_KEY EAS_UPN"

do_install() {
    # The token-bridge daemon.
    install -d ${D}${libexecdir}
    install -m 0755 ${EASBRIDGE_SRC}/service/eas-token-bridge ${D}${libexecdir}/eas-token-bridge

    # Its unit. The connectors repo ships none, so it is carried in this layer and templated here,
    # as luneos-synergy-music does for spotify-webos-service.
    install -d ${D}${systemd_system_unitdir}
    sed -e 's|@BINDIR@|${bindir}|g' -e 's|@LIBEXECDIR@|${libexecdir}|g' \
        ${UNPACKDIR}/eas-token-bridge.service \
        > ${D}${systemd_system_unitdir}/eas-token-bridge.service
    chmod 0644 ${D}${systemd_system_unitdir}/eas-token-bridge.service

    # The user's own keys/UPN, only when the builder set them (see EAS_CP_KEY above). bitbake
    # expands them into this task's run script under WORKDIR/temp, which cannot be avoided; nothing
    # here prints them, so they stay out of the task log.
    if [ -n "${EAS_CP_KEY}${EAS_AUTH_KEY}${EAS_UPN}" ]; then
        install -d -m 0700 ${D}${sysconfdir}/eas-token-bridge
    fi
    if [ -n "${EAS_CP_KEY}" ]; then
        printf '%s' "${EAS_CP_KEY}" > ${D}${sysconfdir}/eas-token-bridge/cp-key
        chmod 0600 ${D}${sysconfdir}/eas-token-bridge/cp-key
    fi
    if [ -n "${EAS_AUTH_KEY}" ]; then
        printf '%s' "${EAS_AUTH_KEY}" > ${D}${sysconfdir}/eas-token-bridge/auth-key
        chmod 0600 ${D}${sysconfdir}/eas-token-bridge/auth-key
    fi
    if [ -n "${EAS_UPN}" ]; then
        printf '%s' "${EAS_UPN}" > ${D}${sysconfdir}/eas-token-bridge/upn
        chmod 0600 ${D}${sysconfdir}/eas-token-bridge/upn
    fi

    # The sign-in app the template names in validator.customUI.appId.
    install -d ${D}${webos_applicationsdir}
    cp -R --no-preserve=ownership ${EASBRIDGE_SRC}/apps/${EASBRIDGE_AUTH_APP} ${D}${webos_applicationsdir}/

    # The account template, with its icons. Fail here rather than ship an account type whose
    # validator app points at the wrong app.
    install -d ${D}${webos_accttemplatesdir}/${EASBRIDGE_TEMPLATE}
    cp -R --no-preserve=ownership ${EASBRIDGE_SRC}/account/${EASBRIDGE_TEMPLATE}/. \
        ${D}${webos_accttemplatesdir}/${EASBRIDGE_TEMPLATE}/
    tmpl=${D}${webos_accttemplatesdir}/${EASBRIDGE_TEMPLATE}/${EASBRIDGE_TEMPLATE}.json
    [ -f $tmpl ] || bbfatal "no template ${EASBRIDGE_TEMPLATE}.json in mail/eas-bridge/account"
    grep -q '"appId"[[:space:]]*:[[:space:]]*"${EASBRIDGE_AUTH_APP}"' $tmpl || \
        bbfatal "${EASBRIDGE_TEMPLATE}.json does not name ${EASBRIDGE_AUTH_APP} as its validator app"
}

SYSTEMD_SERVICE:${PN} = "eas-token-bridge.service"

# The account template gets its own package, so the Accounts service is restarted to see it come or
# go (synergy-accounts-reload.inc). The base package (daemon + app) keeps its systemd postinst alone.
PACKAGES =+ "${EASBRIDGE_TEMPLATE}-account"
FILES:${EASBRIDGE_TEMPLATE}-account = "${webos_accttemplatesdir}/${EASBRIDGE_TEMPLATE}"
RDEPENDS:${EASBRIDGE_TEMPLATE}-account = "${PN}"
SUMMARY:${EASBRIDGE_TEMPLATE}-account = "Exchange (Intune) account type for native mail"
RRECOMMENDS:${PN} += "${EASBRIDGE_TEMPLATE}-account"

require synergy-accounts-reload.inc
SYNERGY_ACCOUNTS_RELOAD_PACKAGES = "${EASBRIDGE_TEMPLATE}-account"

FILES:${PN} += "${libexecdir}/eas-token-bridge ${webos_applicationsdir} ${systemd_system_unitdir} ${sysconfdir}/eas-token-bridge"

# The Exchange backend the account drives.
RDEPENDS:${PN} += "mojomail-eas"
# The daemon runs: python3 (urllib/ssl/http.server/threading/json from the stdlib -> python3-modules
# guarantees them), the openssl CLI for the AES-CBC decrypt, and luna-send; the validator app is
# Enyo 1 (/usr/palm/frameworks/enyo/0.10 and $enyo-lib/accounts).
RDEPENDS:${PN} += " \
    python3-core \
    python3-modules \
    openssl-bin \
    luna-service2 \
    enyo-1.0 \
"
