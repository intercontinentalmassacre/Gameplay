/*
 * Xwayland 24.1.13 starts its keymap compiler through popen():
 *
 *   "<XKB_BINDIR>/xkbcomp" -w 1 -R<xkbdir> -xkm - ... "<out>/server-:99.xkm"
 *
 * XKB_BINDIR is compiled in (xkb/xkbInit.c sets XkbBinDirectory to the
 * configure-time value, and only -xkbdir is a runtime option), and Android has
 * no /usr/bin. This preloaded object rewrites only that command to
 * BNL_XKBCOMP, which carries the packaged glibc loader plus the rootfs
 * xkbcomp path. Every other popen() call is passed through unchanged.
 */
#define _GNU_SOURCE

#include <dlfcn.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

typedef FILE *(*popen_type)(const char *, const char *);

static popen_type next_popen;

/* Returns the remainder of the command after its first (possibly quoted) token. */
static const char *command_rest(const char *command)
{
    if (command[0] == '"') {
        const char *end = strchr(command + 1, '"');
        return end ? end + 1 : NULL;
    }
    const char *end = strchr(command, ' ');
    return end ? end : NULL;
}

FILE *popen(const char *command, const char *type)
{
    if (!next_popen)
        next_popen = (popen_type) dlsym(RTLD_NEXT, "popen");
    if (!next_popen)
        return NULL;

    const char *shim = getenv("BNL_XKBCOMP");
    char *rewritten = NULL;
    if (shim && shim[0] && command && strstr(command, "xkbcomp")) {
        const char *rest = command_rest(command);
        if (rest) {
            size_t length = strlen(shim) + strlen(rest) + 1;
            rewritten = malloc(length);
            if (rewritten)
                snprintf(rewritten, length, "%s%s", shim, rest);
        }
    }

    FILE *stream = next_popen(rewritten ? rewritten : command, type);
    free(rewritten);
    return stream;
}
