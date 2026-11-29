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
#include <unistd.h>

static int looks_like(const char *path, const char *name)
{
    size_t path_length = path ? strlen(path) : 0;
    size_t name_length = strlen(name);
    return path_length >= name_length &&
        strcmp(path + path_length - name_length, name) == 0;
}

int main(int argc, char **argv)
{
    /* Xwayland resolves its patched keymap compiler relative to the session. */
    const char *session = getenv("BNL_SESSION");
    if (session && session[0])
        (void) chdir(session);

    const char *loader = getenv("BNL_LAUNCH_LOADER");
    const char *libraries = getenv("BNL_LAUNCH_LIBS");
    int is_xkbcomp = looks_like(argv[0], "xkbcomp");
    const char *program = is_xkbcomp
        ? getenv("BNL_XKBCOMP_BIN")
        : getenv("BNL_XWAYLAND_BIN");
    if (!loader || !libraries || !program || !program[0])
        return 127;

    /* Neither program needs the host shim, and their shell cannot load it. */
    unsetenv("LD_PRELOAD");

    char **arguments = calloc((size_t) argc + 8, sizeof(char *));
    if (!arguments)
        return 127;
    int index = 0;
    arguments[index++] = (char *) loader;
    arguments[index++] = "--library-path";
    arguments[index++] = (char *) libraries;
    arguments[index++] = "--inhibit-cache";
    arguments[index++] = (char *) program;
    for (int next = 1; next < argc; next++)
        arguments[index++] = argv[next];
    if (!is_xkbcomp) {
        const char *xkbdir = getenv("BNL_XWAYLAND_XKBDIR");
        arguments[index++] = "-nolock";
        if (xkbdir && xkbdir[0]) {
            arguments[index++] = "-xkbdir";
            arguments[index++] = (char *) xkbdir;
        }
    }
    arguments[index] = NULL;

    execv(loader, arguments);
    return 127;
}
