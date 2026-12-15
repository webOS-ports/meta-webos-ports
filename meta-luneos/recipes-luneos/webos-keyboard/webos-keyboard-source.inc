# The webos-keyboard tree, for every recipe built from it: webos-keyboard
# itself and webos-keyboard-t9-dictionaries, whose word lists are made with
# the keyboard's own tools/hunspell2t9.py and must match its keypad tables.
# One SRCREV, so the two cannot drift apart.
WEBOS_REPO_NAME = "webos-keyboard"
SRCREV = "b318700cb673d289f18baa2968e81402c5d7eb97"
SRC_URI = "${WEBOS_PORTS_GIT_REPO_COMPLETE}"
