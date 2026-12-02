# Copyright (c) 2026 Herman van Hazendonk

SUMMARY = "WebSQL for legacy webOS apps, on SQLite in WebAssembly"
DESCRIPTION = "Mojo.Depot, and many Mojo and Enyo 1 apps directly, keep their \
data in WebSQL (openDatabase), which Chromium no longer has. websql.js puts \
the API back, as webOS WebKit had it, on sql.js (SQLite compiled to \
WebAssembly), and keeps each app's databases in its IndexedDB. Mojo \
(mojo-compat.js) and Enyo 1 (enyo.js) load it where openDatabase is missing."
SECTION = "webos/frameworks"

# websql.js is ours; sql.js is MIT, and the SQLite it compiles is public domain.
LICENSE = "Apache-2.0 & MIT & PD"
LIC_FILES_CHKSUM = " \
    file://${COMMON_LICENSE_DIR}/Apache-2.0;md5=89aea4e17d99a7cacdbeed46a0096b10 \
    file://LICENSE;md5=c11d3af52385e199a6dccbf6df399627 \
"

# The sql.js release this is built on: the npm package carries the built
# sql-wasm.js and sql-wasm.wasm.
PV = "1.17.0"

SRC_URI = " \
    https://registry.npmjs.org/sql.js/-/sql.js-${PV}.tgz \
    file://websql.js \
"
SRC_URI[sha256sum] = "0764479cba502816fe07510a9499a941899fe3bd71c51ccf56bb8a7afdc293bc"

S = "${UNPACKDIR}/package"

inherit webos_filesystem_paths
inherit allarch

do_configure[noexec] = "1"
do_compile[noexec] = "1"

do_install() {
    install -d ${D}${webos_frameworksdir}/websql
    install -m 0644 ${UNPACKDIR}/websql.js ${D}${webos_frameworksdir}/websql/websql.js
    install -m 0644 ${S}/dist/sql-wasm.js ${D}${webos_frameworksdir}/websql/sql-wasm.js

    # The engine as a script that sets window.__luneosSqlWasm to the .wasm in
    # base64: a page loads it with a script tag, where fetching a file:// URL
    # would be refused.
    python3 - ${S}/dist/sql-wasm.wasm ${D}${webos_frameworksdir}/websql/sql-wasm-binary.js ${PV} <<'PYEOF'
import base64, sys
wasm, out, version = sys.argv[1:4]
with open(wasm, "rb") as f:
    data = base64.b64encode(f.read()).decode("ascii")
with open(out, "w") as f:
    f.write("/* sql.js %s sql-wasm.wasm (MIT; SQLite is public domain), as base64 for websql.js */\n" % version)
    f.write('window.__luneosSqlWasm = "%s";\n' % data)
PYEOF
    chmod 0644 ${D}${webos_frameworksdir}/websql/sql-wasm-binary.js
}

FILES:${PN} += "${webos_frameworksdir}/websql"
