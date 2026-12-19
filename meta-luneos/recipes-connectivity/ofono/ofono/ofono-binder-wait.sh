#!/bin/sh
# Wait for the modem's IRadio slots to register on /dev/hwbinder before ofonod
# starts.
#
# ofono-binder-plugin enumerates its slots ONCE at startup and never retries.
# The vendor RIL lives in the Android container and registers asynchronously,
# so on a cold boot ofono can win the race and create only the slots that
# happen to be up. On radon (dual SIM, both cards inserted) that meant exactly
# one modem at every boot:
#
#   /etc/ofono/binder.conf   [slot1] and [slot2], both written before ofono ran
#   binder-list              IRadio/slot1 AND IRadio/slot2 registered
#   ofono at boot            only /ril_0
#   systemctl restart ofono  /ril_0 AND /ril_1, from the very same files
#
# so the user was prompted for one SIM PIN instead of two. Ordering ofono after
# luneos-device-config fixed the *config* race - the two-slot binder.conf is
# now always in place first - but not the *registration* race behind it.
#
# FuriLabs solve this on the same hardware with
#   ExecStartPre=/usr/bin/binder-wait android.hardware.radio@1.0::IRadio/slot1
# in their own ofono drop-in. binder-wait is a FuriLabs tool and not in
# upstream libgbinder, so this does the same job with binder-list, which is.
#
# The slot list is READ FROM binder.conf rather than hardcoded: that file is
# generated per device from the HAL's own advertised slots (or from
# deviceinfo_binder_slots), so this stays correct on a single-SIM device, on a
# device with no modem at all, and on anything with more than two slots.
#
# Always exits 0. A modem that never registers must not wedge the boot - ofono
# will simply come up with whatever is there, which is what happens today.
CONF=/etc/ofono/binder.conf
TIMEOUT=${OFONO_BINDER_WAIT_TIMEOUT:-30}
# Seconds to keep waiting after every slot is registered. A slot registering only means the
# RIL's HIDL service is up; some vendor RILs (Qualcomm's qcril on hammerhead) are still
# bringing the modem up for a few seconds more, and ofono's first request, sent into that
# window, is never answered: "Power request failed" 30 s later, the SIM never appears, and
# only `systemctl restart ofono` recovers. A device that needs this sets it in a drop-in;
# the default leaves every other device exactly as it was.
SETTLE=${OFONO_BINDER_WAIT_SETTLE:-0}

# luneos-device-config writes this when the device says deviceinfo_modem="false" (a Wi-Fi-only
# tablet): no RIL will ever register, and waiting for the single slot the shipped binder.conf names
# only costs the full TIMEOUT on every boot (34 s on the SM-T520, 5 Oct 2026).
if [ -e /run/luneos/no-modem ]; then
    echo "ofono-binder-wait: the device has no modem, not waiting"
    exit 0
fi

command -v binder-list >/dev/null 2>&1 || exit 0
[ -r "$CONF" ] || exit 0

# "[slot1]" / "[slot2]" section headers are the slot names the plugin will use.
slots=$(sed -n 's/^\[\(slot[0-9]\+\)\].*/\1/p' "$CONF" | sort -u)
[ -n "$slots" ] || exit 0

# An AIDL RIL (InterfaceType = aidl, written by luneos-device-config for a
# vendor such as the BraX3's) registers android.hardware.radio.modem.IRadioModem
# /slotN on /dev/binder rather than IRadio/slotN on /dev/hwbinder; waiting for
# the HIDL name there gave up after the full timeout on every boot.
DEV=/dev/hwbinder
PATTERN='IRadio/slot[0-9]+'
if grep -qiE '^[[:space:]]*InterfaceType[[:space:]]*=[[:space:]]*aidl' "$CONF"; then
    DEV=$(sed -n 's/^[[:space:]]*Device[[:space:]]*=[[:space:]]*//p' "$CONF" | head -n 1)
    [ -n "$DEV" ] || DEV=/dev/binder
    PATTERN='radio\.modem\.IRadioModem/slot[0-9]+'
fi

# binder-list can block for good: on the moto g06 (6 Dec 2026) it never
# returned from /dev/hwbinder, so this loop never got to its own timeout and
# systemd killed the whole ExecStartPre after 90 s, every 90 s. There is no
# timeout(1) in the image (busybox is built without it), so each listing gets a
# watchdog that kills it after LIST_TIMEOUT seconds, and the loop runs to a
# wall-clock deadline rather than counting rounds. The watchdog's output goes
# to /dev/null: otherwise its sleep would hold the $( ) pipe open and every
# listing would take the full LIST_TIMEOUT.
LIST_TIMEOUT=${OFONO_BINDER_WAIT_LIST_TIMEOUT:-5}
list_slots() {
    binder-list -d "$DEV" 2>/dev/null &
    lpid=$!
    ( sleep "$LIST_TIMEOUT"; kill -9 "$lpid" 2>/dev/null ) >/dev/null 2>&1 &
    wpid=$!
    wait "$lpid" 2>/dev/null
    kill "$wpid" 2>/dev/null
}

start=$(date +%s)
while [ $(( $(date +%s) - start )) -lt "$TIMEOUT" ]; do
    have=$(list_slots | grep -oE "$PATTERN" | sed 's|.*/||' | sort -u)
    missing=
    for s in $slots; do
        echo "$have" | grep -qx "$s" || missing="$missing $s"
    done
    if [ -z "$missing" ]; then
        echo "ofono-binder-wait: all slots registered:$(echo $slots | sed 's/^/ /')"
        if [ "$SETTLE" -gt 0 ]; then
            echo "ofono-binder-wait: letting the RIL settle for ${SETTLE}s"
            sleep "$SETTLE"
        fi
        exit 0
    fi
    sleep 1
done

echo "ofono-binder-wait: giving up after ${TIMEOUT}s; still missing:$missing"
exit 0
