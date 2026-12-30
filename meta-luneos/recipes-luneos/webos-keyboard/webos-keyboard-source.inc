# The webos-keyboard tree, for every recipe built from it: webos-keyboard
# itself and webos-keyboard-t9-dictionaries, whose word lists are made with
# the keyboard's own tools/hunspell2t9.py and must match its keypad tables.
# One SRCREV, so the two cannot drift apart.
WEBOS_REPO_NAME = "webos-keyboard"
SRCREV = "d9b5058e71973ef5493a90c92f43f053177dfe8d"
SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"
