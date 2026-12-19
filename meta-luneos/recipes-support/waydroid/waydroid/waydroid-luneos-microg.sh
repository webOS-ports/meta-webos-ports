#!/bin/sh
# Install microG into a booted Android, for a user who chose "Standard with
# microG" (waydroid-luneos-download leaves /var/lib/waydroid/luneos-microg).
#
# The LineageOS 20 images Waydroid ships spoof the Google signature for
# microG's own builds and no others (isMicrogSigned in services.jar), so the
# official APKs work as ordinary installed apps: no image of our own, no
# privileged-app allowlist. Measured with these two on a Brax3 (4 Dec 2026):
# microG's self-check passes "System spoofs signature" and "correct signature".
#
# Run by the launcher as a transient unit once Android has booted, so that SAM
# closing the card cannot stop it half way. Idempotent: nothing happens once
# microG is installed or when the user did not ask for it.
set -u

WORK=/var/lib/waydroid
MARK=$WORK/luneos-microg
# Android's /data, in Waydroid's xdg_data_home for the session, which comes
# from systemd's environment (see waydroid-luneos-shares); inside Android this
# is /data/local/tmp.
_sysenv() { systemctl show-environment 2>/dev/null | sed -n "s/^$1=//p"; }
_xdg_data=$(_sysenv XDG_DATA_HOME)
_home=$(_sysenv HOME)
STAGE=${_xdg_data:-${_home:-/home/root}/.local/share}/waydroid/data/local/tmp/luneos-microg

# microG v0.3.18.252432, as published on GitHub, and the sha256 of each.
BASE=https://github.com/microg/GmsCore/releases/download/v0.3.18.252432
GMS=com.google.android.gms-252432036.apk
GMS_SHA=1094fa60ace2367ac52bd08d1bd4f33fa8144ba930e355121b28234b8ebbf382
VENDING=com.android.vending-84022636.apk
VENDING_SHA=3f1bde2f72bca746fbb53b61a32c2a85fcb026f886ee96d6fe9a05de9a6c6d5b

# What microG's self-check asks for. A permission this version does not
# request is refused by pm, and skipped.
GMS_PERMS="ACCESS_COARSE_LOCATION ACCESS_FINE_LOCATION ACCESS_BACKGROUND_LOCATION
GET_ACCOUNTS POST_NOTIFICATIONS READ_PHONE_STATE RECEIVE_SMS
READ_EXTERNAL_STORAGE WRITE_EXTERNAL_STORAGE"

log() { echo "waydroid-microg: $*"; }

toast() {
    luna-send -n 1 luna://com.webos.notification/createToast "$(python3 -I -c '
import json, sys
print(json.dumps({"sourceId": "Waydroid", "title": "Waydroid",
                  "iconUrl": "/usr/palm/applications/Waydroid/icon.png",
                  "message": sys.argv[1], "type": "standard"}))' "$1")" \
        >/dev/null 2>&1
}

ashell() { /usr/bin/waydroid shell -- /system/bin/sh -c "$1" 2>/dev/null; }

installed() { ashell "pm path $1" | grep -q '^package:'; }

fetch() {
    python3 -I - "$BASE/$1" "$STAGE/$1" "$2" <<'EOF'
import hashlib, sys, urllib.request
url, out, want = sys.argv[1:]
h = hashlib.sha256()
with urllib.request.urlopen(url, timeout=60) as r, open(out, "wb") as f:
    while True:
        b = r.read(1 << 16)
        if not b:
            break
        h.update(b)
        f.write(b)
if h.hexdigest() != want:
    sys.exit("sha256 mismatch for " + url)
EOF
}

[ -f "$MARK" ] || exit 0

# Android's window can be up before its package manager answers.
n=0
until installed android; do
    n=$((n + 1))
    [ "$n" -lt 60 ] || { log "Android's package manager did not answer"; exit 1; }
    sleep 5
done

if installed com.google.android.gms && installed com.android.vending; then
    exit 0
fi

log "installing microG"
toast "Installing microG"
mkdir -p "$STAGE" || exit 1
trap 'rm -rf "$STAGE"' EXIT

for a in "$GMS:$GMS_SHA" "$VENDING:$VENDING_SHA"; do
    if ! fetch "${a%%:*}" "${a#*:}"; then
        log "could not download ${a%%:*}"
        toast "microG's download stopped. Open Waydroid to try again."
        exit 1
    fi
done
chmod 0644 "$STAGE"/*.apk

for apk in "$GMS" "$VENDING"; do
    out=$(ashell "pm install -r /data/local/tmp/luneos-microg/$apk 2>&1")
    case "$out" in
        *Success*) log "installed $apk" ;;
        *) log "pm install $apk: $out"
           toast "microG isn't installed yet. Open Waydroid to try again."
           exit 1 ;;
    esac
done

for p in $GMS_PERMS; do
    ashell "pm grant com.google.android.gms android.permission.$p" >/dev/null
done
ashell "appops set com.google.android.gms SYSTEM_ALERT_WINDOW allow" >/dev/null
ashell "dumpsys deviceidle whitelist +com.google.android.gms" >/dev/null

log "microG installed"
toast "microG is installed. Sign in from microG Settings in Android."
exit 0
