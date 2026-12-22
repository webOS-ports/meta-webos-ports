# First start: the Android download, asked about before it starts and shown
# while it runs. Sourced by waydroid-luneos-app, not executed.
#
# "waydroid init" fetches the Android system and vendor images from the OTA
# channel - on arm64 that is about 950 MB to download and 2 GB once unpacked -
# and it used to do so the moment the icon was tapped, with nothing on screen
# for the ten minutes or more it takes. Now:
#
#   1. a tap asks which Android to install: the standard LineageOS image, the
#      same with microG, the image with Google apps, or a system.img and
#      vendor.img the user copied to the waydroid folder on the phone
#   2. a choice relaunches Waydroid with {"download": "plan", "system": ...};
#      that asks Waydroid what it would download ("waydroid init --plan") and
#      puts it to the user as an alert: the download size, the storage it
#      needs while it installs, and whether that is over mobile data
#   3. "Download" relaunches Waydroid with {"download": "accept"}, which starts
#      waydroid-luneos-init.service; luna-downloadmgr does the transfer, and
#      the notification list carries its progress (tools/helpers/luna.py)
#   4. a tap while it runs - on the icon or on that notification - says how far
#      it has got, with a button to stop it ({"download": "cancel"})
#
# The answer comes back as a relaunch because there is no other way for it to
# arrive: an alert's button is a luna call that the shell makes on its own
# behalf, and nothing tells whoever posted the alert that it was pressed.
# Relaunching with parameters is the call that reaches this script.
#
# Defines waydroid_luneos_first_start <SAM params>, which returns
#   0  Waydroid is initialised: carry on and show Android
#   1  it is not, and this launch is done - the user has been asked, or told
#      why it cannot go ahead, or the download was stopped

WAYDROID_WORK=${WAYDROID_WORK:-/var/lib/waydroid}
WAYDROID_RUN=${WAYDROID_RUN:-/run/waydroid-luneos}
WAYDROID_INIT_UNIT=waydroid-luneos-init.service
WAYDROID_APPMGR=luna://com.webos.applicationManager/launch
WAYDROID_ICON=/usr/palm/applications/Waydroid/icon.png

# What Waydroid itself means by initialised (initializer.is_initialized): a
# config and a rootfs. The config alone is not it - init writes that before it
# downloads anything, so a download that failed or was stopped leaves one
# behind with no images under it.
waydroid_initialised() {
    [ -f "$WAYDROID_WORK/waydroid.cfg" ] && [ -d "$WAYDROID_WORK/rootfs" ]
}

# Every payload is built by json.dumps, never pasted together: an error text
# from the download, or a path, can carry a quote.
#
#   _wd_json key value [key value ...]
#
# A value written as @<json> is inserted as JSON rather than as a string.
_wd_json() {
    python3 -I -c '
import json, sys
a = sys.argv[1:]
print(json.dumps({k: json.loads(v[1:]) if v.startswith("@") else v
                  for k, v in zip(a[::2], a[1::2])}))' "$@"
}

# One field of a JSON file, or nothing.
_wd_field() {
    python3 -I -c '
import json, sys
try:
    with open(sys.argv[1]) as f:
        v = json.load(f).get(sys.argv[2])
except (OSError, ValueError, AttributeError):
    v = None
print("" if v is None else v)' "$1" "$2"
}

_wd_luna() { luna-send -n 1 "luna://$1" "$2" 2>/dev/null; }

# _wd_toast <message> [light]
_wd_toast() {
    _wd_luna com.webos.notification/createToast "$(_wd_json \
        sourceId Waydroid iconUrl "$WAYDROID_ICON" title Waydroid \
        message "$1" type "${2:-standard}")" \
        >/dev/null
}

# A button that relaunches Waydroid with {"download": <answer>}.
_wd_button() {
    _wd_button_params "$1" "$2" "$(_wd_json download "$3")"
}

# A button that relaunches Waydroid with the given parameters (JSON).
#
# The shell colours a button by its type, as the webOS guidelines do: "ok"
# green for the positive answer to a question, "cancel" red for a
# destructive one, no type the default grey - for choices, and for "Not
# now" or "Cancel", which only close the alert. notificationmgr refuses any
# other type, so grey is the key left out.
_wd_button_params() {
    if [ -n "$2" ]; then
        _wd_json label "$1" buttonType "$2" onclick "$WAYDROID_APPMGR" \
            params "@$(_wd_json id Waydroid params "@$3")"
    else
        _wd_json label "$1" onclick "$WAYDROID_APPMGR" \
            params "@$(_wd_json id Waydroid params "@$3")"
    fi
}

# A grey button that only closes the alert.
_wd_close_button() { _wd_json label "$1"; }

# _wd_alert <title> <message> <buttons as a JSON array>
#
# One alert at a time: tapping the icon twice would otherwise stack two of the
# same question, so whatever this posted last is taken away first.
_wd_alert() {
    _id=$(cat "$WAYDROID_RUN/alert" 2>/dev/null)
    [ -n "$_id" ] && _wd_luna com.webos.notification/closeAlert \
        "$(_wd_json alertId "$_id")" >/dev/null
    _r=$(_wd_luna com.webos.notification/createAlert "$(_wd_json \
        sourceId Waydroid title "$1" message "$2" buttons "@$3")")
    printf '%s' "$_r" | sed -n 's/.*"alertId" *: *"\([^"]*\)".*/\1/p' \
        > "$WAYDROID_RUN/alert"
}

# What "waydroid init --plan" gave as the reason it failed, from its output: the
# last line that names an error, without the time and level before it.
_wd_plan_error() {
    sed 's/\x1b\[[0-9;]*m//g' "$1" 2>/dev/null |
        sed -n 's/^.*\(ERROR\|[A-Za-z]*Error\): *//p' | tail -n 1
}

_wd_offline() {
    _wd_luna com.palm.connectionmanager/getStatus '{}' |
        grep -q '"isInternetConnectionAvailable" *: *false'
}

# That reason as something the user can act on. Only a phone that is offline is
# told to connect: the other failures looked the same, and sent people with
# good Wi-Fi looking for a fault that was not theirs.
_wd_plan_message() {
    if _wd_offline; then
        echo "Waydroid downloads Android the first time it starts. Connect to the internet and try again."
        return
    fi
    case "$1" in
        *"OTA channel: "*)
            _f=${1#*OTA channel: }
            _f=${_f%%,*}
            echo "Android isn't available to download for this phone right now (${_f##*/}). Try again later." ;;
        "") echo "Waydroid couldn't check the Android download. Try again." ;;
        *) echo "Waydroid couldn't check the Android download: $1" ;;
    esac
}

# Puts the download of one system type to the user.
#
#   _wd_ask VANILLA|MICROG|GAPPS
#
#   0  there is nothing to download (pre-installed images): go ahead
#   1  the user has been asked, or told why it cannot happen
_wd_ask() {
    _sys=$1
    _plan=$WAYDROID_RUN/plan.json
    rm -f "$_plan"
    # Working this out takes a while on a phone - a Python start, the two
    # channels and a look inside each zip - so say something is happening.
    _wd_toast "Checking what Android needs to download" light
    # The vendor type the machine asks for, as waydroid-luneos-init.service
    # passes it to the real "waydroid init".
    # shellcheck source=/dev/null
    _vt=$( [ -r /etc/default/waydroid-luneos ] && . /etc/default/waydroid-luneos
           echo "${WAYDROID_VENDOR_TYPE:-}")
    if ! WAYDROID_VENDOR_TYPE=$_vt \
            /usr/bin/waydroid init --plan "$_plan" -s "$(_wd_ota_type "$_sys")" \
            >"$WAYDROID_RUN/plan.log" 2>&1 ||
            [ ! -s "$_plan" ]; then
        _why=$(_wd_plan_error "$WAYDROID_RUN/plan.log")
        log "could not work out the download: ${_why:-no reason given}"
        _wd_toast "$(_wd_plan_message "$_why")"
        return 1
    fi

    # The plan and the network status, turned into what the alert says.
    # Printed as shell assignments, each value quoted by shlex.
    _net=$(_wd_luna com.palm.connectionmanager/getStatus '{}')
    eval "$(python3 -I - "$_plan" "$_net" <<'EOF'
import json, shlex, sys

def size(n):
    if n >= 10**9:
        return "{:.1f} GB".format(n / 10**9)
    return "{} MB".format(max(1, round(n / 10**6)))

with open(sys.argv[1]) as f:
    plan = json.load(f)
try:
    net = json.loads(sys.argv[2])
except ValueError:
    net = {}
known = all(f.get("unpacked") is not None for f in plan["files"])
space = plan["space"]
worst = max(space, key=lambda s: s["needed"]) if space else None
short = [s for s in space if s["needed"] > s["free"]]
mobile = (net.get("wan", {}).get("connected") is True and
          net.get("wifi", {}).get("state") != "connected")
out = {
    "WD_BYTES": str(plan["download"]),
    "WD_SIZE": size(plan["download"]),
    "WD_NEED": size(worst["needed"]) if worst and known else "",
    "WD_SHORT": ("{} free in {}, {} needed".format(
        size(short[0]["free"]), short[0]["path"], size(short[0]["needed"]))
        if short else ""),
    "WD_MOBILE": "1" if mobile else "",
}
for k, v in out.items():
    print("{}={}".format(k, shlex.quote(v)))
EOF
)" || return 1

    [ "$WD_BYTES" -gt 0 ] 2>/dev/null || return 0

    if [ -n "$WD_SHORT" ]; then
        log "not enough room for Android: $WD_SHORT"
        _wd_toast "Android needs more storage: $WD_SHORT. Free some space and try again."
        return 1
    fi

    _msg="Android is a $WD_SIZE download${WD_NEED:+ and takes about $WD_NEED of storage}."
    case "$_sys" in
        MICROG) _msg="$_msg microG adds $MICROG_SIZE once Android starts." ;;
        GAPPS) _msg="$_msg Google Play also needs this phone registered with Google; Waydroid shows how after the first start." ;;
    esac
    [ -n "$WD_MOBILE" ] &&
        _msg="$_msg You're on mobile data."
    log "asking before downloading $WD_SIZE ($_sys)"
    _wd_alert "Download Android?" "$_msg" "[$(_wd_button_params Download ok \
"$(_wd_json download accept system "$_sys")"), \
$(_wd_close_button 'Not now')]"
    return 1
}

# The OTA system type behind a choice: microG goes on the standard image.
_wd_ota_type() {
    case "$1" in
        GAPPS) echo GAPPS ;;
        *) echo VANILLA ;;
    esac
}

MICROG_SIZE="115 MB"

# Images the user copied to the phone for Waydroid to use instead of a
# download: system.img and vendor.img, side by side, in this folder.
WAYDROID_USER_IMAGES=${WAYDROID_USER_IMAGES:-/media/internal/waydroid}
# Where they are moved to. Waydroid takes images found here as preinstalled
# (0025), and it is on the same storage as the rest of /var/lib/waydroid.
WAYDROID_CUSTOM_IMAGES=$WAYDROID_WORK/custom_images
# Present while the user wants microG; the launcher installs it once Android
# has booted. See waydroid-luneos-microg.
WAYDROID_MICROG_MARK=$WAYDROID_WORK/luneos-microg

_wd_user_images() {
    [ -f "$WAYDROID_USER_IMAGES/system.img" ] &&
        [ -f "$WAYDROID_USER_IMAGES/vendor.img" ]
}

# Which Android to install. Each choice relaunches Waydroid with it.
_wd_choose() {
    _b="$(_wd_button_params Standard "" "$(_wd_json download plan system VANILLA)"), \
$(_wd_button_params 'Standard with microG' "" "$(_wd_json download plan system MICROG)"), \
$(_wd_button_params 'With Google apps' "" "$(_wd_json download plan system GAPPS)")"
    _msg="Choose the Android for your Android apps. Standard has no Google apps; microG adds free stand-ins for Google's services; Google apps include Google Play."
    if _wd_user_images; then
        _b="$_b, $(_wd_button_params 'My own images' "" "$(_wd_json download custom)")"
        _msg="$_msg My own images takes system.img and vendor.img from the waydroid folder."
    else
        _msg="$_msg For your own images, put system.img and vendor.img in a folder named waydroid."
    fi
    log "asking which Android to install"
    _wd_alert "Install Android" "$_msg" "[$_b, $(_wd_close_button 'Not now')]"
}

# Moves the user's images into place, for "waydroid init" to find them.
#
#   0  they are in place
#   1  they are not, and the user has been told why
_wd_take_user_images() {
    if ! _wd_user_images; then
        _wd_toast "Put system.img and vendor.img in the waydroid folder and try again."
        return 1
    fi
    mkdir -p "$WAYDROID_CUSTOM_IMAGES" || return 1
    # A move within the same filesystem, which /media/internal and /var are
    # on every device so far: no copy of several gigabytes, no room needed.
    for _i in system vendor; do
        if ! mv -f "$WAYDROID_USER_IMAGES/$_i.img" "$WAYDROID_CUSTOM_IMAGES/$_i.img"; then
            log "could not move $_i.img"
            _wd_toast "Moving $_i.img from the waydroid folder stopped. Free some space and try again."
            return 1
        fi
    done
    log "using the images from $WAYDROID_USER_IMAGES"
    return 0
}

# Where a download that is already running has got.
_wd_status() {
    _s=$WAYDROID_RUN/download.json
    case "$(_wd_field "$_s" state)" in
        extracting) _msg="Android has been downloaded and is being installed." ;;
        downloading)
            _total=$(_wd_field "$_s" total)
            _msg="Downloading Android: $(_wd_field "$_s" percent)% of $(
                python3 -I -c 'import sys; n = int(sys.argv[1] or 0)
print("{:.1f} GB".format(n / 10**9) if n >= 10**9 else
      "{} MB".format(max(1, round(n / 10**6))))' "$_total")." ;;
        *) _msg="Getting Android ready." ;;
    esac
    # Once it is unpacking there is no download left to stop.
    if [ "$(_wd_field "$_s" state)" = extracting ]; then
        _wd_alert "Waydroid" "$_msg" "[$(_wd_close_button OK)]"
        return
    fi
    _wd_alert "Waydroid" "$_msg" "[$(_wd_button 'Stop download' cancel cancel), \
$(_wd_close_button 'Keep going')]"
}

# One field of SAM's launch parameters, if it is one of the allowed words.
#
#   _wd_param <params> <key>
_wd_param() {
    python3 -I -c '
import json, re, sys
try:
    v = json.loads(sys.argv[1] or "{}").get(sys.argv[2], "")
except (ValueError, AttributeError):
    v = ""
print(v if isinstance(v, str) and re.fullmatch(r"[A-Za-z-]*", v) else "")' "$1" "$2"
}

waydroid_luneos_first_start() {
    waydroid_initialised && return 0
    mkdir -p "$WAYDROID_RUN"

    _answer=$(_wd_param "${1:-}" download)
    _system=$(_wd_param "${1:-}" system)
    case "$_system" in VANILLA|MICROG|GAPPS) ;; *) _system="" ;; esac
    _running=""
    [ "$(systemctl show -p ActiveState --value "$WAYDROID_INIT_UNIT" \
        2>/dev/null)" = activating ] && _running=1

    if [ "$_answer" = cancel ]; then
        if [ -n "$_running" ]; then
            log "stopping the Android download"
            # The SIGTERM makes "waydroid init" cancel its downloadmgr ticket.
            systemctl stop "$WAYDROID_INIT_UNIT"
            _wd_toast "Stopped downloading Android."
        fi
        return 1
    fi

    _args=""
    if [ -n "$_running" ]; then
        # Started by an earlier launch, which SAM may since have ended. Say
        # how far it is, then wait for it like the launch that started it:
        # starting a oneshot that is already starting joins that job.
        _wd_status
    else
        # Only one question at a time: a second tap while the first is still
        # working out the plan would ask twice.
        exec 9> "$WAYDROID_RUN/plan.lock"
        flock -n 9 || return 1
        # Images from an earlier choice would win over this one: Waydroid
        # looks at custom_images first, also when it plans.
        case "$_answer" in
            plan|accept) rm -rf "$WAYDROID_CUSTOM_IMAGES" ;;
        esac
        case "$_answer:$_system" in
            plan:?*)
                _wd_ask "$_system" || return 1
                # Nothing to download - pre-installed images. Straight on.
                ;;
            accept:?*) ;;
            custom:*)
                _wd_take_user_images || return 1
                _system=CUSTOM
                ;;
            *)
                # A machine with preinstalled images has nothing to choose.
                if [ -n "$(ls /usr/share/waydroid-extra/images/system.img \
                        /etc/waydroid-extra/images/system.img 2>/dev/null)" ]; then
                    _system=PREINSTALLED
                else
                    _wd_choose
                    return 1
                fi
                ;;
        esac
        exec 9>&-
        [ "$_system" = CUSTOM ] || rm -rf "$WAYDROID_CUSTOM_IMAGES"
        if [ "$_system" = MICROG ]; then
            touch "$WAYDROID_MICROG_MARK"
        else
            rm -f "$WAYDROID_MICROG_MARK"
        fi
        case "$_system" in VANILLA|MICROG|GAPPS) _args="-s $(_wd_ota_type "$_system")" ;; esac
        printf 'WAYDROID_INIT_ARGS=%s\n' "$_args" > "$WAYDROID_RUN/init.env"
    fi

    # A state file left by an earlier run would otherwise be read as this
    # run's outcome when this one fails before the download starts.
    [ -n "$_running" ] || rm -f "$WAYDROID_RUN/download.json"
    log "installing Android through $WAYDROID_INIT_UNIT${_args:+ ($_args)}"
    if systemctl start "$WAYDROID_INIT_UNIT" && waydroid_initialised; then
        log "initialised"
        return 0
    fi

    _err=$(_wd_field "$WAYDROID_RUN/download.json" error)
    log "initialisation failed${_err:+: $_err}"
    case "$_err" in
        # Stopped on purpose; that launch has said so already.
        "Download stopped") ;;
        "") _wd_toast "Android's download stopped. Check the internet connection and try again." ;;
        *) _wd_toast "Installing Android stopped: $_err. Try again." ;;
    esac
    return 1
}
