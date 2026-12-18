#!/usr/bin/env python3
"""Patch the native wlroots and Gamescope build used by BNL."""
import pathlib
import sys

home = pathlib.Path.home()
server = home / "gs-build/wlroots/xwayland/server.c"
wlserver = home / "gs-build/gamescope/src/wlserver.cpp"
steamcompmgr = home / "gs-build/gamescope/src/steamcompmgr.cpp"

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

patch(
    steamcompmgr,
    """	if ( gamescope::OwningRc<CVulkanTexture> pTexture = s_BufferMemos.LookupVulkanTexture( buf ) )
	{
		// Going from OwningRc -> Rc now.
		commit->vulkanTex = pTexture;
		return commit;
	}

	struct wlr_dmabuf_attributes dmabuf = {0};
	gamescope::OwningRc<gamescope::IBackendFb> pBackendFb;
	if ( wlr_buffer_get_dmabuf( buf, &dmabuf ) )
	{
		pBackendFb = GetBackend()->ImportDmabufToBackend( &dmabuf );
	}""",
    """	struct wlr_dmabuf_attributes dmabuf = {0};
	const bool isDmabuf = wlr_buffer_get_dmabuf( buf, &dmabuf );
	gamescope::OwningRc<gamescope::IBackendFb> pBackendFb;
	// BNL: Reused CPU buffers need a fresh upload on every commit.
	if ( isDmabuf )
	{
		if ( gamescope::OwningRc<CVulkanTexture> pTexture = s_BufferMemos.LookupVulkanTexture( buf ) )
		{
			commit->vulkanTex = pTexture;
			return commit;
		}
		pBackendFb = GetBackend()->ImportDmabufToBackend( &dmabuf );
	}""",
    "BNL: Reused CPU buffers need a fresh upload",
)

patch(
    steamcompmgr,
    "	s_BufferMemos.MemoizeBuffer( buf, std::move( pOwnedTexture ) );",
    "	if ( isDmabuf )\n		s_BufferMemos.MemoizeBuffer( buf, std::move( pOwnedTexture ) );",
    "if ( isDmabuf )\n		s_BufferMemos.MemoizeBuffer",
)

print("done")
