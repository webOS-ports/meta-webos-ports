#!/bin/sh
# Share some of the LuneOS media folders with Android.
#
#   waydroid-luneos-shares sync      share them with the running Android
#   waydroid-luneos-shares mount     share them (idempotent)
#   waydroid-luneos-shares umount    stop sharing them
#   waydroid-luneos-shares status    list what is shared, exit 1 if nothing
#
# Each folder below in /media/internal is mounted over the folder of the same
# purpose in Android's shared storage, so a file saved on one side is there on
# the other:
#
#   /media/internal/downloads   Download
#   /media/internal/pictures    Pictures
#   /media/internal/music       Music
#   /media/internal/documents   Documents
#
# downloads and music are the names LuneOS has used since webOS; pictures and
# documents follow them. Never the whole of /media/internal: it holds
# .cryptofs, and the folders of every LuneOS app.
#
# Mounted with bindfs rather than bind mounts, for the owners. Host files belong
# to root, and Android's storage stack (MediaProvider's FUSE daemon) reaches the
# lower filesystem as media_rw, uid 1023 - Waydroid shares the host's uids, it
# maps none. bindfs shows the host files to Android as media_rw's, and creates
# whatever Android writes as root, so LuneOS apps can still read and delete it.
# Idmapped mounts would do the same without FUSE, but they need Linux 5.12 and
# the Halium kernels go from 3.4 to 5.10.
#
# Only once Android has booted, and again after every start of the container.
# Android's vold bind mounts /data/media into each storage view
# (/mnt/pass_through/... and the rest) without MS_REC, so a share mounted
# before that is in /data/media/0 but missing from every view apps see: an
# empty Download in Android although the files are there. One mounted after
# it reaches all the views through mount propagation. Measured on a Brax3:
# mounted before the container started, /sdcard/Download was empty; mounted
# while Android ran, both sides saw each other's files. "sync" does that,
# from the launcher once Android is up, remounting when the container has
# started again since. Android also creates its storage folders on its first
# boot, so before that there is nothing to mount over at all.
set -u

# Android's /data is per user, in Waydroid's xdg_data_home for the session.
# The session is a system unit, so that comes from systemd's own environment:
# /home/root on LuneOS (webos-global.conf), not root's /root from passwd.
_sysenv() { systemctl show-environment 2>/dev/null | sed -n "s/^$1=//p"; }
_xdg_data=$(_sysenv XDG_DATA_HOME)
_home=$(_sysenv HOME)
WAYDROID_USER_STATE=${WAYDROID_USER_STATE:-${_xdg_data:-${_home:-/home/root}/.local/share}/waydroid}
DATA=$WAYDROID_USER_STATE/data/media/0
HOST=/media/internal
SHARES="downloads:Download pictures:Pictures music:Music documents:Documents"

STAMP=/run/waydroid-luneos/shares.stamp

log() { echo "waydroid-shares: $*"; }

is_mounted() {
    grep -qs " $1 fuse" /proc/mounts
}

share() {
    bindfs --force-user=1023 --force-group=1023 --perms=ug+rwX \
        --create-as-mounter --create-with-perms=u=rwD,g=rwD,o=rD \
        --chown-ignore --chgrp-ignore --chmod-ignore -o "$3" "$1" "$2"
}

do_mount() {
    command -v bindfs >/dev/null 2>&1 || { log "bindfs is not installed"; return 0; }
    [ -d "$DATA" ] || { log "Android has not created its storage yet"; return 0; }
    rc=0
    for s in $SHARES; do
        src="$HOST/${s%%:*}"
        dst="$DATA/${s#*:}"
        is_mounted "$dst" && continue
        mkdir -p "$src" || { rc=1; continue; }
        if [ -d "$dst" ]; then
            # What Android saved there before the folder was shared would be
            # hidden under the mount: move it across first. A name that exists
            # on both sides is left where it is, and stays hidden until the
            # share is taken away again.
            for f in "$dst"/* "$dst"/.[!.]*; do
                [ -e "$f" ] || continue
                mv -n "$f" "$src/" 2>/dev/null
                [ -e "$f" ] && log "kept $f in Android: $src has one of that name"
            done
        else
            mkdir -p "$dst" && chown 1023:1023 "$dst" && chmod 0770 "$dst" ||
                { rc=1; continue; }
        fi
        # Android creates its files 0600; LuneOS gets them readable. A name
        # kept back above leaves the folder non-empty, which FUSE 2 refuses
        # without "nonempty" (FUSE 3 has no such option, and allows it).
        if share "$src" "$dst" allow_other 2>/dev/null ||
                share "$src" "$dst" allow_other,nonempty; then
            log "shared $src as ${s#*:}"
        else
            log "could not share $src"
            rc=1
        fi
    done
    return $rc
}

do_umount() {
    rc=0
    for s in $SHARES; do
        dst="$DATA/${s#*:}"
        is_mounted "$dst" || continue
        umount "$dst" 2>/dev/null || umount -l "$dst" || rc=1
    done
    return $rc
}

do_status() {
    any=1
    for s in $SHARES; do
        dst="$DATA/${s#*:}"
        if is_mounted "$dst"; then
            echo "$HOST/${s%%:*} -> ${s#*:}"
            any=0
        fi
    done
    return $any
}

# Shares mounted since the container last started, or mounted again now.
do_sync() {
    started=$(systemctl show -p ActiveEnterTimestampMonotonic --value \
        waydroid-container.service 2>/dev/null)
    case "$started" in ""|0) return 0 ;; esac
    if [ "$(cat "$STAMP" 2>/dev/null)" = "$started" ] && do_status >/dev/null; then
        return 0
    fi
    do_umount
    do_mount || return 1
    mkdir -p "${STAMP%/*}" && echo "$started" > "$STAMP"
}

case "${1:-}" in
    sync) do_sync ;;
    mount) do_mount ;;
    umount) do_umount ;;
    status) do_status ;;
    *) echo "usage: $0 sync|mount|umount|status" >&2; exit 2 ;;
esac
