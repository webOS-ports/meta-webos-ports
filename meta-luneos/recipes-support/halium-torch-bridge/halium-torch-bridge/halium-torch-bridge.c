// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * halium-torch-bridge: the flash LED as a torch, for devices whose flash is only reachable through
 * the Android camera HAL (Pixel 6a and 7: an LM3644 behind Google's LWIS framework, no
 * /sys/class/leds node).
 *
 * nyx's torch module (nyxLedTorch) can drive "an on/off switch file": a path in /etc/nyx.conf
 * [module.led] torch_path that names a plain file gets "1" or "0" written to it. This daemon owns
 * such a file (/run/torch-bridge/switch) and turns every write into ICameraDevice.setTorchMode()
 * on the camera provider, over gbinder. nyx and torchd need no change.
 *
 * Two kinds of provider are spoken:
 *  - AIDL, android.hardware.camera.provider.ICameraProvider/internal/0 on /dev/binder (Android 13+
 *    vendors, e.g. the Pixel 6a on Android 16 and the Pixel 7);
 *  - HIDL, android.hardware.camera.provider@2.4::ICameraProvider/internal/0 on /dev/hwbinder
 *    (older vendors, e.g. the Pixel 6a on Android 12, whose provider is @2.7 and serves @2.4).
 * Without --provider the AIDL one is tried first, then the HIDL one; the first found is kept.
 *
 * The provider's camera ids are tried in order and the first whose setTorchMode succeeds is used
 * (a camera without a flash answers OPERATION_NOT_SUPPORTED). If the provider goes away or a call
 * fails, the next write looks for it again. The torch is switched off when the daemon stops.
 *
 * First written for the Pixel 6a on Android 16 by the bluejay port (achunt2143); the HIDL half
 * was added for the Pixel 6a on Android 12.
 *
 *   halium-torch-bridge [--file PATH] [--provider FQNAME] [--camera ID]
 *
 * A --provider with "@" in its name is taken as HIDL, any other as AIDL.
 */

#include <fcntl.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/inotify.h>
#include <sys/stat.h>
#include <unistd.h>

#include <glib.h>
#include <glib-unix.h>
#include <gbinder.h>

typedef struct {
    const char *kind;
    const char *dev;
    const char *provider_iface;
    const char *instance;
    const char *device_iface;
    guint32 tx_get_camera_id_list;
    guint32 tx_get_camera_device;
    guint32 tx_set_torch_mode;
} Flavor;

/* AIDL transaction codes are FIRST_CALL_TRANSACTION + the method's position in the .aidl file.
 * ICameraProvider (frozen v1-v3): 1 setCallback 2 getVendorTags 3 getCameraIdList
 * 4 getCameraDeviceInterface. ICameraDevice: 1 getCameraCharacteristics
 * 2 getPhysicalCameraCharacteristics 3 getResourceCost 4 isStreamCombinationSupported 5 open
 * 6 openInjectionSession 7 setTorchMode. */
static const Flavor flavor_aidl = {
    "AIDL", GBINDER_DEFAULT_BINDER,
    "android.hardware.camera.provider.ICameraProvider", "internal/0",
    "android.hardware.camera.device.ICameraDevice",
    GBINDER_FIRST_CALL_TRANSACTION + 2, GBINDER_FIRST_CALL_TRANSACTION + 3,
    GBINDER_FIRST_CALL_TRANSACTION + 6,
};

/* HIDL codes are 1 + the method's position in the .hal file, a derived interface's methods
 * following its parent's; inherited methods check the parent's descriptor, so the @2.4 and
 * @3.2 names serve every later minor version. provider@2.4 ICameraProvider: 1 setCallback
 * 2 getVendorTags 3 getCameraIdList 4 isSetTorchModeSupported 5 getCameraDeviceInterface_V1_x
 * 6 getCameraDeviceInterface_V3_x. device@3.2 ICameraDevice: 1 getResourceCost
 * 2 getCameraCharacteristics 3 setTorchMode 4 open 5 dumpState. */
static const Flavor flavor_hidl = {
    "HIDL", GBINDER_DEFAULT_HWBINDER,
    "android.hardware.camera.provider@2.4::ICameraProvider", "internal/0",
    "android.hardware.camera.device@3.2::ICameraDevice",
    GBINDER_FIRST_CALL_TRANSACTION + 2, GBINDER_FIRST_CALL_TRANSACTION + 5,
    GBINDER_FIRST_CALL_TRANSACTION + 2,
};

#define CAMERA_STATUS_OPERATION_NOT_SUPPORTED 4 /* android.hardware.camera.common Status */
#define REPLY_TROUBLE (-1000)

static const char *opt_file = "/run/torch-bridge/switch";
static const char *opt_provider = NULL;
static const char *opt_camera = NULL;

static GMainLoop *loop;
static const Flavor *flavor;            /* of the provider in use, once one is found */
static Flavor flavor_custom;            /* --provider */
static char *custom_iface;
static GBinderServiceManager *sm;
static GBinderRemoteObject *provider_remote;
static GBinderClient *provider_client;
static GBinderClient *torch_client;     /* ICameraDevice that has the flash */
static char *torch_camera;
static gulong provider_death_id;
static gboolean torch_is_on;

static gboolean is_hidl(void)
{
    return flavor && flavor->dev == flavor_hidl.dev;
}

/* The status at the head of a reply: 0 for success, >0 for the camera HAL's own Status (or an
 * AIDL service-specific code), <0 for binder trouble. */
static int reply_status(GBinderReader *reader)
{
    gint32 ex = -1;

    if (!gbinder_reader_read_int32(reader, &ex)) {
        return REPLY_TROUBLE;
    }
    if (is_hidl()) {
        /* HIDL: the transport status, then the method's Status (uint32) */
        guint32 st = 0;

        if (ex != 0) {
            g_message("HIDL transport status %d", ex);
            return ex < 0 ? ex : -ex;
        }
        if (!gbinder_reader_read_uint32(reader, &st)) {
            return REPLY_TROUBLE;
        }
        return (int) MIN(st, (guint32) G_MAXINT);
    }
    /* AIDL: every non-oneway reply starts with an exception header */
    if (ex == 0) {
        return 0;
    }
    char *msg = gbinder_reader_read_string16(reader);
    gint32 stack = 0, service = 0;

    gbinder_reader_read_int32(reader, &stack);
    if (ex == -8) {
        gbinder_reader_read_int32(reader, &service);
    }
    g_message("AIDL exception %d%s%d: %s", ex, ex == -8 ? " service-specific " : "", service, msg ? msg : "");
    g_free(msg);
    if (ex == -8) {
        return service > 0 ? service : REPLY_TROUBLE;
    }
    return ex < 0 ? ex : -ex;
}

static void drop_torch(void)
{
    if (torch_client) {
        gbinder_client_unref(torch_client);
        torch_client = NULL;
    }
    g_free(torch_camera);
    torch_camera = NULL;
}

static void drop_provider(void)
{
    drop_torch();
    if (provider_client) {
        gbinder_client_unref(provider_client);
        provider_client = NULL;
    }
    if (provider_remote) {
        if (provider_death_id) {
            gbinder_remote_object_remove_handler(provider_remote, provider_death_id);
        }
        provider_death_id = 0;
        gbinder_remote_object_unref(provider_remote);
        provider_remote = NULL;
    }
}

static void provider_died(GBinderRemoteObject *obj, void *user_data)
{
    (void) obj;
    (void) user_data;
    g_message("the camera provider died; will look for it again on the next write");
    provider_death_id = 0;      /* do not remove the handler from inside its own emission */
    drop_provider();
}

/* Look the provider up with one flavor. Keeps the service manager of the flavor found. */
static gboolean try_flavor(const Flavor *f)
{
    GBinderServiceManager *m = gbinder_servicemanager_new(f->dev);
    char *fq = g_strconcat(f->provider_iface, "/", f->instance, NULL);
    int status = 0;

    if (!m) {
        g_message("%s: cannot open %s", f->kind, f->dev);
        g_free(fq);
        return FALSE;
    }
    /* autoreleased: take our own reference */
    GBinderRemoteObject *obj = gbinder_remote_object_ref(gbinder_servicemanager_get_service_sync(m, fq, &status));

    if (!obj) {
        g_message("%s: no %s (status %d)", f->kind, fq, status);
        gbinder_servicemanager_unref(m);
        g_free(fq);
        return FALSE;
    }
    if (sm && sm != m) {
        gbinder_servicemanager_unref(sm);
    }
    sm = m;
    flavor = f;
    provider_remote = obj;
    provider_death_id = gbinder_remote_object_add_death_handler(provider_remote, provider_died, NULL);
    provider_client = gbinder_client_new(provider_remote, f->provider_iface);
    g_message("camera provider: %s (%s)", fq, f->kind);
    g_free(fq);
    return provider_client != NULL;
}

static gboolean connect_provider(void)
{
    if (provider_client) {
        return TRUE;
    }
    drop_provider();
    if (opt_provider) {
        return try_flavor(&flavor_custom);
    }
    /* Once a flavor has answered, stay with it: the other one is not there either way. */
    if (flavor) {
        return try_flavor(flavor);
    }
    return try_flavor(&flavor_aidl) || (drop_provider(), try_flavor(&flavor_hidl));
}

/* setTorchMode on one ICameraDevice: 0 = done, >0 the HAL's Status, <0 transport trouble */
static int device_set_torch(GBinderClient *dev, gboolean on)
{
    GBinderLocalRequest *req = gbinder_client_new_request(dev);
    GBinderWriter writer;
    GBinderReader reader;
    int status = 0, rc;

    gbinder_local_request_init_writer(req, &writer);
    if (is_hidl()) {
        gbinder_writer_append_int32(&writer, on ? 1 : 0);  /* TorchMode: uint32 OFF 0, ON 1 */
    } else {
        gbinder_writer_append_bool(&writer, on);
    }
    GBinderRemoteReply *reply = gbinder_client_transact_sync_reply(dev, flavor->tx_set_torch_mode, req, &status);

    gbinder_local_request_unref(req);
    if (!reply || status != GBINDER_STATUS_OK) {
        g_warning("setTorchMode transaction failed, status %d", status);
        if (reply) {
            gbinder_remote_reply_unref(reply);
        }
        return -1;
    }
    gbinder_remote_reply_init_reader(reply, &reader);
    rc = reply_status(&reader);
    gbinder_remote_reply_unref(reply);
    return rc;
}

static GBinderClient *device_client(const char *camera_id)
{
    GBinderLocalRequest *req = gbinder_client_new_request(provider_client);
    GBinderWriter writer;
    GBinderReader reader;
    GBinderClient *client = NULL;
    int status = 0;

    gbinder_local_request_init_writer(req, &writer);
    if (is_hidl()) {
        gbinder_writer_append_hidl_string(&writer, camera_id);
    } else {
        gbinder_writer_append_string16(&writer, camera_id);
    }
    GBinderRemoteReply *reply = gbinder_client_transact_sync_reply(provider_client,
        flavor->tx_get_camera_device, req, &status);

    gbinder_local_request_unref(req);
    if (!reply || status != GBINDER_STATUS_OK) {
        if (reply) {
            gbinder_remote_reply_unref(reply);
        }
        return NULL;
    }
    gbinder_remote_reply_init_reader(reply, &reader);
    if (reply_status(&reader) == 0) {
        GBinderRemoteObject *obj = gbinder_reader_read_object(&reader);

        if (obj) {
            client = gbinder_client_new(obj, flavor->device_iface);
            gbinder_remote_object_unref(obj);
        }
    }
    gbinder_remote_reply_unref(reply);
    return client;
}

static char **camera_ids(void)
{
    GBinderRemoteReply *reply;
    GBinderReader reader;
    int status = 0;
    GPtrArray *ids = g_ptr_array_new();

    reply = gbinder_client_transact_sync_reply(provider_client, flavor->tx_get_camera_id_list, NULL, &status);
    if (reply && status == GBINDER_STATUS_OK) {
        gbinder_remote_reply_init_reader(reply, &reader);
        if (reply_status(&reader) == 0) {
            if (is_hidl()) {
                char **v = gbinder_reader_read_hidl_string_vec(&reader);

                for (char **p = v; p && *p; p++) {
                    /* only device@3.x names have a getCameraDeviceInterface_V3_x */
                    if (g_str_has_prefix(*p, "device@3.")) {
                        g_ptr_array_add(ids, g_strdup(*p));
                    }
                }
                g_strfreev(v);
            } else {
                gint32 count = 0;

                if (gbinder_reader_read_int32(&reader, &count)) {
                    for (gint32 i = 0; i < count; i++) {
                        char *id = gbinder_reader_read_string16(&reader);

                        if (!id) {
                            break;
                        }
                        g_ptr_array_add(ids, id);
                    }
                }
            }
        }
    }
    if (reply) {
        gbinder_remote_reply_unref(reply);
    }
    g_ptr_array_add(ids, NULL);
    return (char **) g_ptr_array_free(ids, FALSE);
}

/* Find the camera that has the flash and keep its ICameraDevice. */
static gboolean find_torch(gboolean on)
{
    char **ids = camera_ids();
    gboolean found = FALSE;

    for (char **id = ids; *id && !found; id++) {
        if (opt_camera && strcmp(*id, opt_camera) != 0 && !g_str_has_suffix(*id, opt_camera)) {
            continue;
        }
        GBinderClient *dev = device_client(*id);

        if (!dev) {
            g_message("camera %s: no device interface", *id);
            continue;
        }
        int rc = device_set_torch(dev, on);

        if (rc == 0) {
            torch_client = dev;
            torch_camera = g_strdup(*id);
            torch_is_on = on;
            g_message("torch is camera %s (%s)", *id, on ? "on" : "off");
            found = TRUE;
        } else {
            g_message("camera %s: setTorchMode -> %d%s", *id, rc,
                      rc == CAMERA_STATUS_OPERATION_NOT_SUPPORTED ? " (no flash)" : "");
            gbinder_client_unref(dev);
        }
    }
    g_strfreev(ids);
    return found;
}

static void apply(gboolean on)
{
    if (!torch_client) {
        if (!connect_provider() || !find_torch(on)) {
            g_warning("no torch (flash) on the camera provider");
        }
        return;
    }
    int rc = device_set_torch(torch_client, on);

    if (rc != 0) {
        /* the provider may have restarted: forget everything and look again once */
        g_message("setTorchMode(%d) failed (%d), looking for the torch again", on, rc);
        drop_provider();
        if (!connect_provider() || !find_torch(on)) {
            g_warning("no torch (flash) on the camera provider");
        }
        return;
    }
    torch_is_on = on;
    g_message("torch %s", on ? "on" : "off");
}

static void read_and_apply(void)
{
    char buf[32] = { 0 };
    int fd = open(opt_file, O_RDONLY | O_CLOEXEC);

    if (fd < 0) {
        return;
    }
    ssize_t n = read(fd, buf, sizeof(buf) - 1);

    close(fd);
    if (n <= 0) {
        return;
    }
    gboolean on = g_ascii_strtoll(buf, NULL, 10) > 0;

    if (on != torch_is_on || !torch_client) {
        apply(on);
    }
}

static gboolean inotify_cb(gint fd, GIOCondition cond, gpointer data)
{
    char buf[4096] __attribute__((aligned(__alignof__(struct inotify_event))));
    ssize_t n = read(fd, buf, sizeof(buf));
    gboolean ours = FALSE;
    char *base = g_path_get_basename(opt_file);

    (void) cond;
    (void) data;
    for (char *p = buf; n > 0 && p + sizeof(struct inotify_event) <= buf + n;) {
        const struct inotify_event *ev = (const struct inotify_event *) (void *) p;

        if (ev->len && strcmp(ev->name, base) == 0) {
            ours = TRUE;
        }
        p += sizeof(*ev) + ev->len;
    }
    g_free(base);
    if (ours) {
        read_and_apply();
    }
    return G_SOURCE_CONTINUE;
}

static gboolean on_signal(gpointer data)
{
    (void) data;
    g_message("stopping");
    if (torch_client && torch_is_on) {
        device_set_torch(torch_client, FALSE);
    }
    g_main_loop_quit(loop);
    return G_SOURCE_REMOVE;
}

static void set_custom_provider(const char *fqname)
{
    /* "iface/instance"; HIDL names carry a version ("...@2.4::ICameraProvider") */
    const char *slash = strrchr(fqname, '/');
    gboolean hidl = strchr(fqname, '@') != NULL;

    flavor_custom = hidl ? flavor_hidl : flavor_aidl;
    custom_iface = slash ? g_strndup(fqname, (gsize) (slash - fqname)) : g_strdup(fqname);
    flavor_custom.provider_iface = custom_iface;
    flavor_custom.instance = slash ? slash + 1 : "default";
}

int main(int argc, char **argv)
{
    for (int i = 1; i < argc; i++) {
        if (!strcmp(argv[i], "--file") && i + 1 < argc) {
            opt_file = argv[++i];
        } else if (!strcmp(argv[i], "--provider") && i + 1 < argc) {
            opt_provider = argv[++i];
        } else if (!strcmp(argv[i], "--camera") && i + 1 < argc) {
            opt_camera = argv[++i];
        } else {
            fprintf(stderr, "usage: %s [--file PATH] [--provider FQNAME] [--camera ID]\n", argv[0]);
            return 2;
        }
    }
    if (opt_provider) {
        set_custom_provider(opt_provider);
    }

    char *dir = g_path_get_dirname(opt_file);

    if (g_mkdir_with_parents(dir, 0755) != 0) {
        g_warning("cannot create %s", dir);
    }
    /* O_EXCL: create it only if it is not there; nyx may already hold the tmpfiles one */
    int cfd = open(opt_file, O_WRONLY | O_CREAT | O_EXCL | O_CLOEXEC, 0666);

    if (cfd >= 0) {
        if (write(cfd, "0\n", 2) < 0) {
            g_warning("cannot initialise %s", opt_file);
        }
        if (fchmod(cfd, 0666) != 0) {
            g_warning("cannot make %s writable for torchd", opt_file);
        }
        close(cfd);
    }

    int ifd = inotify_init1(IN_CLOEXEC | IN_NONBLOCK);

    if (ifd < 0 || inotify_add_watch(ifd, dir, IN_CLOSE_WRITE | IN_MOVED_TO | IN_CREATE) < 0) {
        perror("inotify");
        g_free(dir);
        return 1;
    }
    g_free(dir);

    loop = g_main_loop_new(NULL, FALSE);
    g_unix_fd_add(ifd, G_IO_IN, inotify_cb, NULL);
    g_unix_signal_add(SIGTERM, on_signal, NULL);
    g_unix_signal_add(SIGINT, on_signal, NULL);

    g_message("watching %s", opt_file);
    read_and_apply();            /* whatever was written before we started */
    g_main_loop_run(loop);

    drop_provider();
    if (sm) {
        gbinder_servicemanager_unref(sm);
    }
    g_main_loop_unref(loop);
    close(ifd);
    g_free(custom_iface);
    return 0;
}
