/*
 * BNL stage-1 probe. The same source is built for Bionic and glibc so the
 * environment, not the test logic, is what the diagnostic distinguishes.
 */
#define _GNU_SOURCE
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <pthread.h>
#include <signal.h>
#include <stdarg.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/prctl.h>
#include <sys/socket.h>
#include <sys/stat.h>
#include <sys/types.h>
#include <sys/utsname.h>
#include <sys/wait.h>
#include <time.h>
#include <unistd.h>

#ifndef PATH_MAX
#define PATH_MAX 4096
#endif

#define BNL_EXPECTED_DSO_VALUE 4242
#define BNL_EXPECTED_THREAD_VALUE 0x5a5a5a5a
#define BNL_DETAIL_MAX 512

static int control_fd = -1;
static pid_t child_pid = -1;
static uint64_t started_ms;
static char token[128];
static char marker[128];
static char native_dir[PATH_MAX];
static char dso_path[PATH_MAX];
static char child_path[PATH_MAX];
static char resource_path[PATH_MAX];
static char session_dir[PATH_MAX];

static const char *libc_name(void) {
#if defined(__BIONIC__)
    return "bionic";
#elif defined(__GLIBC__)
    return "glibc";
#else
    return "unknown";
#endif
}

static uint64_t monotonic_ms(void) {
    struct timespec now;
    if (clock_gettime(CLOCK_MONOTONIC, &now) != 0) return 0;
    return (uint64_t)now.tv_sec * 1000u + (uint64_t)now.tv_nsec / 1000000u;
}

static int write_all(int fd, const char *data, size_t length) {
    while (length > 0) {
        ssize_t written = write(fd, data, length);
        if (written < 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        data += (size_t)written;
        length -= (size_t)written;
    }
    return 0;
}

static void sanitize(char *text) {
    for (; *text != '\0'; text++) {
        if (*text == '\t' || *text == '\n' || *text == '\r') *text = ' ';
    }
}

static void send_stage(const char *name, const char *status, int error_number,
                       const char *format, ...) {
    char detail[BNL_DETAIL_MAX + 1];
    detail[0] = '\0';
    if (format != NULL) {
        va_list arguments;
        va_start(arguments, format);
        vsnprintf(detail, sizeof(detail), format, arguments);
        va_end(arguments);
        sanitize(detail);
    }

    char error_text[24];
    if (error_number < 0) snprintf(error_text, sizeof(error_text), "-");
    else snprintf(error_text, sizeof(error_text), "%d", error_number);

    char line[BNL_DETAIL_MAX + 160];
    int length = snprintf(line, sizeof(line), "%s\t%s\t%llu\t%s\t%s\n", name, status,
                          (unsigned long long)(monotonic_ms() - started_ms), error_text, detail);
    if (length < 0 || (size_t)length >= sizeof(line) ||
        write_all(control_fd, line, (size_t)length) != 0) {
        /* A dead manager is a stop condition, not an invitation to keep running. */
        if (child_pid > 0) {
            kill(child_pid, SIGKILL);
            waitpid(child_pid, NULL, 0);
        }
        _exit(2);
    }
}

static void stage_ok(const char *name, const char *format, ...) {
    char detail[BNL_DETAIL_MAX + 1];
    detail[0] = '\0';
    if (format != NULL) {
        va_list arguments;
        va_start(arguments, format);
        vsnprintf(detail, sizeof(detail), format, arguments);
        va_end(arguments);
    }
    send_stage(name, "ok", -1, "%s", detail);
}

static void stage_fail(const char *name, int error_number, const char *format, ...) {
    char detail[BNL_DETAIL_MAX + 1];
    detail[0] = '\0';
    if (format != NULL) {
        va_list arguments;
        va_start(arguments, format);
        vsnprintf(detail, sizeof(detail), format, arguments);
        va_end(arguments);
    }
    send_stage(name, "fail", error_number, "%s", detail);
    if (child_pid > 0) {
        kill(child_pid, SIGKILL);
        waitpid(child_pid, NULL, 0);
    }
    _exit(1);
}

static const char *required_env(const char *name) {
    const char *value = getenv(name);
    if (value == NULL || value[0] == '\0') {
        stage_fail("start", EINVAL, "missing environment %s", name);
    }
    return value;
}

static void copy_env_path(char *destination, size_t capacity, const char *name) {
    const char *value = required_env(name);
    if (strlen(value) >= capacity) stage_fail("start", ENAMETOOLONG, "%s is too long", name);
    snprintf(destination, capacity, "%s", value);
}

static int tracer_pid(void) {
    FILE *status = fopen("/proc/self/status", "re");
    if (status == NULL) return -1;
    char line[256];
    int result = -1;
    while (fgets(line, sizeof(line), status) != NULL) {
        if (strncmp(line, "TracerPid:", 10) == 0) {
            result = atoi(line + 10);
            break;
        }
    }
    fclose(status);
    return result;
}

static void read_resource(void) {
    int fd = open(resource_path, O_RDONLY | O_CLOEXEC | O_NOFOLLOW);
    if (fd < 0) stage_fail("resource", errno, "open %s", resource_path);
    char data[512];
    size_t used = 0;
    while (used < sizeof(data) - 1) {
        ssize_t count = read(fd, data + used, sizeof(data) - 1 - used);
        if (count < 0) {
            if (errno == EINTR) continue;
            int error_number = errno;
            close(fd);
            stage_fail("resource", error_number, "read %s", resource_path);
        }
        if (count == 0) break;
        used += (size_t)count;
    }
    close(fd);
    data[used] = '\0';

    char expected[256];
    int length = snprintf(expected, sizeof(expected), "BNL_RESOURCE=%s\n", token);
    if (length < 0 || (size_t)length >= sizeof(expected)) stage_fail("resource", EOVERFLOW, "token too long");
    if (used != (size_t)length || memcmp(data, expected, (size_t)length) != 0) {
        stage_fail("resource", EINVAL, "resource content mismatch (%zu bytes)", used);
    }
    stage_ok("resource", "bytes=%zu", used);
}

static void load_dso(void) {
    dlerror();
    void *handle = dlopen(dso_path, RTLD_NOW | RTLD_LOCAL);
    if (handle == NULL) {
        const char *reason = dlerror();
        stage_fail("dlopen", ENOENT, "%s", reason == NULL ? "dlopen failed" : reason);
    }
    dlerror();
    void *symbol = dlsym(handle, "bnl_probe_value");
    const char *reason = dlerror();
    if (reason != NULL || symbol == NULL) {
        dlclose(handle);
        stage_fail("dlopen", ENOENT, "bnl_probe_value missing");
    }
    int (*value)(void);
    memcpy(&value, &symbol, sizeof(value));
    int actual = value();
    dlclose(handle);
    if (actual != BNL_EXPECTED_DSO_VALUE) {
        stage_fail("dlopen", EINVAL, "bnl_probe_value=%d", actual);
    }
    stage_ok("dlopen", "lib=%s value=%d", dso_path, actual);
}

static pthread_mutex_t thread_mutex = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t thread_condition = PTHREAD_COND_INITIALIZER;
static int thread_ready;
static long thread_value;

static void *thread_main(void *argument) {
    (void)argument;
    if (pthread_mutex_lock(&thread_mutex) != 0) return NULL;
    thread_value = BNL_EXPECTED_THREAD_VALUE;
    thread_ready = 1;
    pthread_cond_signal(&thread_condition);
    pthread_mutex_unlock(&thread_mutex);
    return NULL;
}

static void run_thread(void) {
    if (pthread_mutex_lock(&thread_mutex) != 0) stage_fail("thread", errno, "lock failed");
    thread_ready = 0;
    thread_value = 0;
    pthread_t thread;
    int error_number = pthread_create(&thread, NULL, thread_main, NULL);
    if (error_number != 0) {
        pthread_mutex_unlock(&thread_mutex);
        stage_fail("thread", error_number, "pthread_create failed");
    }

    struct timespec deadline;
    clock_gettime(CLOCK_REALTIME, &deadline);
    deadline.tv_sec += 5;
    int wait_result = 0;
    while (!thread_ready && wait_result == 0) {
        wait_result = pthread_cond_timedwait(&thread_condition, &thread_mutex, &deadline);
    }
    long observed = thread_value;
    pthread_mutex_unlock(&thread_mutex);
    pthread_join(thread, NULL);
    if (wait_result != 0 || observed != BNL_EXPECTED_THREAD_VALUE) {
        stage_fail("thread", wait_result == ETIMEDOUT ? ETIMEDOUT : EINVAL,
                   "thread result=0x%lx", observed);
    }
    stage_ok("thread", "value=0x%lx", observed);
}

static int read_line(int fd, char *buffer, size_t capacity, int timeout_ms) {
    size_t used = 0;
    while (used + 1 < capacity) {
        struct pollfd descriptor = { .fd = fd, .events = POLLIN };
        int ready = poll(&descriptor, 1, timeout_ms);
        if (ready < 0 && errno == EINTR) continue;
        if (ready <= 0) return -1;
        ssize_t count = read(fd, buffer + used, capacity - 1 - used);
        if (count < 0) {
            if (errno == EINTR) continue;
            return -1;
        }
        if (count == 0) return -1;
        for (ssize_t index = 0; index < count; index++) {
            if (buffer[used + (size_t)index] == '\n') {
                buffer[used + (size_t)index + 1] = '\0';
                return (int)(used + (size_t)index + 1);
            }
        }
        used += (size_t)count;
    }
    return -1;
}

static void run_child(const char *expected_exit) {
    int sockets[2];
    if (socketpair(AF_UNIX, SOCK_STREAM, 0, sockets) != 0) {
        stage_fail("spawn", errno, "socketpair failed");
    }
    int errors[2];
    if (pipe2(errors, O_CLOEXEC) != 0) {
        int error_number = errno;
        close(sockets[0]);
        close(sockets[1]);
        stage_fail("spawn", error_number, "pipe2 failed");
    }

    pid_t pid = fork();
    if (pid < 0) {
        int error_number = errno;
        close(sockets[0]);
        close(sockets[1]);
        close(errors[0]);
        close(errors[1]);
        stage_fail("spawn", error_number, "fork failed");
    }
    if (pid == 0) {
        close(sockets[0]);
        close(errors[0]);
        /* The probe's child must not outlive a crashed manager or probe. */
        prctl(PR_SET_PDEATHSIG, SIGKILL);
        if (getppid() == 1) _exit(126);

        char descriptor[24];
        snprintf(descriptor, sizeof(descriptor), "%d", sockets[1]);
        setenv("BNL_CHILD_FD", descriptor, 1);
        setenv("BNL_CHILD_TOKEN", token, 1);
        setenv("BNL_CHILD_MARKER", marker, 1);
        setenv("BNL_CHILD_CWD", session_dir, 1);
        setenv("BNL_NATIVE_DIR", native_dir, 1);

        char *arguments[] = {
            child_path, "--token", token, "--marker", marker, "--expect-exit", (char *)expected_exit, NULL,
        };
        if (chdir(session_dir) != 0) {
            int error_number = errno;
            ssize_t ignored = write(errors[1], &error_number, sizeof(error_number));
            (void)ignored;
            _exit(127);
        }
        execve(child_path, arguments, environ);
        int error_number = errno;
        ssize_t ignored = write(errors[1], &error_number, sizeof(error_number));
        (void)ignored;
        _exit(127);
    }

    close(sockets[1]);
    close(errors[1]);
    int exec_error = 0;
    ssize_t error_bytes = read(errors[0], &exec_error, sizeof(exec_error));
    close(errors[0]);
    if (error_bytes == (ssize_t)sizeof(exec_error)) {
        close(sockets[0]);
        waitpid(pid, NULL, 0);
        stage_fail("spawn", exec_error, "execve %s", child_path);
    }
    child_pid = pid;
    stage_ok("spawn", "pid=%d cwd=%s argv=6", pid, session_dir);

    char ping[256];
    int ping_length = snprintf(ping, sizeof(ping), "PING %s\n", token);
    if (ping_length < 0 || write_all(sockets[0], ping, (size_t)ping_length) != 0) {
        int error_number = errno;
        close(sockets[0]);
        stage_fail("ipc", error_number, "write ping failed");
    }

    char response[512];
    if (read_line(sockets[0], response, sizeof(response), 5000) < 0) {
        close(sockets[0]);
        stage_fail("ipc", ETIMEDOUT, "no child response");
    }
    close(sockets[0]);

    char expected[512];
    int expected_length = snprintf(expected, sizeof(expected), "PONG %s %d %s\n", token, pid, marker);
    if (expected_length < 0 || strcmp(response, expected) != 0) {
        stage_fail("ipc", EINVAL, "unexpected child response");
    }
    stage_ok("ipc", "socketpair=bidirectional");

    int status = 0;
    if (waitpid(pid, &status, 0) < 0) {
        int error_number = errno;
        child_pid = -1;
        stage_fail("child_result", error_number, "waitpid failed");
    }
    child_pid = -1;
    int code = WIFEXITED(status) ? WEXITSTATUS(status) : -1;
    int signal_number = WIFSIGNALED(status) ? WTERMSIG(status) : 0;
    if (!WIFEXITED(status) || code != atoi(expected_exit) || signal_number != 0) {
        stage_fail("child_result", 0, "code=%d signal=%d expected=%s", code, signal_number, expected_exit);
    }
    stage_ok("child_result", "code=%d signal=0", code);
}

static void test_hooks(void) {
    const char *hold = getenv("BNL_TEST_HOLD_MS");
    if (hold != NULL) {
        long milliseconds = strtol(hold, NULL, 10);
        if (milliseconds > 0) usleep((useconds_t)milliseconds * 1000u);
    }
    const char *flood = getenv("BNL_TEST_FLOOD");
    if (flood != NULL) {
        long bytes = strtol(flood, NULL, 10);
        if (bytes > 0) {
            char block[4096];
            memset(block, 'x', sizeof(block));
            long remaining = bytes;
            while (remaining > 0) {
                size_t chunk = remaining > (long)sizeof(block) ? sizeof(block) : (size_t)remaining;
                if (write_all(STDOUT_FILENO, block, chunk) != 0) break;
                if (write_all(STDERR_FILENO, block, chunk) != 0) break;
                remaining -= (long)chunk;
            }
        }
    }
}

int main(int argc, char **argv) {
    (void)argc;
    (void)argv;
    started_ms = monotonic_ms();
    signal(SIGPIPE, SIG_IGN);

    const char *fd_text = required_env("BNL_CONTROL_FD");
    control_fd = atoi(fd_text);
    if (control_fd < 0) stage_fail("start", EINVAL, "invalid control fd");
    int flags = fcntl(control_fd, F_GETFD);
    if (flags >= 0) (void)fcntl(control_fd, F_SETFD, flags | FD_CLOEXEC);

    snprintf(token, sizeof(token), "%s", required_env("BNL_CHILD_TOKEN"));
    snprintf(marker, sizeof(marker), "%s", required_env("BNL_CHILD_MARKER"));
    copy_env_path(native_dir, sizeof(native_dir), "BNL_NATIVE_DIR");
    copy_env_path(dso_path, sizeof(dso_path), "BNL_DSO_PATH");
    copy_env_path(child_path, sizeof(child_path), "BNL_CHILD_PATH");
    const char *child_override = getenv("BNL_TEST_CHILD_OVERRIDE");
    if (child_override != NULL) {
        snprintf(child_path, sizeof(child_path), "%s", child_override);
    }
    copy_env_path(resource_path, sizeof(resource_path), "BNL_RESOURCE_PATH");
    copy_env_path(session_dir, sizeof(session_dir), "BNL_SESSION_DIR");
    const char *expected_exit = required_env("BNL_EXPECT_CHILD_EXIT");

    char cwd[PATH_MAX];
    if (getcwd(cwd, sizeof(cwd)) == NULL) snprintf(cwd, sizeof(cwd), "?");
    struct utsname system;
    const char *machine = "?";
    if (uname(&system) == 0) machine = system.machine;
    stage_ok("start", "libc=%s pid=%d cwd=%s", libc_name(), getpid(), cwd);
    stage_ok("identity", "uid=%u gid=%u ppid=%d page=%ld machine=%s tracer=%d",
             (unsigned)getuid(), (unsigned)getgid(), getppid(), sysconf(_SC_PAGESIZE), machine,
             tracer_pid());

    stage_ok("ready", "libc=%s pid=%d", libc_name(), getpid());
    test_hooks();

    load_dso();
    run_thread();
    read_resource();
    run_child(expected_exit);
    stage_ok("exit", "all stages complete");
    _exit(0);
}
