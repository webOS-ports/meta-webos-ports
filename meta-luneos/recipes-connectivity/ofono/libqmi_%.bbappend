FILESEXTRAPATHS:prepend := "${THISDIR}/${PN}:"

PACKAGECONFIG = "udev mbim qrtr"

EXTRA_OEMESON += "\
                -Drmnet=true\
"

# Fix a qmicli --pdc-load-config SIGSEGV (frees a pointer into the mmap-ed config
# file). Needed to load carrier modem configs (VoLTE) on the Lumia 950.
SRC_URI += "file://0001-qmicli-pdc-do-not-g_free-the-mmap-ed-config-file-con.patch"
