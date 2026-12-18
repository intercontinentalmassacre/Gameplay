#include <dlfcn.h>
#include <errno.h>
#include <limits.h>
#include <stddef.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/un.h>

int connect(int fd, const struct sockaddr *address, socklen_t length)
{
    int (*connect_next)(int, const struct sockaddr *, socklen_t) = dlsym(RTLD_NEXT, "connect");
    if (!connect_next) {
        errno = ENOSYS;
        return -1;
    }

    const char *target = getenv("BURAN_X11_SOCKET");
    const size_t path_offset = offsetof(struct sockaddr_un, sun_path);
    struct sockaddr_un redirected = {.sun_family = AF_UNIX};
    const size_t target_size = target ? strlen(target) : 0;
    if (!target_size || target[0] != '/' || target_size >= sizeof(redirected.sun_path) ||
        !address || length <= path_offset || length > sizeof(redirected) ||
        address->sa_family != AF_UNIX)
        return connect_next(fd, address, length);

    /* XCB tries the compiled-in socket address for DISPLAY, including abstract sockets. */
    const char *path = ((const struct sockaddr_un *)address)->sun_path;
    size_t size = length - path_offset;
    if (!*path) {
        ++path;
        --size;
    }
    size = strnlen(path, size);
    const char *display_socket = strrchr(target, '/');
    const size_t suffix_size = strlen(display_socket);
    static const char *const prefixes[] = {"/data/data/org.buran.runtime/fs/tmp/.X11-unix", "/tmp/.X11-unix"};
    for (size_t i = 0; i < sizeof(prefixes) / sizeof(*prefixes); ++i) {
        size_t prefix_size = strlen(prefixes[i]);
        if (size == prefix_size + suffix_size && !memcmp(path, prefixes[i], prefix_size) &&
            !memcmp(path + prefix_size, display_socket, suffix_size)) {
            memcpy(redirected.sun_path, target, target_size + 1);
            return connect_next(fd, (const struct sockaddr *)&redirected, path_offset + target_size + 1);
        }
    }
    return connect_next(fd, address, length);
}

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
