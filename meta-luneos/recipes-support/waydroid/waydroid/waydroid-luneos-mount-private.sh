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

[ "${WAYDROID_MOUNT_PRIVATE:-0}" = 1 ] || exit 0
if [ ! -r "$MKPRIV_HOST" ]; then
    log "helper binary $MKPRIV_HOST missing - nothing to do"
    exit 0
fi

# Wait (bounded) for boot_completed. lxc-attach blocks on a FROZEN container, so
# cap each probe with timeout; a frozen/not-yet-up container then costs one tick.
bc=
n=0
while [ "$n" -lt 180 ]; do
    bc=$(timeout -s KILL 5 $LXC /system/bin/getprop sys.boot_completed 2>/dev/null | tr -d '\r')
    [ "$bc" = 1 ] && break
    sleep 1
    n=$((n + 1))
done
if [ "$bc" != 1 ]; then
    log "container did not reach boot_completed in ${n}s - skipping"
    exit 0
fi

# Deliver the static helper into the container's /dev (tmpfs) and privatise each
# zygote's mount namespace from inside the container (its own nsenter + pids).
if ! timeout -s KILL 20 $LXC /system/bin/sh -c "cat > $MKPRIV_GUEST && chmod 0755 $MKPRIV_GUEST" < "$MKPRIV_HOST"; then
    log "could not stage helper into the container - skipping"
    exit 0
fi

out=$(timeout -s KILL 30 $LXC /system/bin/sh -c '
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
