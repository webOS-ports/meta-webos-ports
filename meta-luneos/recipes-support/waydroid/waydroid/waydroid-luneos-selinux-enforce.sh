#!/bin/sh
# Flip SELinux to enforcing once the Waydroid container has finished booting, and
# back to permissive when it stops. Driven by waydroid-selinux-enforce.service.
#
# The policy is loaded permissive by waydroid-luneos-prepare (setup_selinux); the
# container MUST boot permissive because a process forked before boot_completed
# aborts on the invisible binder MLS/credentials path. Only once Android reports
# boot_completed - so every process has forked under a fully laid-out policy - is
# it safe to enforce. On stop we drop back to permissive so that a container
# restart (which reuses the global kernel enforce state) boots permissive again
# instead of coming up straight into enforcing and hanging.
set -u

CONF=/etc/default/waydroid-luneos
[ -r "$CONF" ] && . "$CONF"

SL=/dev/.slload
ENF="$SL/enforce"
log() { echo "waydroid-selinux-enforce: $*"; }

# POSIX timeout wrapper: LuneOS busybox has no "timeout" applet and there is no
# timeout(1) binary, so cap lxc-attach (which blocks on a frozen/not-yet-up
# container) ourselves - run in the background, SIGKILL after N seconds.
cap() {
    _to=$1; shift
    "$@" &
    _cp=$!
    ( sleep "$_to"; kill -9 "$_cp" 2>/dev/null ) 2>/dev/null &
    _kp=$!
    wait "$_cp" 2>/dev/null; _rc=$?
    kill -9 "$_kp" 2>/dev/null; wait "$_kp" 2>/dev/null
    return $_rc
}

case "${1:-start}" in
    stop)
        [ -w "$ENF" ] && echo 0 > "$ENF" 2>/dev/null
        log "permissive (container stopping)"
        exit 0
        ;;
esac

[ "${WAYDROID_SELINUX:-0}" = 1 ] || exit 0
if [ "${WAYDROID_SELINUX_ENFORCE:-0}" != 1 ]; then
    log "WAYDROID_SELINUX_ENFORCE not set - staying permissive"
    exit 0
fi
if [ ! -w "$ENF" ]; then
    log "no selinuxfs enforce node at $ENF - is the policy loaded? staying permissive"
    exit 0
fi

# Wait (bounded) for boot_completed. This service starts alongside the session,
# but on LuneOS the container/Android come up a little after - and boot_completed
# only once the compositor surface is live - so we must keep polling THROUGH
# container startup, not bail when it is not up yet. lxc-attach blocks on a frozen
# or not-yet-up container, so each probe is timeout-capped (one tick, empty) and
# we retry. The session tie (PartOf=) makes systemd stop this (running ExecStop ->
# permissive) if the session stops; the cap only guards against a never-booting
# container.
bc=
n=0
while [ "$n" -lt 600 ]; do
    bc=$(cap 5 lxc-attach -P /var/lib/waydroid/lxc -n waydroid --clear-env -- \
            /system/bin/getprop sys.boot_completed 2>/dev/null | tr -d '\r')
    [ "$bc" = 1 ] && break
    sleep 3
    n=$((n + 3))
done

if [ "$bc" != 1 ]; then
    log "container did not reach boot_completed (waited ${n}s) - staying permissive"
    exit 0
fi

if echo 1 > "$ENF" 2>/dev/null; then
    log "enforcing (container booted after ${n}s)"
else
    log "could not write $ENF - staying permissive"
fi
