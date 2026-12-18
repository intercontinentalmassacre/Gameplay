/*
 * Static bionic launcher for programs that must run through the packaged
 * glibc loader, started from a process whose environment carries a glibc
 * LD_PRELOAD.
 *
 * wlroots starts Xwayland with execvp(WLR_XWAYLAND) and Xwayland starts
 * "xkbcomp" through /bin/sh -c. A shell script cannot be used for either:
 * bionic's linker sees the Gamescope host shim in LD_PRELOAD, cannot resolve
 * its glibc symbols and aborts the exec. A static executable has no dynamic
 * linker, so it starts regardless, then sets up the glibc side itself.
 *
 * It is installed twice: as the Xwayland stand-in (WLR_XWAYLAND) and as
 * bnlbin/xkbcomp. argv[0] selects the target; the paths come from the
 * environment so one binary serves every session.
 *
 * For Xwayland the launcher also supplies what wlroots does not: -nolock
 * (Android has no /tmp, so the lock file is skipped) and -xkbdir, without
 * which Xwayland would look for its keymap data under the compiled-in
 * /usr/share/X11/xkb.
 */
#include <stdlib.h>
#include <string.h>
#include <fcntl.h>
#include <stdio.h>
#include <sys/wait.h>
#include <sys/prctl.h>
#include <signal.h>
#include <unistd.h>

#define BNL_TRACE_ENABLED (getenv("BNL_TRACE") != 0)

static int looks_like(const char *path, const char *name)
{
    size_t path_length = path ? strlen(path) : 0;
    size_t name_length = strlen(name);
    return path_length >= name_length &&
        strcmp(path + path_length - name_length, name) == 0;
}

/* Opt-in dump of argv and the inherited fd table right before exec. */
static void trace_state(int argc, char **argv, const char *session)
{
    if (!getenv("BNL_TRACE") || !session || !session[0])
        return;
    char path[512];
    if (snprintf(path, sizeof(path), "%s/launcher.log", session) < 0)
        return;
    int log = open(path, O_WRONLY | O_CREAT | O_APPEND, 0600);
    if (log < 0)
        return;
    char line[640];
    extern char **environ;
    for (char **entry = environ; *entry; entry++) {
        const char *equals = strchr(*entry, '=');
        int name_length = equals ? (int) (equals - *entry) : (int) strlen(*entry);
        int written = snprintf(line, sizeof(line), "ENV %.*s\\n", name_length, *entry);
        if (written > 0)
            (void) write(log, line, (size_t) written);
    }
    const char *wayland_socket = getenv("WAYLAND_SOCKET");
    if (wayland_socket) {
        int fd = atoi(wayland_socket);
        char entry[64];
        snprintf(entry, sizeof(entry), "/proc/self/fd/%d", fd);
        char target[512];
        ssize_t size = readlink(entry, target, sizeof(target) - 1);
        if (size > 0) {
            target[size] = 0;
            int length = snprintf(line, sizeof(line), "WAYLAND_SOCKET=%s -> %s\\n", wayland_socket, target);
            if (length > 0)
                (void) write(log, line, (size_t) length);
        } else {
            int length = snprintf(line, sizeof(line), "WAYLAND_SOCKET=%s -> unreadable\\n", wayland_socket);
            if (length > 0)
                (void) write(log, line, (size_t) length);
        }
    } else {
        (void) write(log, "WAYLAND_SOCKET unset\\n", 21);
    }
    for (int index = 0; index < argc; index++) {
        int length = snprintf(line, sizeof(line), "argv[%d]=%s\n", index, argv[index]);
        if (length > 0)
            (void) write(log, line, (size_t) length);
    }
    for (int descriptor = 0; descriptor < 64; descriptor++) {
        char entry[64];
        snprintf(entry, sizeof(entry), "/proc/self/fd/%d", descriptor);
        char target[512];
        ssize_t read = readlink(entry, target, sizeof(target) - 1);
        if (read <= 0)
            continue;
        target[read] = '\0';
        int length = snprintf(line, sizeof(line), "fd %d -> %s\n", descriptor, target);
        if (length > 0)
            (void) write(log, line, (size_t) length);
    }
    close(log);
}
int main(int argc, char **argv)
{
    if (argc == 2 && strcmp(argv[1], "--keep-alive") == 0) {
        pid_t parent = getppid();
        if (parent == 1 || prctl(PR_SET_PDEATHSIG, SIGKILL) < 0 || getppid() != parent)
            return 1;
        for (;;)
            pause();
    }

    /* Xwayland resolves its patched keymap compiler relative to the session. */
    const char *session = getenv("BNL_SESSION");
    if (session && session[0])
        (void) chdir(session);
    trace_state(argc, argv, session);

    const char *loader = getenv("BNL_LAUNCH_LOADER");
    const char *libraries = getenv("BNL_LAUNCH_LIBS");
    int is_xkbcomp = looks_like(argv[0], "xkbcomp");
    const char *program = is_xkbcomp
        ? getenv("BNL_XKBCOMP_BIN")
        : getenv("BNL_XWAYLAND_BIN");
    if (!is_xkbcomp && session && argc > 1 && argv[1][0] == ':') {
        int fd = open("display", O_WRONLY | O_CREAT | O_TRUNC, 0600);
        if (fd < 0) return 127;
        size_t length = strlen(argv[1]);
        ssize_t written = write(fd, argv[1], length);
        close(fd);
        if (written != (ssize_t)length) return 127;
    }
    if (!loader || !libraries || !program || !program[0])
        return 127;

    /* Neither program needs the host shim, and their shell cannot load it. */
    /*
     * Xwayland runs with the host shim so socket behaviour lands in the trace
     * file; the shim's execl override keeps the bionic shell out of the way.
     */
    const char *preload = getenv("BNL_LAUNCH_PRELOAD");
    if (!is_xkbcomp && getenv("BNL_XWAYLAND_PRELOAD") && preload && preload[0]) {
        setenv("LD_PRELOAD", preload, 1);
        /* Only Xwayland is traced without path rewriting; Gamescope needs it. */
        setenv("BNL_TRACE_ONLY", "1", 1);
    } else {
        unsetenv("LD_PRELOAD");
    }

    char **arguments = calloc((size_t) argc + 12, sizeof(char *));
    if (!arguments)
        return 127;
    int index = 0;
    arguments[index++] = (char *) loader;
    arguments[index++] = "--library-path";
    arguments[index++] = (char *) libraries;
    arguments[index++] = "--inhibit-cache";
    arguments[index++] = (char *) program;
    for (int next = 1; next < argc; next++) {
        /* Xwayland exits cleanly right after readiness with -terminate here. */
        if (strcmp(argv[next], "-terminate") == 0)
            continue;
        arguments[index++] = argv[next];
    }
    if (!is_xkbcomp) {
        /* On KGSL, Mesa can retry EGL without a DRM render node. Keep
         * that Gallium path on Zink: Xwayland rejects llvmpipe for glamor. */
        if (setenv("GALLIUM_DRIVER", "zink", 1) != 0)
            return 127;
        const char *xkbdir = getenv("BNL_XWAYLAND_XKBDIR");
        arguments[index++] = "-nolock";
        /* Wine's Android SysV shim and Xwayland do not share segment IDs. */
        arguments[index++] = "-extension";
        arguments[index++] = "MIT-SHM";
        char *authority = getenv("XAUTHORITY");
        if (authority && authority[0]) {
            arguments[index++] = "-auth";
            arguments[index++] = authority;
        } else {
            arguments[index++] = "-ac";
        }
        if (xkbdir && xkbdir[0]) {
            arguments[index++] = "-xkbdir";
            arguments[index++] = (char *) xkbdir;
        }
    }
    arguments[index] = NULL;

    /* Diagnostic: keep a parent that records the child's exit status. */
    if (!is_xkbcomp && getenv("BNL_LAUNCH_WAIT")) {
        pid_t child = fork();
        if (child == 0) {
            /* Gamescope exposes its own display; use it when the preconnected fd is gone. */
    if (!is_xkbcomp) {
        const char *forced = getenv("BNL_XWAYLAND_WAYLAND");
        const char *own_display = forced && forced[0] ? forced : getenv("GAMESCOPE_WAYLAND_DISPLAY");
        const char *runtime_dir = getenv("XDG_RUNTIME_DIR");
        const char *old_display = getenv("WAYLAND_DISPLAY");
        const char *socket_value = getenv("WAYLAND_SOCKET");
        if (socket_value && socket_value[0])
            setenv("BNL_WAYLAND_FD", socket_value, 1);
        if (own_display && own_display[0]) {
            setenv("WAYLAND_DISPLAY", own_display, 1);
            unsetenv("WAYLAND_SOCKET");
        }
        if (BNL_TRACE_ENABLED && session && session[0]) {
            char probe[512];
            int length = snprintf(probe, sizeof(probe), "%s/env.log", session);
            int log = length > 0 ? open(probe, O_WRONLY | O_CREAT | O_APPEND, 0600) : -1;
            if (log >= 0) {
                char line[768];
                int written = snprintf(line, sizeof(line),
                    "GAMESCOPE_WAYLAND_DISPLAY=%s WAYLAND_DISPLAY=%s XDG_RUNTIME_DIR=%s\\n",
                    own_display ? own_display : "(null)",
                    old_display ? old_display : "(null)",
                    runtime_dir ? runtime_dir : "(null)");
                if (written > 0)
                    (void) write(log, line, (size_t) written);
                if (own_display && runtime_dir) {
                    char socket_path[512];
                    snprintf(socket_path, sizeof(socket_path), "%s/%s", runtime_dir, own_display);
                    written = snprintf(line, sizeof(line), "socket %s exists=%d\\n",
                        socket_path, access(socket_path, 0) == 0 ? 1 : 0);
                    if (written > 0)
                        (void) write(log, line, (size_t) written);
                }
                close(log);
            }
        }
    }

    /* Inherited sockets must survive exec even if someone set FD_CLOEXEC. */
    if (!is_xkbcomp) {
        const char *socket_value = getenv("WAYLAND_SOCKET");
        if (socket_value) {
            int descriptor = atoi(socket_value);
            if (descriptor > 2) {
                int flags = fcntl(descriptor, F_GETFD);
                if (flags >= 0)
                    (void) fcntl(descriptor, F_SETFD, flags & ~FD_CLOEXEC);
            }
        }
    }

    if (!is_xkbcomp && BNL_TRACE_ENABLED && session && session[0]) {
        char stderr_path[512];
        if (snprintf(stderr_path, sizeof(stderr_path), "%s/xwayland-stderr.log", session) > 0) {
            int log = open(stderr_path, O_WRONLY | O_CREAT | O_APPEND, 0600);
            if (log >= 0) {
                dup2(log, 2);
                close(log);
            }
        }
    }

    execv(loader, arguments);
            _exit(127);
        }
        if (child > 0) {
            int status = 0;
            (void) waitpid(child, &status, 0);
            char path[512];
            int written = snprintf(path, sizeof(path), "%s/xwayland-exit.log", session);
            if (written > 0 && written < (int) sizeof(path)) {
                int descriptor = open(path, O_WRONLY | O_CREAT | O_APPEND, 0600);
                if (descriptor >= 0) {
                    char line[128];
                    int length = snprintf(line, sizeof(line), "exit status=%d signal=%d\n",
                        WIFEXITED(status) ? WEXITSTATUS(status) : -1,
                        WIFSIGNALED(status) ? WTERMSIG(status) : 0);
                    if (length > 0)
                        (void) write(descriptor, line, (size_t) length);
                    close(descriptor);
                }
            }
            return WIFEXITED(status) ? WEXITSTATUS(status) : 1;
        }
    }

    /* Gamescope exposes its own display; use it when the preconnected fd is gone. */
    if (!is_xkbcomp) {
        const char *forced = getenv("BNL_XWAYLAND_WAYLAND");
        const char *own_display = forced && forced[0] ? forced : getenv("GAMESCOPE_WAYLAND_DISPLAY");
        const char *runtime_dir = getenv("XDG_RUNTIME_DIR");
        const char *old_display = getenv("WAYLAND_DISPLAY");
        const char *socket_value = getenv("WAYLAND_SOCKET");
        if (socket_value && socket_value[0])
            setenv("BNL_WAYLAND_FD", socket_value, 1);
        if (own_display && own_display[0]) {
            setenv("WAYLAND_DISPLAY", own_display, 1);
            unsetenv("WAYLAND_SOCKET");
        }
        if (BNL_TRACE_ENABLED && session && session[0]) {
            char probe[512];
            int length = snprintf(probe, sizeof(probe), "%s/env.log", session);
            int log = length > 0 ? open(probe, O_WRONLY | O_CREAT | O_APPEND, 0600) : -1;
            if (log >= 0) {
                char line[768];
                int written = snprintf(line, sizeof(line),
                    "GAMESCOPE_WAYLAND_DISPLAY=%s WAYLAND_DISPLAY=%s XDG_RUNTIME_DIR=%s\\n",
                    own_display ? own_display : "(null)",
                    old_display ? old_display : "(null)",
                    runtime_dir ? runtime_dir : "(null)");
                if (written > 0)
                    (void) write(log, line, (size_t) written);
                if (own_display && runtime_dir) {
                    char socket_path[512];
                    snprintf(socket_path, sizeof(socket_path), "%s/%s", runtime_dir, own_display);
                    written = snprintf(line, sizeof(line), "socket %s exists=%d\\n",
                        socket_path, access(socket_path, 0) == 0 ? 1 : 0);
                    if (written > 0)
                        (void) write(log, line, (size_t) written);
                }
                close(log);
            }
        }
    }

    /* Inherited sockets must survive exec even if someone set FD_CLOEXEC. */
    if (!is_xkbcomp) {
        const char *socket_value = getenv("WAYLAND_SOCKET");
        if (socket_value) {
            int descriptor = atoi(socket_value);
            if (descriptor > 2) {
                int flags = fcntl(descriptor, F_GETFD);
                if (flags >= 0)
                    (void) fcntl(descriptor, F_SETFD, flags & ~FD_CLOEXEC);
            }
        }
    }

    if (!is_xkbcomp && BNL_TRACE_ENABLED && session && session[0]) {
        char stderr_path[512];
        if (snprintf(stderr_path, sizeof(stderr_path), "%s/xwayland-stderr.log", session) > 0) {
            int log = open(stderr_path, O_WRONLY | O_CREAT | O_APPEND, 0600);
            if (log >= 0) {
                dup2(log, 2);
                close(log);
            }
        }
    }

    execv(loader, arguments);
    return 127;
}
