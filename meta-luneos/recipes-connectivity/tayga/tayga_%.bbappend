# luneos-clatd runs tayga with a configuration of its own, for as long as
# mobile data is IPv6 only. The stock unit would start a second tayga at
# boot with the sample /etc/tayga.conf.
SYSTEMD_AUTO_ENABLE:${PN} = "disable"

# meta-networking's recipe sets no PR: without one the package with the unit
# disabled would carry the version of the one with it enabled.
PR = "r1"
