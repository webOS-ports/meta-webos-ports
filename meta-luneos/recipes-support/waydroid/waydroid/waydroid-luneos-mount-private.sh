#!/bin/sh
# Strip shared mount propagation from the Waydroid zygotes once the container has
# booted, so that every app forked afterwards sees a mountinfo with no peer-group
# ("master:") entries. Driven by waydroid-mount-private.service.
#
# Why: on-device environment detectors flag the container's mount peer-group
# spread (many "master:" lines, from the host->container and vold storage shared
# subtrees) as an "original environment" anomaly - a hard Danger signal. Making
# the zygotes' mount namespaces recursively private removes that propagation; a
# freshly forked app then inherits a clean, private mountinfo. Existing mounts are
# kept (only propagation changes) so /storage, media and app data stay working.
#
# This must run AFTER boot_completed: vold sets up the per-user /storage shared
# mounts during boot, and we want those already present (and then made private)
# rather than privatising before they exist. USAP (the pre-forked app pool) is off
# on LuneOS Waydroid, so apps fork directly from the zygotes and inherit this.
#
# Non-persistent by nature: the propagation change lives only in the running
# zygotes, so a container restart/reboot re-runs this. Apps already running when it
# fires keep their old propagation - only later launches are covered (the detector
# targets are user-launched after boot).
set -u

CONF=/etc/default/waydroid-luneos
[ -r "$CONF" ] && . "$CONF"

MKPRIV_HOST=/usr/libexec/waydroid-luneos-mkpriv   # static target binary (built by the recipe)
MKPRIV_GUEST=/dev/.waydroid-mkpriv                 # container tmpfs; recreated each run
LXC="lxc-attach -P /var/lib/waydroid/lxc -n waydroid --clear-env --"
log() { echo "waydroid-mount-private: $*"; }

# POSIX timeout wrapper: LuneOS busybox has no "timeout" applet and there is no
# timeout(1) binary, so we cap lxc-attach (which blocks on a frozen/not-yet-up
# container) ourselves - run the command in the background, SIGKILL it after N
# seconds. The original stdin is preserved (fd 3) so the staging step can still
# feed the helper binary in; an async command would otherwise get /dev/null.
cap() {
    _to=$1; shift
    exec 3<&0
    "$@" 0<&3 &
    _cp=$!
    exec 3<&-
    ( sleep "$_to"; kill -9 "$_cp" 2>/dev/null ) 2>/dev/null &
    _kp=$!
    wait "$_cp" 2>/dev/null; _rc=$?
    kill -9 "$_kp" 2>/dev/null; wait "$_kp" 2>/dev/null
    return $_rc
}

[ "${WAYDROID_MOUNT_PRIVATE:-0}" = 1 ] || exit 0
if [ ! -r "$MKPRIV_HOST" ]; then
    log "helper binary $MKPRIV_HOST missing - nothing to do"
    exit 0
fi

# Wait (bounded) for boot_completed. This service starts alongside the session,
# but on LuneOS the container/Android come up a little after - and boot_completed
# only once the compositor surface is live - so we must keep polling THROUGH
# container startup, not bail when it is not up yet. lxc-attach blocks on a frozen
# or not-yet-up container, so each probe is timeout-capped (one tick, empty) and
# we retry. The session tie (PartOf=) makes systemd kill this loop if the session
# stops; the cap only guards against the container never booting at all.
bc=
n=0
while [ "$n" -lt 600 ]; do
    bc=$(cap 5 $LXC /system/bin/getprop sys.boot_completed 2>/dev/null | tr -d '\r')
    [ "$bc" = 1 ] && break
    sleep 3
    n=$((n + 3))
done
if [ "$bc" != 1 ]; then
    log "container did not reach boot_completed (waited ${n}s) - skipping"
    exit 0
fi

# Deliver the static helper into the container's /dev (tmpfs) and privatise each
# zygote's mount namespace from inside the container (its own nsenter + pids).
if ! cap 20 $LXC /system/bin/sh -c "cat > $MKPRIV_GUEST && chmod 0755 $MKPRIV_GUEST" < "$MKPRIV_HOST"; then
    log "could not stage helper into the container - skipping"
    exit 0
fi

out=$(cap 30 $LXC /system/bin/sh -c '
    rc=0
    for p in $(pidof zygote64) $(pidof zygote); do
        [ -n "$p" ] || continue
        if nsenter -t "$p" -m '"$MKPRIV_GUEST"' / >/dev/null 2>&1; then
            echo "zygote pid $p: private"
        else
            echo "zygote pid $p: FAILED"; rc=1
        fi
    done
    rm -f '"$MKPRIV_GUEST"' 2>/dev/null
    exit $rc
' 2>&1 | tr -d '\r')

log "$out (after ${n}s)"
