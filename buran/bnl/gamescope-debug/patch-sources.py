#!/usr/bin/env python3
"""Adds diagnostic logging to wlroots Xwayland startup and gamescope's callback."""
import pathlib
import sys

home = pathlib.Path.home()
server = home / "gs-build/wlroots/xwayland/server.c"
wlserver = home / "gs-build/gamescope/src/wlserver.cpp"

def patch(path: pathlib.Path, needle: str, insertion: str, label: str) -> None:
    text = path.read_text()
    if label in text:
        print(f"already patched: {label}")
        return
    if needle not in text:
        sys.exit(f"anchor missing in {path}: {needle!r}")
    path.write_text(text.replace(needle, insertion, 1))
    print(f"patched: {label}")

patch(
    server,
    "static int xwayland_socket_connected(int fd, uint32_t mask, void *data) {",
    'static int xwayland_socket_connected(int fd, uint32_t mask, void *data) {\n'
    '\tfprintf(stderr, "BNL-WLR: socket_connected fd=%d mask=%u\\n", fd, mask);',
    "BNL-WLR: socket_connected",
)

patch(
    server,
    "\twlr_log(WLR_INFO, \"Starting Xwayland on :%d\", server->display);",
    "\tfprintf(stderr, \"BNL-WLR: exec_xwayland display=:%d\\n\", server->display);\n"
    "\twlr_log(WLR_INFO, \"Starting Xwayland on :%d\", server->display);",
    "BNL-WLR: exec_xwayland",
)

patch(
    wlserver,
    "\tdpy = XOpenDisplay( get_nested_display_name() );",
    "\tfprintf(stderr, \"BNL-GS: ready callback, opening %s\\n\", get_nested_display_name());\n"
    "\tdpy = XOpenDisplay( get_nested_display_name() );\n"
    "\tfprintf(stderr, \"BNL-GS: XOpenDisplay -> %p\\n\", (void *)dpy);",
    "BNL-GS: ready callback",
)

print("done")
