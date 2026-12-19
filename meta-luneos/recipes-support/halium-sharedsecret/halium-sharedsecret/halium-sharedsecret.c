// SPDX-License-Identifier: GPL-3.0-or-later
/*
 * halium-sharedsecret: agree the shared HMAC secret between the vendor's
 * KeyMint, StrongBox and other secure-world participants, once per boot.
 *
 * On Android keystore2 does this as it starts
 * (system/security/keystore2/src/shared_secret_negotiation.rs). Until it is
 * done, KeyMint holds no key to sign or check HardwareAuthTokens, so nothing
 * that depends on one works. On the Pixel 6a every fingerprint enrolment fails:
 *
 *   libkeymaster: keymaster_get_auth_token_key: auth token key wrong length:
 *       4, expected 32
 *   [GF_TA][E]Failed to generate hmac for token, ret = -32
 *   FingerprintHal: fingerprint enroll error:1012
 *
 * A Halium system has no keystore2, so this does the same two phases:
 *   1. getSharedSecretParameters() from every participant;
 *   2. computeSharedSecret() on every participant with all of those
 *      parameters, sorted, and check that every one returns the same
 *      sharing check.
 *
 * The participants are the instances of
 * android.hardware.security.sharedsecret.ISharedSecret declared in the
 * vendor's (and ODM's) VINTF manifests, as keystore2 takes them. Legacy HIDL
 * Keymaster 4.x participants are not handled: devices whose vendor is new
 * enough to need this ship the AIDL HAL.
 *
 *   halium-sharedsecret [--timeout SECONDS] [--instance NAME]...
 *
 * --instance replaces the manifest lookup. Exits 0 when the secret was agreed
 * or there is nothing to agree with, 1 otherwise.
 */

#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>

#include <glib.h>
#include <gbinder.h>

#define SHARED_SECRET_IFACE "android.hardware.security.sharedsecret.ISharedSecret"
#define SHARED_SECRET_PACKAGE "android.hardware.security.sharedsecret"
#define BINDER_DEVICE "/dev/binder"

/* Transaction codes: the methods' order in ISharedSecret.aidl */
#define TX_GET_SHARED_SECRET_PARAMETERS (GBINDER_FIRST_CALL_TRANSACTION + 0)
#define TX_COMPUTE_SHARED_SECRET (GBINDER_FIRST_CALL_TRANSACTION + 1)

/* AIDL reply that starts with a header to skip (Parcel EX_HAS_REPLY_HEADER) */
#define EX_HAS_REPLY_HEADER (-128)

typedef struct {
    GBytes *seed;
    GBytes *nonce;
} Params;

typedef struct {
    char *instance;
    GBinderRemoteObject *remote;
    GBinderClient *client;
} Participant;

static const char *const manifest_dirs[] = {
    /* The Halium container's view first, then a plain mount. */
    "/android/vendor/etc/vintf",
    "/vendor/etc/vintf",
    "/android/odm/etc/vintf",
    "/odm/etc/vintf",
};

static void add_instance(GPtrArray *instances, const char *name)
{
    guint i;

    for (i = 0; i < instances->len; i++) {
        if (!strcmp(g_ptr_array_index(instances, i), name)) {
            return;
        }
    }
    g_ptr_array_add(instances, g_strdup(name));
}

/*
 * The ISharedSecret instances one manifest declares. A <hal> entry is only
 * looked at when it is for the sharedsecret package, in either of the two
 * spellings a manifest may use:
 *   <fqname>ISharedSecret/default</fqname>
 *   <interface><name>ISharedSecret</name><instance>default</instance>...
 */
static void scan_manifest(const char *path, GPtrArray *instances)
{
    static const char *const patterns[] = {
        "<fqname>\\s*ISharedSecret/([^<\\s]+)\\s*</fqname>",
        "<interface>\\s*<name>\\s*ISharedSecret\\s*</name>((?:\\s*<instance>[^<]*</instance>)+)",
    };
    char *text = NULL;
    char **hals;
    guint i, p;

    if (!g_file_get_contents(path, &text, NULL, NULL)) {
        return;
    }
    hals = g_strsplit(text, "<hal", -1);
    for (i = 1; hals[i]; i++) {
        char *end = strstr(hals[i], "</hal>");

        if (end) {
            *end = '\0';
        }
        if (!g_regex_match_simple("<name>\\s*" SHARED_SECRET_PACKAGE "\\s*</name>", hals[i], 0, 0)) {
            continue;
        }
        for (p = 0; p < G_N_ELEMENTS(patterns); p++) {
            GRegex *re = g_regex_new(patterns[p], 0, 0, NULL);
            GMatchInfo *mi = NULL;

            g_regex_match(re, hals[i], 0, &mi);
            while (g_match_info_matches(mi)) {
                char *m = g_match_info_fetch(mi, 1);

                if (p == 0) {
                    add_instance(instances, m);
                } else {
                    GRegex *inst = g_regex_new("<instance>\\s*([^<\\s]+)\\s*</instance>", 0, 0, NULL);
                    GMatchInfo *im = NULL;

                    g_regex_match(inst, m, 0, &im);
                    while (g_match_info_matches(im)) {
                        char *name = g_match_info_fetch(im, 1);

                        add_instance(instances, name);
                        g_free(name);
                        g_match_info_next(im, NULL);
                    }
                    g_match_info_free(im);
                    g_regex_unref(inst);
                }
                g_free(m);
                g_match_info_next(mi, NULL);
            }
            g_match_info_free(mi);
            g_regex_unref(re);
        }
    }
    g_strfreev(hals);
    g_free(text);
}

static GPtrArray *declared_instances(void)
{
    GPtrArray *instances = g_ptr_array_new_with_free_func(g_free);
    guint d;

    for (d = 0; d < G_N_ELEMENTS(manifest_dirs); d++) {
        char *top = g_build_filename(manifest_dirs[d], "manifest.xml", NULL);
        char *sub = g_build_filename(manifest_dirs[d], "manifest", NULL);
        GDir *dir = g_dir_open(sub, 0, NULL);
        const char *name;

        scan_manifest(top, instances);
        while (dir && (name = g_dir_read_name(dir))) {
            if (g_str_has_suffix(name, ".xml")) {
                char *path = g_build_filename(sub, name, NULL);

                scan_manifest(path, instances);
                g_free(path);
            }
        }
        if (dir) {
            g_dir_close(dir);
        }
        g_free(sub);
        g_free(top);
    }
    return instances;
}

/*
 * Read the AIDL exception header of a reply. TRUE when the call succeeded and
 * the reader is at the return value.
 */
static gboolean reply_ok(GBinderReader *reader, const char *what, const char *instance)
{
    gint32 ex = -1;

    if (!gbinder_reader_read_int32(reader, &ex)) {
        g_warning("%s/%s: %s: empty reply", SHARED_SECRET_IFACE, instance, what);
        return FALSE;
    }
    if (ex == EX_HAS_REPLY_HEADER) {
        gint32 size = 0, word, skip;

        /* A header of size bytes, the size word included, then no exception. */
        if (!gbinder_reader_read_int32(reader, &size) || size < 4 || size % 4) {
            g_warning("%s/%s: %s: bad reply header", SHARED_SECRET_IFACE, instance, what);
            return FALSE;
        }
        for (skip = size - 4; skip > 0; skip -= 4) {
            if (!gbinder_reader_read_int32(reader, &word)) {
                g_warning("%s/%s: %s: short reply header", SHARED_SECRET_IFACE, instance, what);
                return FALSE;
            }
        }
        ex = 0;
    }
    if (ex != 0) {
        gint32 code = 0;

        /* EX_SERVICE_SPECIFIC (-8) carries the HAL's error code after the message */
        gbinder_reader_skip_string16(reader);
        if (ex == -8 && gbinder_reader_read_int32(reader, &code)) {
            g_warning("%s/%s: %s: service-specific error %d", SHARED_SECRET_IFACE, instance, what, code);
        } else {
            g_warning("%s/%s: %s: exception %d", SHARED_SECRET_IFACE, instance, what, ex);
        }
        return FALSE;
    }
    return TRUE;
}

static GBytes *read_byte_array(GBinderReader *reader)
{
    gsize len = 0;
    const void *data = gbinder_reader_read_byte_array(reader, &len);

    /* A null array reads as NULL with len 0; an empty one as non-NULL. */
    return data || len == 0 ? g_bytes_new(data, len) : NULL;
}

static gboolean get_params(Participant *p, Params *out)
{
    GBinderLocalRequest *req = gbinder_client_new_request(p->client);
    GBinderRemoteReply *reply;
    GBinderReader reader, parcelable;
    gboolean non_null = FALSE, ok = FALSE;
    int status = 0;

    reply = gbinder_client_transact_sync_reply(p->client, TX_GET_SHARED_SECRET_PARAMETERS, req, &status);
    gbinder_local_request_unref(req);
    if (!reply || status != GBINDER_STATUS_OK) {
        g_message("%s/%s: getSharedSecretParameters: transaction failed (%d)",
                  SHARED_SECRET_IFACE, p->instance, status);
        if (reply) {
            gbinder_remote_reply_unref(reply);
        }
        return FALSE;
    }
    gbinder_remote_reply_init_reader(reply, &reader);
    if (reply_ok(&reader, "getSharedSecretParameters", p->instance) &&
        gbinder_reader_start_parcelable(&reader, &parcelable, &non_null)) {
        if (non_null) {
            out->seed = read_byte_array(&parcelable);
            out->nonce = read_byte_array(&parcelable);
            ok = out->seed && out->nonce;
        }
        gbinder_reader_finish_parcelable(&parcelable);
    }
    if (!ok) {
        g_warning("%s/%s: getSharedSecretParameters: unreadable reply", SHARED_SECRET_IFACE, p->instance);
        g_clear_pointer(&out->seed, g_bytes_unref);
        g_clear_pointer(&out->nonce, g_bytes_unref);
    }
    gbinder_remote_reply_unref(reply);
    return ok;
}

/* byte[] compared as Rust's Vec<u8> Ord does: bytewise, a prefix first */
static int bytes_cmp(GBytes *a, GBytes *b)
{
    gsize la, lb;
    const guint8 *da = g_bytes_get_data(a, &la);
    const guint8 *db = g_bytes_get_data(b, &lb);
    int c = (la && lb) ? memcmp(da, db, MIN(la, lb)) : 0;

    if (c) {
        return c;
    }
    return la < lb ? -1 : la > lb ? 1 : 0;
}

/* keystore2 sorts with the derived Ord: by seed, then by nonce */
static int params_cmp(gconstpointer a, gconstpointer b)
{
    const Params *pa = a, *pb = b;
    int c = bytes_cmp(pa->seed, pb->seed);

    return c ? c : bytes_cmp(pa->nonce, pb->nonce);
}

static void append_bytes(GBinderWriter *w, GBytes *b)
{
    gsize len;
    const void *data = g_bytes_get_data(b, &len);

    /*
     * gbinder_writer_append_byte_array() writes any empty array as -1, a
     * null one, and a non-nullable byte[] then fails to read with
     * UNEXPECTED_NULL. KeyMint's seed is empty until it has been agreed
     * once, so an empty array has to go out as what it is: length 0.
     */
    if (len) {
        gbinder_writer_append_byte_array(w, data, (gint32) len);
    } else {
        gbinder_writer_append_int32(w, 0);
    }
}

static GBytes *compute(Participant *p, const Params *params, guint n)
{
    GBinderLocalRequest *req = gbinder_client_new_request(p->client);
    GBinderRemoteReply *reply;
    GBinderWriter writer;
    GBinderReader reader;
    GBytes *check = NULL;
    int status = 0;
    guint i;

    gbinder_local_request_init_writer(req, &writer);
    /* SharedSecretParameters[]: the count, then each one as a parcelable */
    gbinder_writer_append_int32(&writer, (gint32) n);
    for (i = 0; i < n; i++) {
        GBinderWriter parcelable;

        gbinder_writer_start_parcelable(&writer, &parcelable);
        append_bytes(&parcelable, params[i].seed);
        append_bytes(&parcelable, params[i].nonce);
        gbinder_writer_finish_parcelable(&parcelable);
    }
    reply = gbinder_client_transact_sync_reply(p->client, TX_COMPUTE_SHARED_SECRET, req, &status);
    gbinder_local_request_unref(req);
    if (!reply || status != GBINDER_STATUS_OK) {
        g_warning("%s/%s: computeSharedSecret: transaction failed (%d)", SHARED_SECRET_IFACE, p->instance, status);
        if (reply) {
            gbinder_remote_reply_unref(reply);
        }
        return NULL;
    }
    gbinder_remote_reply_init_reader(reply, &reader);
    if (reply_ok(&reader, "computeSharedSecret", p->instance)) {
        check = read_byte_array(&reader);
        if (!check) {
            g_warning("%s/%s: computeSharedSecret: unreadable reply", SHARED_SECRET_IFACE, p->instance);
        }
    }
    gbinder_remote_reply_unref(reply);
    return check;
}

static void participant_clear(Participant *p)
{
    if (p->client) {
        gbinder_client_unref(p->client);
    }
    if (p->remote) {
        gbinder_remote_object_unref(p->remote);
    }
    g_free(p->instance);
}

static void params_clear(Params *p)
{
    g_clear_pointer(&p->seed, g_bytes_unref);
    g_clear_pointer(&p->nonce, g_bytes_unref);
}

/*
 * Look every participant up, waiting for those not registered yet.
 *
 * The service manager is opened afresh for every round, so one opened before
 * Android's servicemanager was up is not relied on to notice it later. (The
 * service must still start after luneos-device-config: libgbinder reads its
 * protocol configuration only once per process; see the unit.)
 */
static gboolean connect_all(GBinderServiceManager **smp, Participant *ps, guint n, gint64 deadline)
{
    for (;;) {
        gboolean all = TRUE;
        guint i;

        for (i = 0; i < n; i++) {
            char *fq;
            GBinderRemoteObject *obj;
            int status = 0;

            if (ps[i].client) {
                continue;
            }
            fq = g_strconcat(SHARED_SECRET_IFACE, "/", ps[i].instance, NULL);
            obj = gbinder_servicemanager_get_service_sync(*smp, fq, &status);
            if (obj) {
                /* autoreleased: take our own reference */
                ps[i].remote = gbinder_remote_object_ref(obj);
                ps[i].client = gbinder_client_new(ps[i].remote, SHARED_SECRET_IFACE);
            }
            if (!ps[i].client) {
                all = FALSE;
            }
            g_free(fq);
        }
        if (all) {
            return TRUE;
        }
        if (g_get_monotonic_time() >= deadline) {
            for (i = 0; i < n; i++) {
                if (!ps[i].client) {
                    g_warning("%s/%s is declared but never registered", SHARED_SECRET_IFACE, ps[i].instance);
                }
            }
            return FALSE;
        }
        sleep(1);

        gbinder_servicemanager_unref(*smp);
        *smp = gbinder_servicemanager_new(BINDER_DEVICE);
        if (!*smp) {
            g_warning("cannot open %s", BINDER_DEVICE);
            return FALSE;
        }
    }
}

int main(int argc, char **argv)
{
    int timeout = 60;
    char **opt_instances = NULL;
    GOptionEntry entries[] = {
        { "timeout", 't', 0, G_OPTION_ARG_INT, &timeout,
          "Seconds to wait for the participants (default 60)", "SECONDS" },
        { "instance", 'i', 0, G_OPTION_ARG_STRING_ARRAY, &opt_instances,
          "An ISharedSecret instance to use instead of the manifests' (repeatable)", "NAME" },
        { NULL, 0, 0, 0, NULL, NULL, NULL }
    };
    GOptionContext *ctx = g_option_context_new("- agree the KeyMint shared secret");
    GError *error = NULL;
    GPtrArray *instances;
    GBinderServiceManager *sm;
    Participant *ps;
    Params *params;
    GBytes *first = NULL;
    gint64 deadline;
    gboolean ok = TRUE;
    guint n, i;

    g_option_context_add_main_entries(ctx, entries, NULL);
    if (!g_option_context_parse(ctx, &argc, &argv, &error)) {
        g_printerr("%s\n", error->message);
        g_error_free(error);
        g_option_context_free(ctx);
        return 2;
    }
    g_option_context_free(ctx);

    if (opt_instances) {
        instances = g_ptr_array_new_with_free_func(g_free);
        for (i = 0; opt_instances[i]; i++) {
            add_instance(instances, opt_instances[i]);
        }
        g_strfreev(opt_instances);
    } else {
        instances = declared_instances();
    }
    n = instances->len;
    if (!n) {
        g_message("no %s declared, nothing to agree", SHARED_SECRET_IFACE);
        g_ptr_array_unref(instances);
        return 0;
    }

    sm = gbinder_servicemanager_new(BINDER_DEVICE);
    if (!sm) {
        g_warning("cannot open %s", BINDER_DEVICE);
        g_ptr_array_unref(instances);
        return 1;
    }
    ps = g_new0(Participant, n);
    params = g_new0(Params, n);
    for (i = 0; i < n; i++) {
        ps[i].instance = g_strdup(g_ptr_array_index(instances, i));
    }
    g_ptr_array_unref(instances);

    deadline = g_get_monotonic_time() + (gint64) timeout * G_USEC_PER_SEC;
    if (!connect_all(&sm, ps, n, deadline)) {
        ok = FALSE;
        goto out;
    }

    /* Phase 1, retried as a whole as keystore2 does: a HAL can register before it can answer. */
    for (;;) {
        gboolean all = TRUE;

        for (i = 0; i < n && all; i++) {
            params_clear(&params[i]);
            all = get_params(&ps[i], &params[i]);
        }
        if (all) {
            break;
        }
        if (g_get_monotonic_time() >= deadline) {
            g_warning("could not get the sharing parameters of every participant");
            ok = FALSE;
            goto out;
        }
        sleep(1);
    }
    qsort(params, n, sizeof(*params), params_cmp);

    /* Phase 2 */
    for (i = 0; i < n; i++) {
        GBytes *check = compute(&ps[i], params, n);

        if (!check) {
            ok = FALSE;
        } else if (!first) {
            first = check;
        } else {
            if (!g_bytes_equal(first, check)) {
                g_warning("%s/%s returned a different sharing check: the secure-world participants "
                          "do not agree, hardware auth tokens will not verify",
                          SHARED_SECRET_IFACE, ps[i].instance);
                ok = FALSE;
            }
            g_bytes_unref(check);
        }
    }
    if (ok) {
        GString *names = g_string_new(NULL);

        for (i = 0; i < n; i++) {
            g_string_append_printf(names, "%s%s", i ? ", " : "", ps[i].instance);
        }
        g_message("shared secret agreed by %u participant(s): %s", n, names->str);
        g_string_free(names, TRUE);
    }

out:
    if (first) {
        g_bytes_unref(first);
    }
    for (i = 0; i < n; i++) {
        params_clear(&params[i]);
        participant_clear(&ps[i]);
    }
    g_free(params);
    g_free(ps);
    gbinder_servicemanager_unref(sm);
    return ok ? 0 : 1;
}
