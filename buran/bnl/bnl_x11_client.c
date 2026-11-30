/*
 * Minimal X11 client for the native Gamescope session.
 *
 * Gamescope's steamcompmgr already opens the display, but nothing yet proves a
 * separate client can. This connects to the abstract X11 socket with a bounded
 * non-blocking connect, sends the connection setup and reports the server's
 * reply and how long the connection took to be accepted.
 *
 * Static bionic: it runs next to a glibc LD_PRELOAD environment, where a
 * dynamically linked bionic program would abort.
 */
#include <errno.h>
#include <fcntl.h>
#include <poll.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/socket.h>
#include <sys/time.h>
#include <sys/un.h>
#include <time.h>
#include <unistd.h>

static long milliseconds(void)
{
    struct timespec now;
    clock_gettime(CLOCK_MONOTONIC, &now);
    return now.tv_sec * 1000L + now.tv_nsec / 1000000L;
}

static int try_connect_path(const char *path, int *error_out)
{
    int fd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (fd < 0) {
        *error_out = errno;
        return -1;
    }
    struct sockaddr_un address;
    memset(&address, 0, sizeof(address));
    address.sun_family = AF_UNIX;
    snprintf(address.sun_path, sizeof(address.sun_path), "%s", path);
    socklen_t length = (socklen_t) (sizeof(address.sun_family) + strlen(address.sun_path) + 1);
    int flags = fcntl(fd, F_GETFL, 0);
    fcntl(fd, F_SETFL, flags | O_NONBLOCK);
    int result = connect(fd, (struct sockaddr *) &address, length);
    if (result != 0 && errno == EINPROGRESS) {
        struct pollfd wait_for = { .fd = fd, .events = POLLOUT };
        if (poll(&wait_for, 1, 200) > 0) {
            int pending = 0;
            socklen_t pending_length = sizeof(pending);
            if (getsockopt(fd, SOL_SOCKET, SO_ERROR, &pending, &pending_length) == 0)
                errno = pending;
        }
        result = errno == 0 ? 0 : -1;
    }
    if (result != 0) {
        *error_out = errno;
        close(fd);
        return -1;
    }
    fcntl(fd, F_SETFL, flags);
    return fd;
}

static int try_connect(unsigned display, int *error_out)
{
    int fd = socket(AF_UNIX, SOCK_STREAM, 0);
    if (fd < 0) {
        *error_out = errno;
        return -1;
    }

    struct sockaddr_un address;
    memset(&address, 0, sizeof(address));
    address.sun_family = AF_UNIX;
    char name[96];
    snprintf(name, sizeof(name), "/tmp/.X11-unix/X%u", display);
    /* Abstract namespace: the first byte is NUL, the name follows it. */
    memcpy(address.sun_path + 1, name, strlen(name));
    socklen_t length = (socklen_t) (sizeof(address.sun_family) + 1 + strlen(name));

    int flags = fcntl(fd, F_GETFL, 0);
    fcntl(fd, F_SETFL, flags | O_NONBLOCK);
    int result = connect(fd, (struct sockaddr *) &address, length);
    if (result != 0 && errno == EINPROGRESS) {
        struct pollfd wait_for = { .fd = fd, .events = POLLOUT };
        if (poll(&wait_for, 1, 200) > 0) {
            int pending = 0;
            socklen_t pending_length = sizeof(pending);
            if (getsockopt(fd, SOL_SOCKET, SO_ERROR, &pending, &pending_length) == 0)
                errno = pending;
        }
        result = errno == 0 ? 0 : -1;
    }
    if (result != 0) {
        *error_out = errno;
        close(fd);
        return -1;
    }
    fcntl(fd, F_SETFL, flags);
    return fd;
}

int main(int argc, char **argv)
{
    unsigned display = argc > 1 ? (unsigned) strtoul(argv[1], NULL, 10) : 0;
    const char *file_path = argc > 2 && argv[2][0] ? argv[2] : 0;
    long budget = argc > 3 ? strtol(argv[3], NULL, 10) : 15000;
    long started = milliseconds();

    int fd = -1;
    int last_error = 0;
    while (milliseconds() - started < budget) {
        fd = file_path ? try_connect_path(file_path, &last_error)
                       : try_connect(display, &last_error);
        if (fd >= 0)
            break;
        usleep(100 * 1000);
    }
    if (fd < 0) {
        printf("client connect failed after %ld ms: %d\n", milliseconds() - started, last_error);
        return 1;
    }
    long connected = milliseconds() - started;
    printf("client connected after %ld ms\n", connected);

    /* X11 setup: little endian, protocol 11.0, no authorization. */
    unsigned char request[12];
    memset(request, 0, sizeof(request));
    request[0] = 'l';
    request[2] = 11;
    if (write(fd, request, sizeof(request)) != (ssize_t) sizeof(request)) {
        printf("client write failed: %d\n", errno);
        close(fd);
        return 1;
    }

    struct timeval read_timeout = { .tv_sec = 5, .tv_usec = 0 };
    setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &read_timeout, sizeof(read_timeout));
    unsigned char reply[8];
    ssize_t got = read(fd, reply, sizeof(reply));
    if (got < 8 || reply[0] != 1) {
        printf("client setup failed: bytes=%ld status=%d errno=%d\n", (long) got,
            got > 0 ? reply[0] : -1, errno);
        close(fd);
        return 1;
    }
    if (reply[0] == 0) {
        unsigned reason_length = reply[1];
        char reason[256];
        ssize_t reason_bytes = reason_length ? read(fd, reason, sizeof(reason)) : 0;
        if (reason_bytes > 0) {
            reason[reason_bytes < (ssize_t) sizeof(reason) ? reason_bytes : (ssize_t) sizeof(reason) - 1] = 0;
            printf("client setup refused: %s\n", reason);
        } else {
            printf("client setup refused (no reason)\n");
        }
        close(fd);
        return 1;
    }
    unsigned additional = (unsigned) reply[6] | ((unsigned) reply[7] << 8);
    unsigned char *body = malloc(additional * 4u + 1u);
    long body_bytes = 0;
    if (body) {
        body_bytes = read(fd, body, additional * 4u);
        free(body);
    }
    printf("client setup ok: additional_bytes=%ld read=%ld\n", (long) additional * 4,
        body_bytes);
    close(fd);
    return 0;
}
