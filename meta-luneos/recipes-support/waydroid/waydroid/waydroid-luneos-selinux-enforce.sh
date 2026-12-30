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

# Wait (bounded) for the container to report boot_completed. lxc-attach blocks
# on a FROZEN container, so cap each probe with timeout - a frozen or not-yet-up
# container then just costs one tick, and we keep polling until it is thawed and
# booted (or the budget runs out, leaving it permissive).
bc=
n=0
while [ "$n" -lt 180 ]; do
    bc=$(timeout 5 lxc-attach -P /var/lib/waydroid/lxc -n waydroid --clear-env -- \
            /system/bin/getprop sys.boot_completed 2>/dev/null | tr -d '\r')
    [ "$bc" = 1 ] && break
    sleep 1
    n=$((n + 1))
done

if [ "$bc" != 1 ]; then
    log "container did not reach boot_completed in ${n}s - staying permissive"
    exit 0
fi

if echo 1 > "$ENF" 2>/dev/null; then
    log "enforcing (container booted after ${n}s)"
else
    log "could not write $ENF - staying permissive"
fi
