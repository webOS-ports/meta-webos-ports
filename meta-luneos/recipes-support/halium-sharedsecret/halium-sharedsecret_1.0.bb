SUMMARY = "Agree the KeyMint shared secret, as keystore2 does on Android"
DESCRIPTION = "Runs the two-phase ISharedSecret negotiation between the vendor's KeyMint, StrongBox and other \
secure-world participants once per boot, over gbinder: getSharedSecretParameters() from each, then \
computeSharedSecret() on each with all of them, sorted, checking that every participant returns the same \
sharing check. On Android keystore2 does this as it starts; a Halium system has no keystore2, and without it \
KeyMint holds no key for HardwareAuthTokens, so fingerprint enrolment fails (Pixel 6a: the Goodix TA cannot \
make its token HMAC, error 1012). The participants are the ISharedSecret instances the vendor's VINTF \
manifests declare."
SECTION = "webos/support"
LICENSE = "GPL-3.0-or-later"
LIC_FILES_CHKSUM = "file://${COMMON_LICENSE_DIR}/GPL-3.0-or-later;md5=1c76c4cc354acaac30ed4d5eefea7245"

DEPENDS = "libgbinder libglibutil glib-2.0"

# The participants live in the Android container.
COMPATIBLE_MACHINE = "^halium$"

inherit pkgconfig systemd

SRC_URI = " \
    file://halium-sharedsecret.c \
    file://halium-sharedsecret.service \
"

# Everything in SRC_URI is a local file.
S = "${UNPACKDIR}"

do_compile() {
    ${CC} ${CFLAGS} ${LDFLAGS} -Wall -Wextra \
        ${UNPACKDIR}/halium-sharedsecret.c \
        $(pkg-config --cflags --libs libgbinder glib-2.0 libglibutil) \
        -o ${B}/halium-sharedsecret
}

do_install() {
    install -d ${D}${sbindir}
    install -m 0755 ${B}/halium-sharedsecret ${D}${sbindir}/halium-sharedsecret

    install -d ${D}${systemd_system_unitdir}
    install -m 0644 ${UNPACKDIR}/halium-sharedsecret.service ${D}${systemd_system_unitdir}/
}

SYSTEMD_SERVICE:${PN} = "halium-sharedsecret.service"
SYSTEMD_AUTO_ENABLE = "enable"
