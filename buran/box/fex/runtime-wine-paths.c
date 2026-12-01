#include <dlfcn.h>
#include <errno.h>
#include <limits.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

/* Keep Wine's loader-relative layout when Android installs ELF files in one directory. */
char *realpath(const char *path, char *resolved)
{
    char *(*resolve)(const char *, char *) = dlsym(RTLD_NEXT, "realpath");
    if (!resolve) {
        errno = ENOSYS;
        return NULL;
    }

    char *actual = resolve(path, resolved);
    const char *root = getenv("BURAN_WINE_ROOT");
    const char *native = getenv("BURAN_WINE_NATIVE_DIR");
    if (!actual || !root || !native)
        return actual;

    size_t native_length = strlen(native);
    if (strncmp(actual, native, native_length) || actual[native_length] != '/')
        return actual;

    const char *name = actual + native_length + 1;
    const char *relative;
    if (!strcmp(name, "libburan_wine.so"))
        relative = "lib/wine/aarch64-unix/wine";
    else if (!strcmp(name, "libburan_wine_ntdll.so"))
        relative = "lib/wine/aarch64-unix/ntdll.so";
    else if (!strcmp(name, "libburan_wineserver.so"))
        relative = "bin/wineserver";
    else
        return actual;

    char alias[PATH_MAX];
    int length = snprintf(alias, sizeof(alias), "%s/%s", root, relative);
    if (length < 0 || length >= (int)sizeof(alias))
        return actual;

    if (resolved) {
        memcpy(resolved, alias, (size_t)length + 1);
        return resolved;
    }

    char *replacement = strdup(alias);
    if (!replacement)
        return actual;
    free(actual);
    return replacement;
}
