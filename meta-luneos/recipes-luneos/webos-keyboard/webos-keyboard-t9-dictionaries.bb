SUMMARY = "Predictive T9 word lists for the webOS keyboard"
DESCRIPTION = "The word lists the on-screen keyboard's predictive T9 looks \
words up in on a phone with a telephone keypad: one per language, every word \
with the digits the keypad types it with, the most used first. Made with the \
keyboard's own tools/hunspell2t9.py from the hunspell dictionaries, the \
language plugins' corpora and, for Arabic and Finnish, which have no hunspell \
dictionary, AnySoftKeyboard's word lists. Only of use with MACHINE_FEATURES \
keyboard-t9: without them the keyboard's T9 is multi-tap only."
HOMEPAGE = "https://github.com/webOS-ports/webos-keyboard"

# Each list carries the licence of what it was made from: the language's
# dictionary (wooorm/dictionaries' package.json), or AnySoftKeyboard's
# (Apache-2.0) for Arabic and Finnish, and its corpus - Tatoeba's, CC-BY-2.0,
# or a public-domain Gutenberg novel (webos-keyboard's plugins/CORPORA.md).
# English's dictionary licence is SCOWL's own MIT and BSD-style terms, which
# no SPDX name covers, so it is given as the file itself.
T9_LICENSE[ar] = "Apache-2.0 & CC-BY-2.0"
T9_LICENSE[cs] = "GPL-2.0-only & CC-BY-2.0"
T9_LICENSE[da] = "(GPL-2.0-only | LGPL-2.1-only | MPL-1.1) & CC-BY-2.0"
T9_LICENSE[de] = "GPL-2.0-only | GPL-3.0-only"
T9_LICENSE[en] = "Hunspell-en-US"
T9_LICENSE[es] = "GPL-3.0-only | LGPL-3.0-only | MPL-1.1"
T9_LICENSE[fi] = "Apache-2.0 & CC-BY-2.0"
T9_LICENSE[fr] = "MPL-2.0"
T9_LICENSE[he] = "AGPL-3.0-only & CC-BY-2.0"
T9_LICENSE[hu] = "(GPL-2.0-only | LGPL-2.1-only | MPL-1.1) & CC-BY-2.0"
T9_LICENSE[it] = "GPL-3.0-only"
T9_LICENSE[nl] = "(BSD-3-Clause | CC-BY-3.0) & CC-BY-2.0"
T9_LICENSE[no] = "GPL-2.0-only & CC-BY-2.0"
T9_LICENSE[pl] = "GPL-3.0-only | LGPL-3.0-only | MPL-2.0"
T9_LICENSE[pt] = "GPL-2.0-only | LGPL-2.1-only | MPL-1.1"
T9_LICENSE[ru] = "BSD-2-Clause & CC-BY-2.0"
T9_LICENSE[sv] = "LGPL-3.0-only & CC-BY-2.0"
T9_LICENSE[uk] = "GPL-3.0-only & CC-BY-2.0"

LICENSE = "Apache-2.0 & CC-BY-2.0 & GPL-2.0-only & GPL-3.0-only & AGPL-3.0-only & \
    LGPL-2.1-only & LGPL-3.0-only & MPL-1.1 & MPL-2.0 & BSD-2-Clause & BSD-3-Clause & \
    CC-BY-3.0 & Hunspell-en-US"
# Relative to ${S}, as the SPDX task reads it: the dictionaries sit beside it.
# do_populate_lic takes it only when LIC_FILES_CHKSUM names the file the same
# way, so the en-US entry there is written relative to ${S} too.
NO_GENERIC_LICENSE[Hunspell-en-US] = "../dictionaries/dictionaries/en-US/license"

DICTIONARIES = "${UNPACKDIR}/dictionaries/dictionaries"
ASK = "${UNPACKDIR}/anysoftkeyboard"

# The checksums of the dictionaries' licences are hunspell-dictionaries' own,
# at the same SRCREV.
LIC_FILES_CHKSUM = " \
    file://COPYING.CC-BY;md5=c14dd4d440694f070fc6520d9c9a65eb \
    file://plugins/CORPORA.md;md5=a6c8dc2742b00f66707c53ed5c95bb34 \
    file://${ASK}/anysoftkeyboard-${ASK_REV}-LICENSE;md5=63293526f4919588612f13baf8f9352d \
    file://${DICTIONARIES}/cs/license;md5=e0496d626a53ad31addea1869c1bed53 \
    file://${DICTIONARIES}/da/license;md5=b7678b3e997999043be3503dc717d96d \
    file://${DICTIONARIES}/de/license;md5=a03d823e8cd00fd71c9ba18b8ec4ccf1 \
    file://../dictionaries/dictionaries/en-US/license;md5=244a909f295640bfafeb8d9e522d454b \
    file://${DICTIONARIES}/es/license;md5=b41cabf4e6f2a7d951684246518bea4f \
    file://${DICTIONARIES}/fr/license;md5=2346c7bffe6ab4d51730ab3116817c72 \
    file://${DICTIONARIES}/he/license;md5=e627dcdf6878e7eca4454e39d1489271 \
    file://${DICTIONARIES}/hu/license;md5=c9755266de74fdbe69636bdb3076b603 \
    file://${DICTIONARIES}/it/license;md5=31d06285633a89f4d0267895ef8b7107 \
    file://${DICTIONARIES}/nb/license;md5=6b50c67a5ee9ba5af1b4ab6c009b66f2 \
    file://${DICTIONARIES}/nl/license;md5=f9181fe437dd701ce6ae690f6e09b119 \
    file://${DICTIONARIES}/pl/license;md5=5d0961c4eee8448d5f3738b1ff04ebe8 \
    file://${DICTIONARIES}/pt/license;md5=53d8ed71b4053ef0ccfcf6b3f89880a8 \
    file://${DICTIONARIES}/ru/license;md5=a3d4108679bd3b76ec1a86520b5362cf \
    file://${DICTIONARIES}/sv/license;md5=fe5c586fe56d04fbdc44df187129ac29 \
    file://${DICTIONARIES}/uk/license;md5=7702f203b58979ebbc31bfaeb44f219c \
"

inherit webos_ports_repo allarch python3native

# The keyboard's tree at the keyboard's SRCREV: the script, the keypad tables
# it reads the keys from, and the corpora.
require webos-keyboard-source.inc
PV = "0.99.2+git"
PR = "r0"

# The hunspell dictionaries, at hunspell-dictionaries' SRCREV: taken from their
# source rather than the sysroot, so each list's licence can be checked
# against the dictionary it was made from.
SRC_URI += "git://github.com/wooorm/dictionaries.git;branch=main;protocol=https;name=dictionaries;destsuffix=dictionaries"
SRCREV_dictionaries = "820a65e539e34a3a8c2a855d2450b84745c624ee"
SRCREV_FORMAT = "default_dictionaries"

# Arabic and Finnish: AnySoftKeyboard's language packs' word lists, with use
# counts (AOSP's "combined" format), kept gzipped.
ASK_REV = "bd77b55eca22eee4f4cc2c8da699f460dff7d61b"
ASK_URI = "https://raw.githubusercontent.com/AnySoftKeyboard/AnySoftKeyboard/${ASK_REV}"
SRC_URI += " \
    ${ASK_URI}/addons/languages/arabic/pack/dictionary/lulua.combined.gz;name=ask-ar;unpack=0;subdir=anysoftkeyboard;downloadfilename=anysoftkeyboard-${ASK_REV}-lulua.combined.gz \
    ${ASK_URI}/addons/languages/finnish/pack/dictionary/fi_wordlist.combined.gz;name=ask-fi;unpack=0;subdir=anysoftkeyboard;downloadfilename=anysoftkeyboard-${ASK_REV}-fi_wordlist.combined.gz \
    ${ASK_URI}/LICENSE;name=ask-license;subdir=anysoftkeyboard;downloadfilename=anysoftkeyboard-${ASK_REV}-LICENSE \
"
SRC_URI[ask-ar.sha256sum] = "718240b5692cc342c5887eb49c0d182ff107e91445963e62679ee85a66b7d7d4"
SRC_URI[ask-fi.sha256sum] = "689277b81a9fd251aba54f5d5943d533253045ae2a7cb3d926a7ad27bac9ed93"
SRC_URI[ask-license.sha256sum] = "f70a07fa148e30b5d0e0e0b1d4d27845124515c8ebf25b8ca2a28dbd2fe9ab9d"

# Language plugin : hunspell dictionary in wooorm/dictionaries : word list.
# The pinyin plugin has no letters on its keys and no list.
T9_SOURCES = " \
    ar::anysoftkeyboard-${ASK_REV}-lulua.combined.gz \
    cs:cs: \
    da:da: \
    de:de: \
    en:en-US: \
    es:es: \
    fi::anysoftkeyboard-${ASK_REV}-fi_wordlist.combined.gz \
    fr:fr: \
    he:he: \
    hu:hu: \
    it:it: \
    nl:nl: \
    no:nb: \
    pl:pl: \
    pt:pt: \
    ru:ru: \
    sv:sv: \
    uk:uk: \
"

T9_DIR = "${datadir}/maliit/plugins/org/luneos/t9"

do_configure[noexec] = "1"

do_compile() {
    rm -rf ${B}/t9
    mkdir -p ${B}/t9
    for source in ${T9_SOURCES}; do
        language=${source%%:*}
        rest=${source#*:}
        dictionary=${rest%%:*}
        wordlist=${rest#*:}
        set --
        if [ -n "$dictionary" ]; then
            set -- "$@" --dictionary ${DICTIONARIES}/$dictionary/index
        fi
        if [ -n "$wordlist" ]; then
            set -- "$@" --wordlist ${ASK}/$wordlist
        fi
        for corpus in ${S}/plugins/$language/src/*.txt; do
            [ -f "$corpus" ] && set -- "$@" --corpus "$corpus"
        done
        python3 -I ${S}/tools/hunspell2t9.py --language $language "$@" --output ${B}/t9/$language.t9
    done
}

do_install() {
    install -d ${D}${T9_DIR}
    install -m 0644 ${B}/t9/*.t9 ${D}${T9_DIR}/
}

# A package per language, under the licence of what it was made from; the
# main package is empty and brings in all of them.
python __anonymous() {
    pn = d.getVar('PN')
    languages = [s.split(':')[0] for s in d.getVar('T9_SOURCES').split()]
    packages = []
    for language in languages:
        package = '%s-%s' % (pn, language)
        packages.append(package)
        d.setVar('FILES:' + package, '${T9_DIR}/%s.t9' % language)
        d.setVar('LICENSE:' + package, d.getVarFlag('T9_LICENSE', language))
        d.setVar('SUMMARY:' + package, 'Predictive T9 word list: %s' % language)
    d.setVar('PACKAGES', ' '.join(packages + [pn]))
    d.setVar('RDEPENDS:' + pn, ' '.join(packages))
}
ALLOW_EMPTY:${PN} = "1"
FILES:${PN} = ""
