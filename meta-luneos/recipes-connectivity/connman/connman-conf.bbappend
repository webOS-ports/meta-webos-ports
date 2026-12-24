# Copyright (c) 2017-2024 LG Electronics, Inc.

FILESEXTRAPATHS:prepend := "${THISDIR}/${BPN}:"

EXTENDPRAUTO:append = "webos4"

# oe-core's connman-conf.bb sets no PR. Without one here, a rebuilt package
# carries the same version as the installed one and opkg won't upgrade it.
# Bump it whenever main.conf or the files below change what is built.
PR = "r7"

SRC_URI += " \
    file://main.conf \
"

inherit webos_systemd
WEBOS_SYSTEMD_SERVICE = "connman.service"
WEBOS_SYSTEMD_SCRIPT = "connman.sh.in"
WEBOS_SYSTEMD_REPLACE_OTHERS = "-DWEBOS_CONNMAN_PREACTIVATE_INTERFACE_LIST="${WEBOS_CONNMAN_PREACTIVATE_INTERFACE_LIST}" -DDATADIR="${datadir}""

do_install:append() {
    install -d ${D}${sysconfdir}/connman
    install -m 0644 ${UNPACKDIR}/main.conf ${D}${sysconfdir}/connman/
}

# Android WiFi HALs expose more than the one station interface LuneOS uses.
# On a Pixel 3a the driver registers wlan0, a second station interface wlan1,
# and the WiFi Direct interface p2p0, and connman happily takes all three into
# its wifi technology:
#
#   Interfaces = [ wlan0, wlan1, p2p0 ]
#
# wlan1 then scans alongside wlan0, so every access point is discovered twice -
# once per MAC - and every consumer reading connman's service list directly
# shows each network twice. (webos-connman-adapter's findnetworks collapses
# them by SSID, which is why this only shows up in the QML settings apps.)
#
# LuneOS uses neither interface: the P2P half of the webOS connman fork was not
# ported to 2.0, and nothing drives a second station. Keep connman off both.
# The list is prefix matched, and it replaces the built-in default rather than
# extending it, so this appends to what main.conf already sets.
# MediaTek CCCI (the AP<->modem link on MTK Halium devices) exposes a "LAN"
# netdev alongside the numbered cellular-data ones: ccmni0, ccmni1, ... plus a
# trailing ccmni-lan. connman has no idea what that is, so it falls through to
# matching it as plain Ethernet and brings it up as a "Wired" service.
#
# That triggers a livelock in the vendor driver's RX worker for it
# (ccmniNN_rx_q_worker, NN = ccmni-lan's ifindex): recv_from_port_list() spins
# forever with the interface reporting rx=0 the entire time, running one CPU
# core flat out from ~24s after boot onward. Confirmed on mindphone by sampling
# workqueue_execute_start/end over tracefs -- zero events while the worker's
# stime kept climbing, i.e. it never returns from the one work item it started
# on, rather than looping over many.
#
# It also makes the interface undownable, which is worse than the wasted core:
# ccmni_close() calls flush_delayed_work() on that same stuck worker, and
# rtnetlink holds RTNL for the whole ndo_stop call. So anything that closes
# ccmni-lan afterwards -- an "ip link set down", restarting connman, a normal
# reboot's teardown path -- blocks forever holding RTNL, which then wedges
# every other process trying to touch network configuration (verified:
# connmand itself ended up stuck in D state on rtnl_lock behind it).
#
# connman's blacklist is prefix-matched, so this intentionally names ccmni-lan
# exactly rather than the ccmni prefix: ccmni0/ccmni1 are the actual cellular
# data interfaces the modem stack uses and must stay usable.
#
# The same happens on the MP01 (MT6789): connman's stop hangs in ccmni_close()
# holding RTNL, wpa_supplicant queues behind it in nl80211_pre_doit(), neither
# dies to SIGKILL, and every shutdown sits through ~80s of stop timeouts before
# systemd-shutdown gets to reboot.
#
# Scoped per machine until radon became the third MediaTek device to hit it, so
# folded into :halium - ccmni exists only behind an Android container, so the
# entry is inert on anything else.
#
# rmnet_usb: the Qualcomm QMI data links to a modem on HSIC (the Nexus 4's
# MDM9215: rmnet_usb0..3) are Ethernet-type netdevs, so connman made each one a
# "Wired" service and brought it to ready. With those ready the phone did not
# join its known Wi-Fi network at boot (mako-halium, 16 Oct 2026); joining by
# hand worked, and with this entry connman rejoined it by itself. Mobile data on
# these links is ofono's.
do_install:append:halium() {
    sed -i 's/^\(NetworkInterfaceBlacklist = .*\)$/\1,wlan1,p2p0,aware_nmi,p2p-dev,p2p,ccmni-lan,rmnet_usb/' \
        ${D}${sysconfdir}/connman/main.conf
}

# The M6T's MT6750 kernel (3.18) has ccmni0..17 and, for a second modem,
# cc3mni0..7. Its ccmni driver answers every ioctl it does not know with
# success, SIOCGIWNAME included, so connman took all 26 for Wi-Fi cards, handed
# them to wpa_supplicant, and "enable wifi" and scans never reached wlan0. This
# only keeps connman from making devices of them; mobile data is ofono's, as on
# rmnet_usb above. For this machine only: on other MediaTek kernels the numbered
# interfaces are not mistaken for Wi-Fi.
do_install:append:m6t-halium() {
    sed -i 's/^\(NetworkInterfaceBlacklist = .*\)$/\1,ccmni,cc3mni/' \
        ${D}${sysconfdir}/connman/main.conf
}

# On Halium the Android Bluetooth HAL powers the chip through a platform
# rfkill switch of its own, and BlueZ sees bluebinder's hci0. connman must
# leave the HAL's switch alone (connman patch 0027). Not for every machine:
# where nothing but connman drives the platform switch (hciattach-style
# phones), it is the chip's real power and connman has to keep blocking it.
do_install:append:halium() {
    sed -i 's/^\[General\]$/[General]\nBluetoothRfkillAdaptersOnly = true/' \
        ${D}${sysconfdir}/connman/main.conf
}

# IPv6 on MediaTek modems: no default route from the router advertisements
# of ccmni interfaces, except the active internet context's, which connman
# 0026 turns on. Without it the IMS connection of MediaTek's VoLTE stack
# (Q25) or a deactivated context's interface left up (Radon) became the
# IPv6 default route, and IPv6 connections hung instead of falling back to
# IPv4 (IRC never logged in). The same on Qualcomm modems' rmnet_data
# interfaces (Tissot, IMS and an earlier context). systemd-sysctl applies
# the entries to each interface as it appears (99-systemd.rules).
SRC_URI:append:halium = " file://60-luneos-ccmni-ipv6.conf"
FILES:${PN}:append:halium = " ${nonarch_libdir}/sysctl.d/60-luneos-ccmni-ipv6.conf"
do_install:append:halium() {
    install -d ${D}${nonarch_libdir}/sysctl.d
    install -m 0644 ${UNPACKDIR}/60-luneos-ccmni-ipv6.conf \
        ${D}${nonarch_libdir}/sysctl.d/60-luneos-ccmni-ipv6.conf
}

FILES:${PN} += " \
    ${sysconfdir}/connman \
    ${sysconfdir} \
"

# main.conf turns the online check on, and connman resolves the proxy for the
# check URL by asking pacrunner over D-Bus. With no pacrunner on the bus the
# lookup fails outright - "no valid proxy", even on a service with no proxy
# configured at all - and after six failures the service drops to "ready" with
# Error=online-check-failed and never reaches "online". Recommends rather than
# depends: connman itself is fine without it, this config is not.
RRECOMMENDS:${PN} += "pacrunner"
