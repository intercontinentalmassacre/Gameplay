/*
 * Host shims for running the packaged Gamescope without PRoot.
 *
 * Xwayland's keymap compiler is handled by patching the Xwayland copy. This
 * preload covers the host services PRoot used to fabricate:
 *
 *  - drmGetDeviceFromDevId(): Turnip reports the KGSL device (475:0 on AYN
 *    Thor) while Android only exposes /dev/dri/renderD128, so libdrm cannot
 *    resolve it. The shim answers with the real render node.
 *  - shm_open()/shm_unlink(): wlroots allocates anonymous shm through POSIX
 *    shm (/dev/shm), which does not exist on Android. Names are mapped into
 *    BNL_SHM_DIR; callers unlink immediately, which keeps POSIX lifetime.
 *  - /tmp: wlroots claims a display by creating /tmp/.X%d-lock, mkdirs
 *    /tmp/.X11-unix and binds the socket there. Android has no /tmp, so every
 *    display number looked taken. Paths below /tmp are mapped into
 *    BNL_SHM_DIR/tmp; X clients use the abstract socket, left untouched.
 *  - system()/popen(): xorg starts xkbcomp through a shell. A bionic shell
 *    cannot load while this glibc object is in LD_PRELOAD, so commands run
 *    through a direct exec instead of /bin/sh.
 *
 * Built with -nostdlib: the object is preloaded into Gamescope, whose own
 * loader already provides libc, so the symbols are declared here.
 */
#define RTLD_NEXT ((void *) -1l)
#define AF_UNIX 1
#define O_RDWR 2
#define O_CLOEXEC 02000000
#define EEXIST 17
#define EINVAL 22
#define ENAMETOOLONG 36

typedef unsigned long bnl_size_t;
typedef unsigned long bnl_dev_t;

extern void *dlsym(void *handle, const char *name);
extern char *getenv(const char *name);
extern int close(int descriptor);
extern int snprintf(char *buffer, bnl_size_t size, const char *format, ...);
extern bnl_size_t strlen(const char *text);
extern char *strchr(const char *text, int character);
extern int memcmp(const void *left, const void *right, bnl_size_t size);
extern void *memcpy(void *destination, const void *source, bnl_size_t size);
extern void *memset(void *destination, int value, bnl_size_t size);
extern int *__errno_location(void);
extern int getpid(void);
extern int atoi(const char *text);
extern int fcntl(int descriptor, int command, ...);
extern int getsockopt(int descriptor, int level, int name, void *value, unsigned int *length);
extern int getpeername(int descriptor, void *address, unsigned int *length);
extern int unsetenv(const char *name);
extern int setenv(const char *name, const char *value, int overwrite);
extern void free(void *pointer);
extern void _exit(int status) __attribute__((noreturn));
extern long write(int descriptor, const void *buffer, unsigned long length);

#define errno (*__errno_location())
#define PATH_LIMIT 108

struct bnl_sockaddr_un {
    unsigned short family;
    char path[PATH_LIMIT];
};

typedef int (*open_fn)(const char *, int, ...);
typedef int (*unlink_fn)(const char *);
typedef int (*mkdir_fn)(const char *, unsigned int);
typedef int (*drm_from_devid_fn)(bnl_dev_t, unsigned int, void **);
typedef int (*drm_from_fd_fn)(int, unsigned int, void **);
typedef int (*bind_fn)(int, const void *, unsigned int);

static const char *drm_render_node = "/dev/dri/renderD128";


/* Opt-in tracing (BNL_TRACE=1) of the socket addresses and their results. */
static void trace(const char *label, const char *path, int result)
{
    static open_fn real_open;
    const char *dir = getenv("BNL_SHM_DIR");
    if (!getenv("BNL_TRACE") || !dir || !dir[0])
        return;
    if (!real_open)
        real_open = (open_fn) dlsym(RTLD_NEXT, "open");
    if (!real_open)
        return;
    char name[512];
    int written = snprintf(name, sizeof(name), "%s/trace.log", dir);
    if (written < 0 || (bnl_size_t) written >= sizeof(name))
        return;
    int descriptor = real_open(name, 1 | 0100 | 02000, 0600);
    if (descriptor < 0)
        return;
    char line[256];
    int line_length = snprintf(line, sizeof(line), "%s %s = %d\n", label,
        path && path[0] ? path : path ? "@" : "?", result);
    if (line_length > 0)
        (void) write(descriptor, line, (bnl_size_t) line_length);
    close(descriptor);
}
/* Opt-in tracing of the socket and stat paths used during a device run. */
static void trace_event(const char *label, long value)
{
    static open_fn real_trace_open;
    const char *directory = getenv("BNL_SHM_DIR");
    if (!getenv("BNL_TRACE") || !directory || !directory[0])
        return;
    if (!real_trace_open)
        real_trace_open = (open_fn) dlsym(RTLD_NEXT, "open");
    if (!real_trace_open)
        return;
    char path[512];
    if (snprintf(path, sizeof(path), "%s/trace.log", directory) < 0)
        return;
    int descriptor = real_trace_open(path, 1 | 0100 | 02000, 0600);
    if (descriptor < 0)
        return;
    char line[160];
    int length = snprintf(line, sizeof(line), "%d %s %ld\n", getpid(), label, value);
    if (length > 0)
        (void) write(descriptor, line, (bnl_size_t) length);
    close(descriptor);
}
static const char *private_dir(void)
{
    /* BNL_TRACE_ONLY keeps the process unmodified and only records events. */
    static int trace_only = -1;
    if (trace_only < 0)
        trace_only = getenv("BNL_TRACE_ONLY") ? 1 : 0;
    if (trace_only)
        return 0;
    const char *dir = getenv("BNL_SHM_DIR");
    return dir && dir[0] ? dir : 0;
}

/* Creates every component of a mapped path below the private directory. */
static mkdir_fn real_mkdir(void)
{
    static mkdir_fn fn;
    if (!fn)
        fn = (mkdir_fn) dlsym(RTLD_NEXT, "mkdir");
    return fn;
}

static void make_dirs(char *path)
{
    mkdir_fn mkdir_call = real_mkdir();
    if (!mkdir_call)
        return;
    for (char *cursor = path + 1; *cursor; cursor++) {
        if (*cursor == '/') {
            *cursor = '\0';
            (void) mkdir_call(path, 0700);
            *cursor = '/';
        }
    }
}

/* Maps "<dir>/<base>" or "<dir>/<sub>/<base>" into the caller buffer. */
static int mapped_path(char *buffer, bnl_size_t size, const char *sub, const char *base)
{
    const char *dir = private_dir();
    if (!dir || !base || !base[0])
        return -1;
    int written = sub && sub[0]
        ? snprintf(buffer, size, "%s/%s/%s", dir, sub, base)
        : snprintf(buffer, size, "%s/%s", dir, base);
    if (written < 0 || (bnl_size_t) written >= size)
        return -1;
    make_dirs(buffer);
    return 0;
}

/* Maps "/tmp/<rest>" into "<dir>/tmp/<rest>"; other paths stay untouched. */
static int rewrite_tmp(const char *path, char *buffer, bnl_size_t size)
{
    static const char prefix[] = "/tmp/";
    if (!path || memcmp(path, prefix, sizeof(prefix) - 1) != 0)
        return -1;
    const char *dir = private_dir();
    if (!dir)
        return -1;
    int written = snprintf(buffer, size, "%s/tmp/%s", dir, path + sizeof(prefix) - 1);
    if (written < 0 || (bnl_size_t) written >= size)
        return -1;
    make_dirs(buffer);
    return 0;
}

/* Maps guest prefixes ("/opt/buran=<session>/...") declared in BNL_ROOT_MAP. */
static int map_root_path(const char *path, char *buffer, bnl_size_t size)
{
    const char *map = getenv("BNL_ROOT_MAP");
    if (!map || !map[0] || !path || path[0] != '/')
        return -1;
    const char *cursor = map;
    while (*cursor) {
        const char *end = strchr(cursor, ';');
        bnl_size_t length = end ? (bnl_size_t) (end - cursor) : strlen(cursor);
        const char *equals = 0;
        for (bnl_size_t index = 0; index < length; index++)
            if (cursor[index] == '=')
                equals = cursor + index;
        if (equals && equals != cursor) {
            bnl_size_t guest_length = (bnl_size_t) (equals - cursor);
            if (memcmp(path, cursor, guest_length) == 0 &&
                (path[guest_length] == '/' || path[guest_length] == '\0')) {
                const char *host = equals + 1;
                bnl_size_t host_length = length - guest_length - 1;
                int written = snprintf(buffer, size, "%.*s%s", (int) host_length, host,
                    path + guest_length);
                if (written < 0 || (bnl_size_t) written >= size)
                    return -1;
                make_dirs(buffer);
                return 0;
            }
        }
        if (!end)
            break;
        cursor = end + 1;
    }
    return -1;
}

static int rewrite_path(const char *path, char *buffer, bnl_size_t size)
{
    if (map_root_path(path, buffer, size) == 0)
        return 0;
    return rewrite_tmp(path, buffer, size);
}
static int valid_shm_name(const char *name)
{
    return name && name[0] == '/' && name[1] != '\0' && !strchr(name + 1, '/');
}

/* Splits a simple shell word list: spaces separate, double quotes group. */
static int split_command(char *command, char **arguments, int limit)
{
    int count = 0;
    char *cursor = command;
    while (*cursor && count < limit - 1) {
        while (*cursor == ' ' || *cursor == '\t')
            cursor++;
        if (!*cursor)
            break;
        char *token = cursor;
        int quoted = 0;
        while (*cursor) {
            if (*cursor == '"') {
                quoted = !quoted;
                cursor++;
                continue;
            }
            if (!quoted && (*cursor == ' ' || *cursor == '\t'))
                break;
            cursor++;
        }
        if (*cursor)
            *cursor++ = '\0';
        arguments[count++] = token;
    }
    arguments[count] = 0;
    return count;
}

int shm_open(const char *name, int oflag, unsigned int mode)
{
    static open_fn real_open;
    if (!real_open)
        real_open = (open_fn) dlsym(RTLD_NEXT, "open");
    if (!real_open || !valid_shm_name(name)) {
        errno = EINVAL;
        return -1;
    }
    char path[512];
    if (mapped_path(path, sizeof(path), 0, name + 1) < 0) {
        errno = ENAMETOOLONG;
        return -1;
    }
    return real_open(path, oflag | O_CLOEXEC, mode);
}

int shm_unlink(const char *name)
{
    static unlink_fn real_unlink;
    if (!real_unlink)
        real_unlink = (unlink_fn) dlsym(RTLD_NEXT, "unlink");
    if (!real_unlink || !valid_shm_name(name)) {
        errno = EINVAL;
        return -1;
    }
    char path[512];
    if (mapped_path(path, sizeof(path), 0, name + 1) < 0) {
        errno = ENAMETOOLONG;
        return -1;
    }
    return real_unlink(path);
}

int open(const char *path, int flags, ...)
{
    static open_fn real_open;
    if (!real_open)
        real_open = (open_fn) dlsym(RTLD_NEXT, "open");
    if (!real_open) {
        errno = EINVAL;
        return -1;
    }
    __builtin_va_list arguments;
    __builtin_va_start(arguments, flags);
    unsigned int mode = __builtin_va_arg(arguments, unsigned int);
    __builtin_va_end(arguments);

    char mapped[512];
    const char *use = path;
    if (rewrite_path(path, mapped, sizeof(mapped)) == 0)
        use = mapped;
    return real_open(use, flags, mode);
}

int open64(const char *path, int flags, ...)
{
    static open_fn real_open64;
    if (!real_open64)
        real_open64 = (open_fn) dlsym(RTLD_NEXT, "open64");
    if (!real_open64) {
        errno = EINVAL;
        return -1;
    }
    __builtin_va_list arguments;
    __builtin_va_start(arguments, flags);
    unsigned int mode = __builtin_va_arg(arguments, unsigned int);
    __builtin_va_end(arguments);

    char mapped[512];
    const char *use = path;
    if (rewrite_path(path, mapped, sizeof(mapped)) == 0)
        use = mapped;
    return real_open64(use, flags, mode);
}

int unlink(const char *path)
{
    static unlink_fn real_unlink;
    if (!real_unlink)
        real_unlink = (unlink_fn) dlsym(RTLD_NEXT, "unlink");
    if (!real_unlink) {
        errno = EINVAL;
        return -1;
    }
    char mapped[512];
    const char *use = path;
    if (rewrite_path(path, mapped, sizeof(mapped)) == 0)
        use = mapped;
    return real_unlink(use);
}

int mkdir(const char *path, unsigned int mode)
{
    mkdir_fn mkdir_call = real_mkdir();
    if (!mkdir_call) {
        errno = EINVAL;
        return -1;
    }
    char mapped[512];
    const char *use = path;
    if (rewrite_path(path, mapped, sizeof(mapped)) == 0)
        use = mapped;
    return mkdir_call(use, mode);
}

int bind(int descriptor, const void *address, unsigned int length)
{
    static bind_fn real_bind;
    if (!real_bind)
        real_bind = (bind_fn) dlsym(RTLD_NEXT, "bind");
    if (!real_bind) {
        errno = EINVAL;
        return -1;
    }

    const struct bnl_sockaddr_un *unix_address = address;
    if (unix_address && unix_address->family == AF_UNIX &&
        length > sizeof(unsigned short)) {
        char mapped[512];
        if (rewrite_path(unix_address->path, mapped, sizeof(mapped)) == 0) {
            bnl_size_t path_length = strlen(mapped);
            if (path_length < PATH_LIMIT) {
                struct bnl_sockaddr_un rewritten;
                rewritten.family = AF_UNIX;
                memcpy(rewritten.path, mapped, path_length + 1);
                return real_bind(
                    descriptor, &rewritten,
                    (unsigned int) (sizeof(unsigned short) + path_length + 1));
            }
        }
    }
    return real_bind(descriptor, address, length);
}

int connect(int descriptor, const void *address, unsigned int length)
{
    static int (*real_connect)(int, const void *, unsigned int);
    if (!real_connect)
        real_connect = (int (*)(int, const void *, unsigned int)) dlsym(RTLD_NEXT, "connect");
    if (!real_connect) {
        errno = EINVAL;
        return -1;
    }
    if (!address) {
        int result = real_connect(descriptor, address, length);
        trace("connect-null", "", result < 0 ? -errno : 0);
        return result;
    }

    const struct bnl_sockaddr_un *unix_address = address;
    if (unix_address->family != AF_UNIX) {
        int result = real_connect(descriptor, address, length);
        trace("connect-inet", "", result < 0 ? -errno : 0);
        return result;
    }

    char mapped[512];
    if (rewrite_path(unix_address->path, mapped, sizeof(mapped)) == 0) {
        bnl_size_t path_length = strlen(mapped);
        if (path_length < PATH_LIMIT) {
            struct bnl_sockaddr_un rewritten;
            rewritten.family = AF_UNIX;
            memcpy(rewritten.path, mapped, path_length + 1);
            int result = real_connect(
                descriptor, &rewritten,
                (unsigned int) (sizeof(unsigned short) + path_length + 1));
            trace("connect-file", mapped, result < 0 ? -errno : 0);
            return result;
        }
    }

    int result = real_connect(descriptor, address, length);
    trace("connect-abstract", unix_address->path[0] ? unix_address->path : "@",
        result < 0 ? -errno : 0);
    return result;
}
/* wlroots stats and inspects /tmp/.X11-unix before binding there. */
static void ensure_parent_dir(const char *mapped)
{
    mkdir_fn mkdir_call = real_mkdir();
    if (mkdir_call)
        (void) mkdir_call(mapped, 0700);
}
int access(const char *path, int mode)
{
    static int (*real_access)(const char *, int);
    if (!real_access)
        real_access = (int (*)(const char *, int)) dlsym(RTLD_NEXT, "access");
    if (!real_access) {
        errno = EINVAL;
        return -1;
    }
    char mapped[512];
    const char *use = path;
    if (rewrite_path(path, mapped, sizeof(mapped)) == 0) {
        ensure_parent_dir(mapped);
        use = mapped;
    }
    return real_access(use, mode);
}

int stat(const char *path, void *info)
{
    static int (*real_stat)(const char *, void *);
    if (!real_stat)
        real_stat = (int (*)(const char *, void *)) dlsym(RTLD_NEXT, "stat");
    if (!real_stat) {
        errno = EINVAL;
        return -1;
    }
    char mapped[512];
    const char *use = path;
    if (rewrite_path(path, mapped, sizeof(mapped)) == 0) {
        ensure_parent_dir(mapped);
        use = mapped;
    }
    return real_stat(use, info);
}

int lstat(const char *path, void *info)
{
    static int (*real_lstat)(const char *, void *);
    if (!real_lstat)
        real_lstat = (int (*)(const char *, void *)) dlsym(RTLD_NEXT, "lstat");
    if (!real_lstat) {
        errno = EINVAL;
        return -1;
    }
    char mapped[512];
    const char *use = path;
    if (rewrite_path(path, mapped, sizeof(mapped)) == 0) {
        ensure_parent_dir(mapped);
        use = mapped;
    }
    return real_lstat(use, info);
}
/*
 * Xwayland reports -displayfd readiness before it accepts X11 clients, and
 * Gamescope's steamcompmgr exits when its single XOpenDisplay(":0") fails.
 * Retry for a short while so the display connection waits for the server.
 */
int accept(int descriptor, void *address, unsigned int *length)
{
    static int (*real_accept)(int, void *, unsigned int *);
    if (!real_accept)
        real_accept = (int (*)(int, void *, unsigned int *)) dlsym(RTLD_NEXT, "accept");
    if (!real_accept) {
        errno = EINVAL;
        return -1;
    }
    int result = real_accept(descriptor, address, length);
    trace_event("accept", result < 0 ? -errno : result);
    return result;
}

int accept4(int descriptor, void *address, unsigned int *length, int flags)
{
    static int (*real_accept4)(int, void *, unsigned int *, int);
    if (!real_accept4)
        real_accept4 = (int (*)(int, void *, unsigned int *, int)) dlsym(RTLD_NEXT, "accept4");
    if (!real_accept4) {
        errno = EINVAL;
        return -1;
    }
    int result = real_accept4(descriptor, address, length, flags);
    trace_event("accept4", result < 0 ? -errno : result);
    return result;
}

int stat64(const char *path, void *info)
{
    static int (*real_stat64)(const char *, void *);
    if (!real_stat64)
        real_stat64 = (int (*)(const char *, void *)) dlsym(RTLD_NEXT, "stat64");
    if (!real_stat64) {
        errno = EINVAL;
        return -1;
    }
    char mapped[512];
    const char *use = path;
    if (rewrite_path(path, mapped, sizeof(mapped)) == 0) {
        ensure_parent_dir(mapped);
        use = mapped;
    }
    return real_stat64(use, info);
}

int lstat64(const char *path, void *info)
{
    static int (*real_lstat64)(const char *, void *);
    if (!real_lstat64)
        real_lstat64 = (int (*)(const char *, void *)) dlsym(RTLD_NEXT, "lstat64");
    if (!real_lstat64) {
        errno = EINVAL;
        return -1;
    }
    char mapped[512];
    const char *use = path;
    if (rewrite_path(path, mapped, sizeof(mapped)) == 0) {
        ensure_parent_dir(mapped);
        use = mapped;
    }
    return real_lstat64(use, info);
}
static void abort_log(const char *text)
{
    static open_fn real_open;
    const char *dir = getenv("BNL_SHM_DIR");
    if (!dir || !dir[0])
        return;
    if (!real_open)
        real_open = (open_fn) dlsym(RTLD_NEXT, "open");
    if (!real_open)
        return;
    char path[512];
    if (snprintf(path, sizeof(path), "%s/abort.log", dir) < 0)
        return;
    int descriptor = real_open(path, 1 | 0100 | 02000, 0600);
    if (descriptor < 0)
        return;
    (void) write(descriptor, text, strlen(text));
    (void) write(descriptor, "\n", 1);
    close(descriptor);
}

void __assert_fail(const char *assertion, const char *file, unsigned int line,
    const char *function)
{
    static void (*real_assert_fail)(const char *, const char *, unsigned int, const char *);
    if (!real_assert_fail)
        real_assert_fail = (void (*)(const char *, const char *, unsigned int, const char *))
            dlsym(RTLD_NEXT, "__assert_fail");
    char message[512];
    if (snprintf(message, sizeof(message), "ASSERT %s at %s:%u (%s)", assertion,
            file ? file : "?", line, function ? function : "?") > 0)
        abort_log(message);
    if (real_assert_fail)
        real_assert_fail(assertion, file, line, function);
    _exit(134);
}

struct bnl_dl_info {
    const char *filename;
    void *base;
    const char *symbol;
    void *address;
};

extern int dladdr(const void *address, void *info);
extern int backtrace(void **buffer, int size);
extern void backtrace_symbols_fd(void *const *buffer, int size, int descriptor);

void abort(void)
{
    void *frames[32];
    int count = backtrace(frames, 32);
    char buffer[256];
    int length = snprintf(buffer, sizeof(buffer), "ABORT caller=%p frames=%d", __builtin_return_address(0), count);
    if (length > 0) {
        struct bnl_dl_info info;
        memset(&info, 0, sizeof(info));
        if (dladdr(__builtin_return_address(0), &info) != 0) {
            int extra = snprintf(buffer + length, sizeof(buffer) - (bnl_size_t) length,
                " at %s+%s", info.filename ? info.filename : "?",
                info.symbol ? info.symbol : "?");
            if (extra > 0)
                length += extra;
        }
        abort_log(buffer);
    }
    {
        static open_fn real_open;
        const char *dir = getenv("BNL_SHM_DIR");
        if (dir && dir[0] && (real_open || (real_open = (open_fn) dlsym(RTLD_NEXT, "open")) != 0)) {
            char path[512];
            if (snprintf(path, sizeof(path), "%s/abort.log", dir) > 0) {
                int descriptor = real_open(path, 1 | 0100 | 02000, 0600);
                if (descriptor >= 0) {
                    backtrace_symbols_fd(frames, count, descriptor);
                    close(descriptor);
                }
            }
        }
    }
    static void (*real_abort)(void);
    if (!real_abort)
        real_abort = (void (*)(void)) dlsym(RTLD_NEXT, "abort");
    if (real_abort)
        real_abort();
    _exit(134);
}
__attribute__((constructor)) static void restore_wayland_socket(void)
{
    const char *socket_value = getenv("BNL_WAYLAND_FD");
    if (socket_value && socket_value[0] && !getenv("WAYLAND_SOCKET"))
        setenv("WAYLAND_SOCKET", socket_value, 1);
}

__attribute__((constructor)) static void check_wayland_socket(void)
{
    {
        static open_fn real_env_open;
        const char *dir = getenv("BNL_SHM_DIR");
        if (dir && dir[0]) {
            if (!real_env_open)
                real_env_open = (open_fn) dlsym(RTLD_NEXT, "open");
            if (real_env_open) {
                char path[512];
                if (snprintf(path, sizeof(path), "%s/xwayland-env.log", dir) > 0) {
                    int log = real_env_open(path, 1 | 0100 | 02000, 0600);
                    if (log >= 0) {
                        extern char **environ;
                        for (char **entry = environ; *entry; entry++) {
                            const char *equals = strchr(*entry, 61);
                            int name_length = equals ? (int) (equals - *entry) : (int) strlen(*entry);
                            char line[512];
                            int written = snprintf(line, sizeof(line), "ENV %.*s\\n", name_length, *entry);
                            if (written > 0)
                                (void) write(log, line, (bnl_size_t) written);
                        }
                        close(log);
                    }
                }
            }
        }
    }
    const char *value = getenv("WAYLAND_SOCKET");
    if (!value) {
        trace_event("wayland-socket", -1);
        return;
    }
    int descriptor = atoi(value);
    trace_event("wayland-fd", descriptor);
    trace_event("wayland-flags", fcntl(descriptor, 1));
    int type = -1;
    unsigned int type_length = sizeof(type);
    trace_event("wayland-type",
        getsockopt(descriptor, 1, 3, &type, &type_length) == 0 ? type : -errno);
    char address[128];
    unsigned int address_length = sizeof(address);
    trace_event("wayland-peer",
        getpeername(descriptor, address, &address_length) == 0 ? 0 : -errno);
}
void *XOpenDisplay(const char *name)
{
    static void *(*real_open_display)(const char *);
    static int (*real_usleep)(unsigned int);
    if (!real_open_display)
        real_open_display = (void *(*)(const char *)) dlsym(RTLD_NEXT, "XOpenDisplay");
    if (!real_usleep)
        real_usleep = (int (*)(unsigned int)) dlsym(RTLD_NEXT, "usleep");
    if (!real_open_display)
        return 0;
    for (int attempt = 0; attempt < 300; attempt++) {
        void *display = real_open_display(name);
        trace_event("xopen", (long) (bnl_size_t) display);
        if (display)
            return display;
        if (real_usleep)
            real_usleep(10000);
        else
            break;
    }
    return 0;
}
int system(const char *command)
{
    static int (*real_fork)(void);
    static int (*real_execv)(const char *, char *const[]);
    static int (*real_waitpid)(int, int *, int);
    static char *(*real_strdup)(const char *);
    static void (*real_free)(void *);
    if (!real_fork)
        real_fork = (int (*)(void)) dlsym(RTLD_NEXT, "fork");
    if (!real_execv)
        real_execv = (int (*)(const char *, char *const[])) dlsym(RTLD_NEXT, "execv");
    if (!real_waitpid)
        real_waitpid = (int (*)(int, int *, int)) dlsym(RTLD_NEXT, "waitpid");
    if (!real_strdup)
        real_strdup = (char *(*)(const char *)) dlsym(RTLD_NEXT, "strdup");
    if (!real_free)
        real_free = (void (*)(void *)) dlsym(RTLD_NEXT, "free");
    if (!real_fork || !real_execv || !real_waitpid || !real_strdup || !real_free)
        return 127;
    if (!command)
        return 1;

    char *copy = real_strdup(command);
    if (!copy)
        return 127;
    char *arguments[64];
    int count = split_command(copy, arguments, 64);
    if (count == 0) {
        real_free(copy);
        return 0;
    }
    int status = -1;
    int child = real_fork();
    if (child == 0) {
        real_execv(arguments[0], arguments);
        _exit(127);
    }
    if (child > 0)
        real_waitpid(child, &status, 0);
    real_free(copy);
    return status;
}

static struct {
    void *stream;
    int child;
} popen_children[16];

void *popen(const char *command, const char *type)
{
    static int (*real_fork)(void);
    static int (*real_execv)(const char *, char *const[]);
    static int (*real_pipe)(int[2]);
    static int (*real_dup2)(int, int);
    static int (*real_close)(int);
    static void *(*real_fdopen)(int, const char *);
    static char *(*real_strdup)(const char *);
    static void (*real_free)(void *);
    if (!real_fork)
        real_fork = (int (*)(void)) dlsym(RTLD_NEXT, "fork");
    if (!real_execv)
        real_execv = (int (*)(const char *, char *const[])) dlsym(RTLD_NEXT, "execv");
    if (!real_pipe)
        real_pipe = (int (*)(int[2])) dlsym(RTLD_NEXT, "pipe");
    if (!real_dup2)
        real_dup2 = (int (*)(int, int)) dlsym(RTLD_NEXT, "dup2");
    if (!real_close)
        real_close = (int (*)(int)) dlsym(RTLD_NEXT, "close");
    if (!real_fdopen)
        real_fdopen = (void *(*)(int, const char *)) dlsym(RTLD_NEXT, "fdopen");
    if (!real_strdup)
        real_strdup = (char *(*)(const char *)) dlsym(RTLD_NEXT, "strdup");
    if (!real_free)
        real_free = (void (*)(void *)) dlsym(RTLD_NEXT, "free");
    if (!real_fork || !real_execv || !real_pipe || !real_dup2 || !real_close ||
        !real_fdopen || !real_strdup || !real_free || !command || !type)
        return 0;

    char *copy = real_strdup(command);
    if (!copy)
        return 0;
    char *arguments[64];
    int count = split_command(copy, arguments, 64);
    if (count == 0) {
        real_free(copy);
        return 0;
    }
    int descriptors[2];
    if (real_pipe(descriptors) != 0) {
        real_free(copy);
        return 0;
    }
    int reading = type[0] == 'r';
    int child = real_fork();
    if (child == 0) {
        if (reading)
            real_dup2(descriptors[1], 1);
        else
            real_dup2(descriptors[0], 0);
        real_close(descriptors[0]);
        real_close(descriptors[1]);
        real_execv(arguments[0], arguments);
        _exit(127);
    }
    real_free(copy);
    if (child < 0) {
        real_close(descriptors[0]);
        real_close(descriptors[1]);
        return 0;
    }
    int keep = reading ? descriptors[0] : descriptors[1];
    real_close(reading ? descriptors[1] : descriptors[0]);
    void *stream = real_fdopen(keep, reading ? "r" : "w");
    if (!stream) {
        real_close(keep);
        return 0;
    }
    for (int slot = 0; slot < 16; slot++) {
        if (!popen_children[slot].stream) {
            popen_children[slot].stream = stream;
            popen_children[slot].child = child;
            break;
        }
    }
    return stream;
}

int pclose(void *stream)
{
    static int (*real_fclose)(void *);
    static int (*real_waitpid)(int, int *, int);
    if (!real_fclose)
        real_fclose = (int (*)(void *)) dlsym(RTLD_NEXT, "fclose");
    if (!real_waitpid)
        real_waitpid = (int (*)(int, int *, int)) dlsym(RTLD_NEXT, "waitpid");
    if (!real_fclose || !real_waitpid)
        return -1;
    int child = -1;
    for (int slot = 0; slot < 16; slot++) {
        if (popen_children[slot].stream == stream) {
            child = popen_children[slot].child;
            popen_children[slot].stream = 0;
            popen_children[slot].child = 0;
            break;
        }
    }
    real_fclose(stream);
    if (child < 0)
        return -1;
    int status = -1;
    real_waitpid(child, &status, 0);
    return status;
}

/*
 * xorg's Popen on this build forks and calls execl("/bin/sh", "sh", "-c", ...).
 * The bionic shell cannot start while this glibc object is in LD_PRELOAD, so
 * shell commands are split and executed directly.
 */
int execl(const char *path, const char *argument0, ...)
{
    trace_event("execl", path ? 1 : 0);
    static int (*real_execv)(const char *, char *const[]);
    static char *(*real_strdup)(const char *);
    if (!real_execv)
        real_execv = (int (*)(const char *, char *const[])) dlsym(RTLD_NEXT, "execv");
    if (!real_strdup)
        real_strdup = (char *(*)(const char *)) dlsym(RTLD_NEXT, "strdup");
    if (!real_execv)
        return -1;

    char *arguments[64];
    int count = 0;
    __builtin_va_list values;
    __builtin_va_start(values, argument0);
    arguments[count++] = (char *) argument0;
    while (count < 63) {
        char *next = __builtin_va_arg(values, char *);
        arguments[count++] = next;
        if (!next)
            break;
    }
    __builtin_va_end(values);
    arguments[count < 64 ? count : 63] = 0;

    /* Drop the trailing NULL from the count when indexing fixed arguments. */
    int fixed = 0;
    while (fixed < count && arguments[fixed])
        fixed++;

    const char *shell = path ? strchr(path, '/') : 0;
    int is_shell = path && (memcmp(path, "/bin/sh", 8) == 0 || (shell && memcmp(shell, "/sh", 4) == 0));
    if (is_shell && fixed >= 3 && arguments[1] && memcmp(arguments[1], "-c", 3) == 0 &&
        arguments[2] && real_strdup) {
        char *copy = real_strdup(arguments[2]);
        if (copy) {
            char *expanded[64];
            int expanded_count = split_command(copy, expanded, 64);
            if (expanded_count > 0) {
                static char resolved[512];
                const char *session = getenv("BNL_SESSION");
                if (expanded[0][0] != '/' && session && session[0]) {
                    const char *relative = expanded[0];
                    if (relative[0] == '.' && relative[1] == '/')
                        relative += 2;
                    snprintf(resolved, sizeof(resolved), "%s/%s", session, relative);
                    expanded[0] = resolved;
                }
                real_execv(expanded[0], expanded);
            }
        }
    }
    /* A bionic program cannot load the glibc shim; keep the child environment clean. */
    unsetenv("LD_PRELOAD");
    return real_execv(path, arguments);
}
int drmGetDeviceFromDevId(bnl_dev_t dev_id, unsigned int flags, void **device)
{
    static drm_from_devid_fn real_from_devid;
    static drm_from_fd_fn real_from_fd;
    static open_fn real_open;

    if (!real_from_devid)
        real_from_devid = (drm_from_devid_fn) dlsym(RTLD_NEXT, "drmGetDeviceFromDevId");
    if (real_from_devid && real_from_devid(dev_id, flags, device) == 0)
        return 0;

    if (!real_from_fd)
        real_from_fd = (drm_from_fd_fn) dlsym(RTLD_NEXT, "drmGetDevice2");
    if (!real_open)
        real_open = (open_fn) dlsym(RTLD_NEXT, "open");
    if (!real_from_fd || !real_open)
        return -1;

    int descriptor = real_open(drm_render_node, O_RDWR | O_CLOEXEC, 0);
    if (descriptor < 0)
        return -1;
    int result = real_from_fd(descriptor, flags, device);
    close(descriptor);
    return result;
}
