# The webOS-ports/mojo-framework commit LuneOS uses. One pin for both ways the frameworks reach a
# device: mojo-framework builds them into the image from that commit, and mojo-framework-installer
# downloads legacy-compat's git archive of the same commit when the owner opts in. Bump it here and
# they move together.
#
# The archive is mojo-framework-<first 7 of MOJO_FRAMEWORK_SRCREV>.tar.xz in LEGACY_COMPAT_RELEASE,
# built as legacy-compat's README says (git archive ... | xz -9e -T1), which is reproducible. A new
# pin needs that file uploaded to the release, with its SHA-256 and size below, before
# mojo-framework-installer is any use; legacy-fetch refuses a file that does not match both.
#
MOJO_FRAMEWORK_SRCREV = "7c3a6282b195a13270ca6208bbc64853529bcca1"
MOJO_FRAMEWORK_SHA256 = "8f0a59104ff4560563cef0f80f8cd8ad13f8ee71ac5f5b29e6f5877ace58a732"
MOJO_FRAMEWORK_SIZE = "1219348"

LEGACY_COMPAT_RELEASE ?= "https://github.com/webOS-ports/legacy-compat/releases/download/20261203"
