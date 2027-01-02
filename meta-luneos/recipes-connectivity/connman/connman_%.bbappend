FILESEXTRAPATHS:prepend := "${THISDIR}/${BPN}:"

# oe-core's connman_2.0.bb sets no PR. Without one here, a rebuilt package
# carries the same version as the installed one and opkg won't upgrade it.
# Bump it whenever the patches below change what is built.
PR = "r14"

SRC_URI += "file://0001-connman.service.in-start-after-android-system.servic.patch"

# Extensions webos-connman-adapter relies on. These replace the webOS OSE
# connman fork patches we used to carry on connman 1.42; the P2P/WiFi Direct
# half of that fork is deliberately not ported, LuneOS does not use it.
SRC_URI += " \
    file://0001-technology-expose-the-list-of-interfaces-per-technol.patch \
    file://0002-technology-add-TetheringIPAddress-and-TetheringChann.patch \
    file://0003-technology-add-StartWPS-and-CancelWPS.patch \
    file://0004-vpn-provider-skip-connections-with-no-object-path-i.patch \
    file://connman-vpn.service.d/luneos-caps.conf \
"

SRC_URI += "file://0005-wispr-treat-HTTP-204-as-a-successful-online-check.patch"

SRC_URI += "file://0006-service-expose-the-access-point-behind-a-WiFi-service.patch"

# DHCPHostname in main.conf (connman-conf): send a generic host name in DHCP
# instead of the machine name.
SRC_URI += "file://0007-dhcp-add-DHCPHostname-to-send-a-generic-host-name.patch"

# WiFiMACRandomization in main.conf (connman-conf): join each Wi-Fi network
# with a stable address of its own, scan from random ones, fall back to the
# hardware address where the driver refuses. UseDeviceMACAddress per service
# opts a network out.
SRC_URI += "file://0008-wifi-give-every-network-its-own-stable-MAC-address.patch"

# A user Connect held while the agent asks for a passphrase was never
# answered when the retry failed at once, so every later Connect on that
# network got InProgress until connmand restarted.
SRC_URI += "file://0009-service-answer-a-held-Connect-when-the-retry-after-in.patch"
# Ethernet.Address kept the address the link had when connmand first saw
# it, so a network joined with its own address showed the hardware one.
SRC_URI += "file://0010-ipconfig-follow-the-MAC-address-of-the-link.patch"

# A saved service's "Modified" time could load an hour off: mktime() was
# given an uninitialised tm_isdst.
SRC_URI += "file://0011-util-let-mktime-work-out-DST-in-util_iso8601_to_time.patch"

# A scan while connected could drop Wi-Fi: MediaTek's wlan_drv_gen2 reports
# the associated BSS with its IEs cut short, RSN missing, so gsupplicant
# saw WPA2 turn into WEP and removed the connected network.
SRC_URI += "file://0012-gsupplicant-keep-the-connected-network-on-a-security.patch"

# Enabling or disabling cellular switched Modem.Online, so mobile data off
# took calls and SMS down too, and connman fought the telephony service
# (airplane mode, per-SIM power) over the radio. Now it only switches data.
SRC_URI += "file://0013-ofono-let-cellular-enable-disable-switch-mobile-data.patch"

# A saved Wi-Fi network whose automatic reconnect failed stayed in the
# failure state, which auto-connect skips, so a few seconds of an access
# point not answering could leave the device offline until the user
# connected by hand. Retry with back-off, except after failures that point
# at the passphrase or the AP refusing the station.
SRC_URI += "file://0014-service-retry-a-saved-Wi-Fi-network-after-a-failed-a.patch"

# Powering WiFi on handed wpa_supplicant the technology's regdom string,
# which the reply then freed before copying it: the next power on sent
# freed memory as the Country, and libdbus aborted connmand on it.
SRC_URI += "file://0015-technology-do-not-free-the-regulatory-domain-it-is-s.patch"

# Tethering aborted connmand ("free(): invalid pointer") when it added the
# NAT rule: iptables 1.8.13's xtables_merge_options() frees the option
# table it is given, and connman handed it its static one.
SRC_URI += "file://0016-iptables-do-not-let-libxtables-free-the-static-optio.patch"

# The Wi-Fi hotspot itself (tested on a Q25 with a PC, a FLX1s and a TouchPad
# as clients):
#  - 0017: the AP offered SAE and PSK-SHA256 next to WPA2-PSK, which MediaTek's
#    AP firmware cannot do, so stations picking them were refused (status 43).
#  - 0018: the DHCP server broadcast every OFFER/ACK; RFC 2131 wants unicast
#    unless the client asks, and a MediaTek station on a MediaTek hotspot gets
#    no broadcasts, so it never got a lease.
#  - 0019: start the AP on a dedicated interface (WiFiTetheringInterfaces in
#    connman-conf's main.conf, ap0 on MediaTek) so wlan0 stays connected.
SRC_URI += " \
    file://0017-gsupplicant-offer-plain-WPA2-PSK-on-an-access-point.patch \
    file://0018-gdhcp-unicast-OFFER-and-ACK-as-RFC-2131-asks.patch \
    file://0019-wifi-tether-on-a-dedicated-access-point-interface.patch \
"

# Switching the hotspot off with a client on it removed clients from the
# client table while walking it: GLib warned "version == hash_table->version"
# and could skip clients, which then stayed in TetheringClients.
SRC_URI += "file://0020-tethering-do-not-remove-clients-while-walking-the-cl.patch"

# Restarting connmand with mobile data up left the context's interface down:
# connmand takes running interfaces down at startup and nothing brought the
# cellular one up again, so the service stayed "ready" with no routes. With
# its unit test, unit/test-ofono.
SRC_URI += "file://0024-ofono-bring-the-interface-of-an-active-context-up.patch"

# Unit tests for 0016, 0018 and 0020, each failing without its fix. They
# are noinst programs, so every build compiles and links them for the
# target; tests/host-check.sh runs them on the build host, under the
# sanitizers and valgrind too (see tests/README.md).
SRC_URI += " \
    file://0021-unit-test-iptables-with-option-merging-that-frees-as.patch \
    file://0022-unit-test-where-the-DHCP-server-sends-its-OFFER-and-.patch \
    file://0023-unit-test-tethering-clients-also-when-tethering-is-t.patch \
"

# Leaving offline mode (airplane mode) judged the outcome by the last
# technology it powered alone. Wired with only the kernel's gretap0/erspan0
# stubs cannot be powered, so OfflineMode was read back as true although
# WiFi and cellular had come back, and the shell kept showing airplane
# mode. With its unit test, unit/test-offlinemode. connman-conf also keeps
# connman off those two interfaces.
SRC_URI += "file://0025-technology-leaving-offline-mode-must-not-depend-on-e.patch"

# IPv6 hung on MediaTek phones: router advertisements on a data connection
# oFono does not own (the VoLTE stack's IMS one, or a deactivated context's
# interface left up) made it the IPv6 default route. connman-conf keeps
# ccmni interfaces from taking default routes that way; this turns it on
# for the active context's interface and off again when it disconnects.
# With its unit tests, in unit/test-ofono.
SRC_URI += "file://0026-ofono-take-IPv6-default-routes-only-on-an-active-con.patch"

# BluetoothRfkillAdaptersOnly: manage only the rfkill switches of Bluetooth
# adapters (hciN). On Halium the Android HAL powers the chip through a switch
# of its own (the Pixel 6a's nitrous_bluetooth); connman blocked it at boot
# and took the HAL's unblock for "Bluetooth is on" while bluebinder's hci0
# stayed blocked, so Bluetooth needed turning off and on after every boot.
# Off by default; connman-conf turns it on for Halium. With its unit test,
# unit/test-rfkill.
SRC_URI += "file://0027-rfkill-BluetoothRfkillAdaptersOnly-for-chips-powered.patch"

# A dual-stack context the network answers with IPv6 only (T-Mobile US on a
# Pixel 6a): oFono reports a static IPv4 without an address, which the plugin
# took for a failed connection. That is no IPv4; the IPv6 settings connect.
# With its unit tests, in unit/test-ofono.
SRC_URI += "file://0028-ofono-a-static-IPv4-without-an-address-is-no-IPv4.patch"

# The hotspot failed with "Not supported" ("Cannot enable NAT -40/Too many
# levels of symbolic links") once MediaTek's IMS daemon had put its own nat
# chain behind connman's: flushing or deleting connman's chain left the
# vendor's jump pointing between two entries, and the kernel refused the
# table with ELOOP (0029). A refused commit also stayed in connman's copy of
# the table, so its view and the kernel's drifted apart (0030). With their
# unit tests, in unit/test-iptables (0031).
SRC_URI += " \
    file://0029-iptables-move-jumps-back-when-entries-before-their-t.patch \
    file://0030-iptables-forget-the-table-when-the-kernel-refuses-a-.patch \
    file://0031-unit-test-iptables-against-a-kernel-that-holds-and-c.patch \
"

# Wi-Fi security as other phones have it now. connman joined WPA3-Personal
# only, called an Enhanced Open (OWE) network WEP, and could not join one
# that offers only WPA3-Enterprise 192-bit: wpa_supplicant's newer AKMs were
# not in its table. Now WPA2/WPA3 transition networks are joined with SAE
# where the access point has it, 802.1X networks with PMF where it is on
# offer, Suite-B-only ones with GCMP-256, OWE ones with OWE (0032).
# 802.1X: EAP-PWD, OCSP, and PEAP/TTLS without a Phase2 (0033). The AKMs a
# network offers as the service's KeyManagement, so Settings can say WPA3
# (0034). TetheringSecurity, for a WPA2/WPA3 or WPA3 hotspot (0035). EAP-TLS
# with an unencrypted key, a PEM with the key in it, or a PKCS#12 file
# (0036). Why an 802.1X join failed, from wpa_supplicant's EAP signal: a
# wrong password or identity as "auth-failed", a server certificate the CA,
# domain or OCSP check refused as the new "certificate-failed", where both
# were "connect-failed" (0037). With their unit tests, in
# unit/test-gsupplicant-security. A forgotten network signals that its
# error is gone and leaves the failure state, so Settings stops showing why
# it could not be joined (0038). A network that refused its password or
# certificate is not joined again on its own until the user connects,
# its settings change or it is forgotten (0039).
SRC_URI += " \
    file://0032-gsupplicant-join-WPA3-Enterprise-192-bit-and-Enhance.patch \
    file://0033-802.1X-EAP-PWD-OCSP-and-PEAP-TTLS-without-a-Phase2.patch \
    file://0034-service-publish-the-key-management-a-WiFi-network-of.patch \
    file://0035-technology-TetheringSecurity-to-offer-WPA3-on-the-ho.patch \
    file://0036-gsupplicant-EAP-TLS-with-an-unencrypted-key-or-a-PKC.patch \
    file://0037-wifi-say-why-an-802.1X-network-could-not-be-joined.patch \
    file://0038-service-tell-clients-the-error-is-gone-when-a-networ.patch \
    file://0039-service-do-not-join-a-Wi-Fi-network-on-its-own-that-.patch \
"

# An IPv6-only data connection came online only if connmand caught the
# network's router advertisement, and on the raw-IP rmnet links of Qualcomm
# modems it never does. Take the IPv6 address and gateway oFono reports as
# fixed instead (0040). With its unit tests, in unit/test-ofono. Without an
# IPv6 gateway the default route goes onto the interface, and the IPv6 route
# ioctls for that were handed the IPv4 struct, and the destination address
# of an IPv6 point-to-point link overran a 4-byte buffer (0041). Name
# servers from the router advertisement arrived before the context was
# connected and never answered; set them up again once IPv6 is (0042).
SRC_URI += " \
    file://0040-ofono-take-the-IPv6-address-oFono-reports-instead-of.patch \
    file://0041-inet-give-the-IPv6-route-ioctls-an-in6_rtmsg-and-dst.patch \
    file://0042-service-set-up-RDNSS-name-servers-again-once-IPv6-is.patch \
"

# Some WiFi drivers (bcmdhd on the Pixel 6a, synadhd on the Pixel Tablet)
# give the interface a placeholder MAC address until the firmware loads at
# the first up. connmand named the device, and so every saved network, after
# the placeholder, and on such a boot joined nothing. Take the real address
# as long as the device has had no network (0043); the MAC address check
# reads the address only once the interface has been up (0044).
SRC_URI += " \
    file://0043-device-name-a-device-after-its-MAC-address-once-the-.patch \
    file://0044-wifi-read-the-hardware-address-once-the-interface-ha.patch \
"

# Captive portals. Two agents register with connmand, the shell's and
# webos-connman-adapter's, and only the second one reports a portal; connmand
# asked just the one that registered first (0045). A portal whose login page
# connmand cannot fetch itself (https, mostly) counted as a failed online
# check and not as a portal, and once a browser had been asked for the check
# never ran again, so the service stayed in "ready" after the login (0046).
SRC_URI += " \
    file://0045-agent-ask-the-other-agents-for-a-browser-when-one-ha.patch \
    file://0046-wispr-a-redirect-is-a-captive-portal-even-if-its-pag.patch \
"

# See connman-vpn.service.d/luneos-caps.conf for why: upstream's
# CapabilityBoundingSet on connman-vpn.service is missing CAP_SYS_ADMIN and
# CAP_DAC_OVERRIDE, which the l2tp plugin's client-side pppd needs to open
# /dev/ppp for its kernel PPP unit. Dropped in rather than patched so it
# survives a connman version bump untouched.
FILES:${PN}-vpn += "${systemd_system_unitdir}/connman-vpn.service.d/luneos-caps.conf"

do_install:append() {
    install -d ${D}${systemd_system_unitdir}/connman-vpn.service.d
    install -m 0644 ${UNPACKDIR}/connman-vpn.service.d/luneos-caps.conf \
        ${D}${systemd_system_unitdir}/connman-vpn.service.d/luneos-caps.conf
}

# neard is not listed here: PACKAGECONFIG[nfc] below already pulls it in as a
# hard RDEPENDS, so recommending it separately would be redundant.
#
# The pptp and vpnc plugins are built (PACKAGECONFIG below) but not
# recommended: PPTP's MS-CHAPv2 is broken, and vpnc only speaks IKEv1,
# whose aggressive-mode PSK can be cracked offline. They stay in the feed
# for whoever needs to reach such a server and installs them on purpose;
# luneos-vpn-adapter only offers the plugins that are installed.
RRECOMMENDS:${PN} += "connman-vpn connman-plugin-vpn-openvpn connman-plugin-vpn-openconnect connman-plugin-vpn-l2tp connman-plugin-vpn-wireguard connman-tests connman-tools connman-wait-online"
# connman_2.0.bb recommends every plugin its PACKAGECONFIG builds.
RRECOMMENDS:${PN}:remove = "${PN}-plugin-vpn-vpnc ${PN}-plugin-vpn-pptp"

# needed for VPN support in ConnMan. wireguard is the one modern transport
# upstream supports and it only needs libmnl, so there is no reason to ship
# the others without it.
PACKAGECONFIG:append = " openvpn vpnc l2tp pptp wireguard"

# openconnect is the modern replacement for the Cisco AnyConnect agent legacy
# webOS shipped, and it also covers Juniper/Pulse, PAN GlobalProtect and
# Fortinet SSL VPN. connman 2.0 supports it fully (vpn/plugins/openconnect.c),
# but oe-core's connman.inc has no PACKAGECONFIG[openconnect] entry at all - it
# only ever documented "openvpn vpnc l2tp pptp" - so the knob has to be declared
# here before it can be switched on.
#
# Note the third field (build DEPENDS) is populated here, unlike the openvpn,
# vpnc, l2tp and pptp entries in connman.inc which leave it empty. Those plugins
# only exec a client binary, so a runtime dependency is enough. openconnect is
# different: configure does PKG_CHECK_MODULES(LIBOPENCONNECT, openconnect >= 8)
# and the plugin links @LIBOPENCONNECT_LIBS@, so the headers and .pc file have to
# be in the sysroot at build time. --with-openconnect is passed explicitly so the
# AC_PATH_PROG probe does not run and fail under cross-compile. openconnect 9.12
# in meta-networking ships the library and the binary in one package, so the same
# name serves as both the build and the runtime dependency.
PACKAGECONFIG[openconnect] = "--enable-openconnect --with-openconnect=${sbindir}/openconnect,--disable-openconnect,openconnect,openconnect"
PACKAGECONFIG:append = " openconnect"

# The connman-plugin-vpn-openconnect package itself is created automatically:
# populate_packages:prepend() in connman.inc runs do_split_packages() over
# ${libdir}/connman/plugins-vpn/, so every .so there gets its own package with
# FILES and INSANE_SKIP already set. Only the runtime deps need stating.
SUMMARY:${PN}-plugin-vpn-openconnect = "An OpenConnect plugin for ConnMan VPN"
RDEPENDS:${PN}-plugin-vpn-openconnect += "${PN}-vpn openconnect"

# ${libdir}/connman/scripts/vpn-script is built for *either* the openconnect or
# the vpnc plugin - Makefile.plugins has "if OPENCONNECT ... else if VPNC" - and
# both plugins invoke it (openconnect.c:1107 passes --script SCRIPTDIR/vpn-script).
# oe-core packages it only under ${PN}-plugin-vpn-vpnc, which would leave
# ${PN}-plugin-vpn-openconnect silently broken on any image that installs
# openconnect without vpnc. Move it into ${PN}-vpn, which both plugins already
# RDEPEND on. Worth sending upstream.
FILES:${PN}-plugin-vpn-vpnc:remove = "${libdir}/connman/scripts/vpn-script"
FILES:${PN}-vpn += "${libdir}/connman/scripts/vpn-script"

# While here: oe-core also lists ${libdir}/connman/scripts/openconnect-script in
# FILES:${PN}-plugin-vpn-vpnc. connman 2.0 does not build that file any more.
# Harmless (a non-existent path in FILES is ignored), noted so the next person
# does not go looking for it.

# nfc is in DISTRO_FEATURES but oe-core does not map it onto connman the way
# it maps bluetooth onto bluez, so connman was being built --disable-neard
# while we separately tried to recommend neard into the image. Enable the
# plugin so the two agree.
PACKAGECONFIG:append = " ${@bb.utils.filter('DISTRO_FEATURES', 'nfc', d)}"

SYSTEMD_SERVICE:${PN}:remove = "connman.service"

do_install:append() {
    rm -vf ${D}${systemd_unitdir}/system/connman.service
}

# neard drives the in-kernel Linux NFC subsystem, which Halium devices don't
# have: there the NFC controller is reached through the Android HAL by nfcd.
# Keep neard for mainline targets, but don't pull it in on Halium.
RRECOMMENDS:${PN}:remove:halium = "neard"
