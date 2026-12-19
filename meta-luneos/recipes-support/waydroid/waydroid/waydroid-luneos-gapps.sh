#!/bin/sh
# Helps register an Android with Google apps, so that Google Play works.
#
# Google lets Play and its services run only on certified devices. Waydroid's
# GAPPS images are not, but Google lets a user register one by its Google
# Services Framework id at https://www.google.com/android/uncertified. GSF
# makes that id the first time it reaches Google, so it can only be read once
# Android has run with a network. Reading it needs a shell on Android, which
# no phone user has, so this reads it and shows it.
#
# Not time-critical, so by the webOS guidelines a notification and not an
# alert: it waits in the dashboard, and a tap on it opens the alert with the
# number. Its button opens Google's page through
# org.webosports.app.waydroid-register, in a WAM window as C+DAV signs in:
# Google refuses sign-in in the browser, Atlas ("This browser or app may not
# be secure"), so the page cannot go through applicationManager/open.
# Registered is on that page only, away from the alert's button, so that a
# slip of the finger does not end the reminders.
#
#   waydroid-luneos-gapps          post the notification, unless registered
#   waydroid-luneos-gapps show     the alert, from the notification
#   waydroid-luneos-gapps done     registered, from the page: no more
#
# Run by the launcher as a transient unit once Android has booted, and
# posted again after every start of Android until Registered is tapped.
# The id stays across a reinstall, which keeps Android's data; removing
# Android, or a new id for any other reason, asks again.
set -u

. /usr/libexec/waydroid-luneos-download

URL=google.com/android/uncertified
REGISTER_APP=org.webosports.app.waydroid-register

# Android's /data and the session state, in Waydroid's xdg_data_home for the
# session, which comes from systemd's environment (see waydroid-luneos-shares).
_sysenv() { systemctl show-environment 2>/dev/null | sed -n "s/^$1=//p"; }
_xdg_data=$(_sysenv XDG_DATA_HOME)
_home=$(_sysenv HOME)
STATE=${_xdg_data:-${_home:-/home/root}/.local/share}/waydroid
DONE=$STATE/luneos-gapps-registered
ID=$STATE/luneos-gapps-id
TOAST=$WAYDROID_RUN/gapps-toast
POSTED=$WAYDROID_RUN/gapps-posted

log() { echo "waydroid-gapps: $*"; }

ashell() { /usr/bin/waydroid shell -- /system/bin/sh -c "$1" 2>/dev/null; }

# The GSF id, in decimal as Google's page takes it, or nothing.
gsf_id() {
    ashell 'ANDROID_RUNTIME_ROOT=/apex/com.android.runtime ANDROID_DATA=/data ANDROID_TZDATA_ROOT=/apex/com.android.tzdata ANDROID_I18N_ROOT=/apex/com.android.i18n sqlite3 /data/data/com.google.android.gsf/databases/gservices.db "select value from main where name = \"android_id\";"' |
        tr -d '\r' | grep -E '^[0-9]+$'
}

close_notification() {
    _t=$(cat "$TOAST" 2>/dev/null)
    [ -n "$_t" ] && _wd_luna com.webos.notification/closeToast \
        "$(_wd_json toastId "$_t")" >/dev/null
    rm -f "$TOAST"
}

case "${1:-}" in
    "done")
        id=$(cat "$ID" 2>/dev/null)
        [ -n "$id" ] || exit 1
        echo "$id" > "$DONE"
        close_notification
        log "registration of $id noted"
        exit 0 ;;
    show)
        id=$(cat "$ID" 2>/dev/null)
        [ -n "$id" ] || exit 1
        # Groups of four, easier to type over.
        shown=$(echo "$id" | sed -e ':a' -e 's/\([0-9]\{4\}\)\([0-9]\)/\1 \2/' -e 'ta')
        mkdir -p "$WAYDROID_RUN"
        _wd_alert "Register with Google" \
            "Sign in on Google's page and enter this number: $shown. A computer works too, at $URL. Once Google accepts it, which can take a few hours, restart the phone." \
            "[$(_wd_json label "Open Google's page" buttonType ok \
                onclick luna://com.palm.applicationManager/launch \
                params "@$(_wd_json id "$REGISTER_APP" params "@$(_wd_json number "$shown")")"), \
$(_wd_close_button 'Not now')]"
        exit 0 ;;
    "") ;;
    *) echo "usage: $0 [show|done]" >&2; exit 2 ;;
esac

# Once for every start of Android.
started=$(systemctl show -p ActiveEnterTimestampMonotonic --value \
    waydroid-container.service 2>/dev/null)
[ -n "$started" ] && [ "$(cat "$POSTED" 2>/dev/null)" = "$started" ] && exit 0

# Only Android with Google apps has GSF.
ashell 'pm path com.google.android.gsf' | grep -q '^package:' || exit 0

# GSF checks in with Google some time after the first boot.
n=0
until id=$(gsf_id) && [ -n "$id" ]; do
    n=$((n + 1))
    [ "$n" -lt 40 ] || { log "no Google Services Framework id yet"; exit 0; }
    sleep 15
done
mkdir -p "$STATE" "$WAYDROID_RUN" && echo "$id" > "$ID"
echo "$started" > "$POSTED"

[ "$(cat "$DONE" 2>/dev/null)" = "$id" ] && exit 0

log "asking to register $id"
close_notification
r=$(_wd_luna com.webos.notification/createToast "$(_wd_json \
    sourceId Waydroid iconUrl "$WAYDROID_ICON" title "Register with Google" \
    message "Needed for Google Play." \
    onclick "@$(_wd_json appId Waydroid params "@$(_wd_json gapps show)")")")
printf '%s' "$r" | sed -n 's/.*"toastId" *: *"\([^"]*\)".*/\1/p' > "$TOAST"
exit 0
