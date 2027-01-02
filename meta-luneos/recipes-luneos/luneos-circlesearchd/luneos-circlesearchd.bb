SUMMARY = "LuneOS Circle Search service (on-device OCR, brokered translation)"
DESCRIPTION = "Backend for the Circle Search feature: OCR of a circled screen \
region with Tesseract (OpenCV pre-processing), and brokered translation via a \
user-configured backend (LibreTranslate or Google Cloud Translation v2). \
Capability provider on the com.webos.service.circlesearch bus, mirroring \
com.webos.service.faceunlock."
SECTION = "webos/services"

LICENSE = "GPL-2.0-only"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/GPL-2.0-only;md5=801f80980d171dd6425610833a22dbe6"

DEPENDS = "luna-service2 glib-2.0 opencv tesseract leptonica curl openssl nlohmann-json hunspell"

RDEPENDS:${PN} += "tesseract-lang-eng"
RRECOMMENDS:${PN} += "tesseract-lang-osd"
# knownWords tells a word's language by the spelling dictionaries in
# /usr/share/hunspell; without one for a language it answers no.
RRECOMMENDS:${PN} += "hunspell-dictionaries"

PV = "0.1.0-1+git"

SRCREV = "aa96fcc84893cd5bf00f752953b08fbbab0ced83"

inherit webos_ports_repo
WEBOS_GIT_PARAM_BRANCH = "main"
WEBOS_REPO_NAME = "luneos-circlesearchd"
SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"

inherit webos_filesystem_paths
inherit webos_cmake
inherit pkgconfig
inherit webos_system_bus
inherit webos_systemd

LUNEOS_SYSTEMD_SERVICE = "${PN}.service"

# Google Cloud Translation API key — a build secret from luneos-secrets
# (secrets.conf: GOOGLE_TRANSLATE_API_KEY). Only the variable is named here; the
# value never appears in this recipe or the service source. When set, provision
# the translate backend config so Circle Search can translate out of the box;
# unset, no config is written and translation stays off (translateConfigured
# reports false and the shell hides the Translate action).
GOOGLE_TRANSLATE_API_KEY ??= ""

# Google Cloud Vision credential for visual ("what is this") search — also a
# build secret from luneos-secrets, but a service-account JSON, not an API key
# (the Vision API often does not offer an API key). It is carried as a single-
# line base64 blob (secrets.conf: GOOGLE_VISION_SA_B64) to avoid quoting a multi-
# line JSON with an embedded PEM in a bitbake variable; the recipe decodes it to
# vision.json. Unset -> no config, visualSearch reports visionConfigured=false
# and the shell hides the Identify action.
GOOGLE_VISION_SA_B64 ??= ""

# Written with printf (not a heredoc): bitbake finds a shell function's end by
# brace matching, so a JSON "}" alone on a line would be read as the function's
# close. Keeping the braces inside the one-line format string avoids that.
do_install:append() {
    if [ -n "${GOOGLE_TRANSLATE_API_KEY}" ]; then
        install -d ${D}${sysconfdir}/circlesearch
        printf '{\n  "provider": "google",\n  "url": "https://translation.googleapis.com/language/translate/v2",\n  "apiKey": "%s"\n}\n' "${GOOGLE_TRANSLATE_API_KEY}" > ${D}${sysconfdir}/circlesearch/translate.json
        chmod 0600 ${D}${sysconfdir}/circlesearch/translate.json
    fi
}

# vision.json is the service-account JSON, carried as base64 in secrets. base64
# is not in bitbake's task PATH (HOSTTOOLS), so decode it in bitbake's own Python
# (the base64 module is always there) rather than shelling out.
python write_vision_config() {
    import base64, os
    blob = d.getVar('GOOGLE_VISION_SA_B64')
    if not blob:
        return
    destdir = d.expand('${D}${sysconfdir}/circlesearch')
    bb.utils.mkdirhier(destdir)
    path = os.path.join(destdir, 'vision.json')
    with open(path, 'wb') as f:
        f.write(base64.b64decode(blob))
    os.chmod(path, 0o600)
}
do_install[postfuncs] += "write_vision_config"

# The keys influence the installed config, so changing them must rebuild; keep
# them in the task signature. The generated files are per-image credentials, not
# user-editable conffiles.
FILES:${PN} += "${sysconfdir}/circlesearch/translate.json \
                ${sysconfdir}/circlesearch/vision.json"

# translate-app/, the Circle Search Translator app the service comes with.
FILES:${PN} += "${webos_applicationsdir}/org.webosports.circlesearch.translate"
