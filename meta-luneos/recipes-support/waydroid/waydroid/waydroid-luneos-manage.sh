# Restart, reinstall or remove Android. Sourced by waydroid-luneos-app, after
# waydroid-luneos-download, whose alert and toast helpers it uses.
#
# Every step is a relaunch of Waydroid with {"manage": <step>}, for the reason
# waydroid-luneos-download gives: an alert's button can only answer that way.
#
#   menu                 the three choices, offered when Android does not start
#   restart              stop and start the container, then carry on launching
#   reinstall            ask first; keeps the Android apps and their data
#   reinstall-confirm    remove the images, then ask which Android to install
#   remove               ask first
#   remove-confirm       remove Android, its apps and all their data
#
# Defines waydroid_luneos_manage <SAM params>, which returns
#   0  carry on with the launch
#   1  this launch is done

# Android's /data and the rest of the session state, kept in Waydroid's
# xdg_data_home for the session rather than in /var/lib/waydroid. The session
# is a system unit, so that comes from systemd's own environment: /home/root
# on LuneOS (webos-global.conf), not root's /root from passwd. Reinstalling
# keeps it; removing takes it away.
_wd_sysenv() { systemctl show-environment 2>/dev/null | sed -n "s/^$1=//p"; }
_wd_xdg_data=$(_wd_sysenv XDG_DATA_HOME)
_wd_home=$(_wd_sysenv HOME)
WAYDROID_USER_STATE=${WAYDROID_USER_STATE:-${_wd_xdg_data:-${_wd_home:-/home/root}/.local/share}/waydroid}

_wd_manage_button() {
    _wd_button_params "$1" "$2" "$(_wd_json manage "$3")"
}

# Offered when Android did not start, and to anything that relaunches Waydroid
# with {"manage": "menu"}.
waydroid_luneos_manage_menu() {
    _wd_alert "${1:-Waydroid}" "${2:-What should Waydroid do?}" \
"[$(_wd_manage_button 'Restart Android' "" restart), \
$(_wd_manage_button 'Reinstall Android' "" reinstall), \
$(_wd_manage_button 'Remove Android' cancel remove), \
$(_wd_close_button Cancel)]"
}

# Stops Android and checks that nothing of it is still mounted below
# /var/lib/waydroid or the user state, so that removing files there cannot reach through a mount
# into something else - the shared folders above all, which are the user's
# own files in /media/internal. The images folder may be a bind mount by
# design (bind_images in waydroid-luneos-prepare), and only its contents are
# ever removed.
_wd_stop_android() {
    systemctl stop waydroid-luneos-session.service waydroid-container.service \
        >/dev/null 2>&1
    /usr/libexec/waydroid-luneos-shares umount
    _left=$(awk -v w="$WAYDROID_WORK/" -v u="$WAYDROID_USER_STATE/" \
        -v i="$WAYDROID_WORK/images" \
        '(index($2, w) == 1 || index($2, u) == 1) && $2 != i { print $2 }' /proc/mounts)
    if [ -n "$_left" ]; then
        log "still mounted, removing nothing: $_left"
        _wd_toast "Android is still running. Restart the phone and try again."
        return 1
    fi
    return 0
}

# Everything "waydroid init" makes, but not the Android user data, and not
# overlay/: packages such as waydroid-fdroid install their files there, and
# waydroid-luneos-prepare puts back what it writes there on every start.
_wd_remove_system() {
    _wd_stop_android || return 1
    if [ -d "$WAYDROID_WORK/images" ]; then
        find "$WAYDROID_WORK/images" -mindepth 1 -maxdepth 1 -exec rm -rf {} +
        rmdir "$WAYDROID_WORK/images" 2>/dev/null
    fi
    rm -rf "$WAYDROID_WORK/custom_images" "$WAYDROID_WORK/overlay_rw" \
        "$WAYDROID_WORK/overlay_work" "$WAYDROID_WORK/lxc" \
        "$WAYDROID_WORK/host-permissions"
    rm -f "$WAYDROID_WORK/waydroid.cfg" "$WAYDROID_WORK/waydroid_base.prop" \
        "$WAYDROID_WORK/luneos-microg"
    # Empty once the container is down; rmdir rather than rm -r, so that a
    # rootfs still mounted against the check above stays untouched.
    rmdir "$WAYDROID_WORK/rootfs" 2>/dev/null
    log "removed the Android images"
}

# The launcher entries made for the Android apps (0005), and SAM told.
_wd_remove_app_entries() {
    _apps=/media/cryptofs/apps/usr/palm/applications
    _ids=""
    for _d in "$_apps"/waydroid.*; do
        [ -d "$_d" ] || continue
        rm -rf "$_d"
        _ids="$_ids ${_d##*/}"
    done
    [ -n "$_ids" ] || return 0
    _wd_luna com.webos.service.applicationmanager/scanApp \
        "$(python3 -I -c 'import json, sys; print(json.dumps({"appIds": sys.argv[1:]}))' $_ids)" \
        >/dev/null || systemctl restart sam.service
    log "removed the launcher entries:$_ids"
}

waydroid_luneos_manage() {
    _step=$(_wd_param "${1:-}" manage)
    [ -n "$_step" ] || return 0
    mkdir -p "$WAYDROID_RUN"

    case "$_step" in
        menu)
            waydroid_luneos_manage_menu
            return 1 ;;
        restart)
            log "restarting Android"
            _wd_toast "Restarting Android" light
            systemctl stop waydroid-luneos-session.service \
                waydroid-container.service >/dev/null 2>&1
            # Carries on into the launch, which starts both again.
            return 0 ;;
        reinstall)
            _wd_alert "Reinstall Android?" \
                "Android is downloaded again, and you choose which one. Your Android apps and their data stay." \
                "[$(_wd_manage_button Reinstall ok reinstall-confirm), \
$(_wd_close_button Cancel)]"
            return 1 ;;
        reinstall-confirm)
            _wd_remove_system || return 1
            # Not initialised any more: the launch goes on to ask which
            # Android to install.
            return 0 ;;
        remove)
            # -x: not the shared folders or Android's mounted rootfs.
            _size=$(du -shcx "$WAYDROID_WORK" "$WAYDROID_USER_STATE" 2>/dev/null |
                tail -n 1 | cut -f1 | sed 's/\([KMGT]\)$/ \1B/')
            _wd_alert "Remove Android?" \
                "Removes Android and all Android apps with their data${_size:+ ($_size)}. Files in the shared folders stay." \
                "[$(_wd_manage_button Remove cancel remove-confirm), \
$(_wd_close_button Cancel)]"
            return 1 ;;
        remove-confirm)
            _wd_remove_system || return 1
            rm -rf "$WAYDROID_USER_STATE" "$WAYDROID_WORK/waydroid.prop"
            _wd_remove_app_entries
            log "removed Android"
            _wd_toast "Android has been removed. Tap Waydroid to install it again."
            return 1 ;;
    esac
    return 0
}
