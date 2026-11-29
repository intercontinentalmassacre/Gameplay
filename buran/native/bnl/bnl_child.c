/* BNL stage-1 child. It is exec'd by the glibc/Bionic probe, never by Kotlin. */
#define _GNU_SOURCE
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <signal.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#ifndef PATH_MAX
#define PATH_MAX 4096
#endif

static int fail(const char *message) {
    fprintf(stderr, "bnl-child: %s\n", message);
    return 41;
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

int main(int argc, char **argv) {
    const char *token = NULL;
    const char *marker = NULL;
    int expected_exit = -1;
    for (int index = 1; index + 1 < argc; index += 2) {
        if (strcmp(argv[index], "--token") == 0) token = argv[index + 1];
        else if (strcmp(argv[index], "--marker") == 0) marker = argv[index + 1];
        else if (strcmp(argv[index], "--expect-exit") == 0) expected_exit = atoi(argv[index + 1]);
    }
    if (token == NULL || marker == NULL || expected_exit < 0 || expected_exit > 125) {
        return fail("invalid arguments");
    }

    const char *fd_text = getenv("BNL_CHILD_FD");
    const char *environment_token = getenv("BNL_CHILD_TOKEN");
    const char *environment_marker = getenv("BNL_CHILD_MARKER");
    const char *expected_cwd = getenv("BNL_CHILD_CWD");
    if (fd_text == NULL || environment_token == NULL || environment_marker == NULL ||
        expected_cwd == NULL) {
        return fail("missing environment");
    }
    if (strcmp(token, environment_token) != 0 || strcmp(marker, environment_marker) != 0) {
        return fail("environment/token mismatch");
    }

    char cwd[PATH_MAX];
    if (getcwd(cwd, sizeof(cwd)) == NULL) return fail("getcwd failed");
    struct stat actual_directory;
    struct stat expected_directory;
    if (stat(".", &actual_directory) != 0 || stat(expected_cwd, &expected_directory) != 0 ||
        actual_directory.st_dev != expected_directory.st_dev ||
        actual_directory.st_ino != expected_directory.st_ino) {
        return fail("working directory mismatch");
    }

    int fd = atoi(fd_text);
    if (fd < 0) return fail("invalid socket");

    const char *ready_file = getenv("BNL_TEST_CHILD_READY_FILE");
    if (ready_file != NULL) {
        int marker_fd = open(ready_file, O_CREAT | O_WRONLY | O_TRUNC | O_CLOEXEC, 0600);
        if (marker_fd >= 0) close(marker_fd);
    }
    const char *hold_text = getenv("BNL_TEST_CHILD_HOLD_MS");
    if (hold_text != NULL) {
        long milliseconds = strtol(hold_text, NULL, 10);
        if (milliseconds > 0) usleep((useconds_t)milliseconds * 1000u);
    }

    char request[512];
    if (read_line(fd, request, sizeof(request), 5000) < 0) return fail("no ping");
    char expected[512];
    if (snprintf(expected, sizeof(expected), "PING %s\n", token) < 0) return fail("format failed");
    if (strcmp(request, expected) != 0) return fail("ping mismatch");

    char response[512];
    int length = snprintf(response, sizeof(response), "PONG %s %d %s\n", token, getpid(), marker);
    if (length < 0 || write_all(fd, response, (size_t)length) != 0) return fail("pong failed");

    if (getenv("BNL_TEST_CHILD_SIGNAL") != NULL) raise(SIGABRT);
    const char *test_exit = getenv("BNL_TEST_CHILD_EXIT");
    if (test_exit != NULL) return atoi(test_exit);
    return expected_exit;
}
