/*
 * mkpriv - make a mount subtree recursively private (MS_REC | MS_PRIVATE).
 *
 * Used by waydroid-luneos-mount-private to strip the shared/"master:" mount
 * propagation from the Waydroid zygotes' mount namespaces after boot, so that
 * every app forked afterwards inherits a mountinfo with no peer-group ("master:")
 * entries. On-device detectors flag the container's peer-group spread as an
 * "original environment" anomaly; dropping propagation clears it. Existing mounts
 * are kept - only their propagation type changes - so /storage, media and app
 * data stay visible.
 *
 * Built as a static binary (no libc ABI dependency) so it can be executed inside
 * the Android container via nsenter regardless of the container's own libc.
 *
 * Signed-off-by: Herman van Hazendonk <github.com@herrie.org>
 */
#include <sys/mount.h>
#include <stdio.h>

int main(int argc, char **argv)
{
    const char *target = (argc > 1) ? argv[1] : "/";

    if (mount(NULL, target, NULL, MS_REC | MS_PRIVATE, NULL) != 0) {
        perror("mount MS_REC|MS_PRIVATE");
        return 1;
    }
    printf("ok: %s made recursively private\n", target);
    return 0;
}
