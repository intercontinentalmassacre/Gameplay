# Gamescope for BNL

Gradle packages the checked-in ARM64 executable from `buran/prebuilt/gamescope-bnl`,
including when an older local runtime cache contains its own Gamescope build.

## Rebuild the packaged executable

Use Gamescope commit `8f212644c46460549035971ab914421180f61a7c` (3.16.29).
Populate its dependencies at the revisions listed in
[SOURCE.txt](../../prebuilt/gamescope-bnl/assets/gamescope-bnl/notices/SOURCE.txt).
The packaged build used Debian sid ARM64 with GCC 16.2.0-5, glibc 2.43-8,
Meson 1.12.1-2, Ninja 1.13.2-1+b1, and glslang-tools 16.6.0-1.
Place GLM and stb in `subprojects/glm` and `subprojects/stb` using the Meson
package overlays. Apply [gamescope-bnl.patch](gamescope-bnl.patch) from the root
of the Gamescope tree:

```sh
patch -p1 < /path/to/Gameplay/buran/bnl/gamescope-debug/gamescope-bnl.patch
meson setup build --buildtype=debugoptimized -Dwerror=false \
    -Denable_openvr_support=false -Denable_tests=false \
    -Denable_gamescope_wsi_layer=false
ninja -C build -j4
llvm-strip --strip-debug -o libgamescope-bnl.so build/src/gamescope
```

Copy the result to `buran/prebuilt/gamescope-bnl/jniLibs/arm64-v8a`.
The applied patch retains the Xwayland fixes and uploads each CPU-backed
buffer commit afresh, while keeping DMA-BUF textures cached.

## Instrumented build notes

The packaged Gamescope ships without wlroots debug logging, which made the X11
hand-off impossible to trace from outside. This directory keeps the recipe that
produces a logging build, so the remaining work on the native graphics path does
not have to rediscover it.

## What it produces

`gamescope` 3.16.29 built from source with three extra `fprintf` traces:

- `wlroots/xwayland/server.c`: `BNL-WLR: exec_xwayland`, `BNL-WLR: socket_connected`
- `gamescope/src/wlserver.cpp`: `BNL-GS: ready callback` around `XOpenDisplay`

`patch-sources.py` applies the anchored diagnostics and CPU buffer changes to an
existing instrumentation checkout.

## Build environment

Cross-compiling against the packaged runtime rootfs is not possible (no headers
for Wayland, xkbcommon, pixman and friends), so the build uses a Debian `sid`
aarch64 rootfs and compiles inside it under `qemu-user`:

```sh
sudo apt-get install -y qemu-user debootstrap meson ninja-build pkg-config
sudo debootstrap --arch=arm64 --foreign sid /opt/arm64s http://deb.debian.org/debian
sudo chroot /opt/arm64s /debootstrap/debootstrap --second-stage
```

Dependencies inside the rootfs (sid):

```sh
apt-get install -y build-essential meson ninja-build pkg-config git ca-certificates \
    glslang-tools libwayland-dev wayland-protocols libxkbcommon-dev libdrm-dev \
    libdisplay-info-dev libliftoff-dev libpixman-1-dev libgbm-dev libegl-dev \
    libgl-dev libvulkan-dev libepoxy-dev libglm-dev libstb-dev libpipewire-0.3-dev \
    libdecor-0-dev libinput-dev libseat-dev libei-dev libx11-dev libx11-xcb-dev \
    libxcb1-dev libxcb-composite0-dev libxcb-damage0-dev libxcb-res0-dev \
    libxcb-randr0-dev libxcb-shm0-dev libxcb-xfixes0-dev libxcb-sync-dev \
    libxcb-util-dev libxcb-ewmh-dev libxcb-icccm4-dev libxcb-render-util0-dev \
    libxext-dev libxrender-dev libxres-dev libxcvt-dev libxmu-dev libxtst-dev \
    libxfixes-dev libxi-dev libxdamage-dev libxcomposite-dev libxrandr-dev \
    libxcursor-dev libxkbfile-dev libcap-dev libsdl2-dev libavif-dev \
    libluajit-5.1-dev libudev-dev hwdata libwayland-bin xwayland liblcms2-dev
```

Sources: the Gamescope 3.16.29 tarball plus submodules that GitHub archives omit:

- `subprojects/wlroots` at `d783533489e1f75d6886c2ab5c5960090ef268f8`
  (wlroots 0.20.2; needs Wayland >= 1.24, hence sid rather than bookworm/trixie)
- `subprojects/vkroots` from `Joshua-Ashton/vkroots`
- `subprojects/libliftoff` at `v0.5.0` (gamescope pins `< 0.6.0`)
- `src/reshade` at `696b14cd6006ae9ca174e6164450619ace043283` (the tag's gitlink)
- `thirdparty/SPIRV-Headers` from `KhronosGroup/SPIRV-Headers`

Configuration:

```sh
meson setup build --buildtype=debugoptimized -Dwerror=false \
    -Denable_openvr_support=false -Denable_tests=false \
    -Denable_gamescope_wsi_layer=false
# src/reshade_effect_manager.cpp needs #include <climits> with GCC 15
ninja -C build -j4
```

The resulting binary runs on the device against the packaged runtime rootfs when
started through the BNL loader. `BnlGamescopeSessionAndroidTest` picks it up when
`jniLibs/arm64-v8a/libgamescope-bnl.so` is present.

## What the logs showed

```
BNL-WLR: exec_xwayland display=:0
xwayland glamor: failed to setup GBM backend, falling back to sw accel
Xwayland startup failed, not setting up xwm
```

With the logging build the failing branch is `wlroots`' `xserver_handle_ready`:
the displayfd pipe reports `HANGUP` without a readable line, so Xwayland exits
before writing the display number. The next probe is to log the child's exit
status and the `-listenfd` descriptor kinds from the launcher, then extend the
same patch to `server_start` and the displayfd read.

## Findings from the running debug build

`BnlGamescopeSessionAndroidTest` picks up `libgamescope-bnl.so` and the launcher
records each child's exit status in `xwayland-exit.log`:

- wlroots' `-terminate` argument made Xwayland exit cleanly right after it wrote the
  display number, so wlroots restarted it in a loop (144 ready callbacks in one run).
  The launcher now drops `-terminate`; the loop disappears and Xwayland starts once.
- With `steamcompmgr` patched to wait for the display instead of `exit(1)`, and the
  ready callback opening the display from a worker thread, `XOpenDisplay` still returns
  null immediately: nothing is listening on the X11 sockets yet.
- The next probe is inside `exec_xwayland`: log the argv, `fcntl(F_GETFD)` and
  `getsockopt(SO_ACCEPTCONN)` for both `-listenfd` descriptors, and log what arrives on
  the displayfd pipe. That separates "descriptors are not listening" from "Xwayland
  never calls accept".

## Latest probe results

- `BNL-WLR: listenfd 33/34 accept=1/1 flags=0/0`: both descriptors are real
  listening sockets at exec time.
- `BNL-WLR: displayfd mask=1 n=2`: Xwayland writes its display number, so wlroots'
  readiness path completes and Gamescope's callback runs.
- Right after that Xwayland dies with **SIGABRT** (the launcher records
  `exit status=-1 signal=6`); its stderr holds only keymap warnings and the glamor
  software fallback. The launcher now redirects that stderr to
  `xwayland-stderr.log` for every traced run.

So the hand-off itself is correct: the remaining fault is an abort inside the
packaged Xwayland after readiness. The next probe needs a backtrace: either enable
`debuggerd` tombstone collection for the app process, or reproduce the abort by
starting the same Xwayland standalone through the supervisor with a client
connection.

## Root cause chain (device, instrumented build)

```
BNLLAUNCHER WAYLAND_SOCKET=35 -> socket:[...]        (launcher still has it)
BNLTRACE <xwayland pid> wayland-socket -1            (Xwayland does not)
BNLERR could not connect to wayland server
BNLERR (EE) Fatal server error: Couldn't add screen
BNLEXIT exit status=-1 signal=6                      (AbortServer->OsAbort under -core)
```

Xwayland fails to reach Gamescope over Wayland, so screen creation fails, and because
wlroots passes `-core` the fatal-error path aborts instead of exiting. The socket exists
in the launcher, so the descriptor is fine; the `WAYLAND_SOCKET` variable is lost between
the launcher and the Xwayland process. Next probe: compare `environ` at launcher exec and
inside Xwayland's constructor (or pass the variable explicitly through the loader call) to
find who drops it.

## Wayland peer workaround

Pointing Xwayland at DroidDeck (`BNL_XWAYLAND_WAYLAND=wayland-0`, which also drops
`WAYLAND_SOCKET`) removes every fatal path: no `could not connect to wayland server`, no
`Couldn't add screen`, no keymap failures and no SIGABRT. Gamescope still waits for the
display, so Xwayland is healthy but not answering `XOpenDisplay` yet; the next probe is
the X11 client against this configuration, then the accept path inside Xwayland.

## Blocking-waitpid experiment

Replacing wlroots'' blocking `waitpid(server->pid, NULL, 0)` with `WNOHANG` in
`xserver_handle_ready` changes nothing: Gamescope still waits for the display and the
deferred `XOpenDisplay` never returns, so the compositor loop is not the blocker there.
Xwayland stays alive and healthy in this configuration (no fatal errors, no signalled
exit), which narrows the remaining fault to its X11 accept path under Gamescope.

## Working native session (no PRoot)

Two fixes turned the instrumented build into a working session:

- Xwayland started with access control enabled and rejected every client
  (`Authorization required, but no authorization protocol specified`), so the
  launcher now passes `-ac` next to `-nolock`.
- Gamescope spawns `gamescopereaper` by name; the packaged helper is a glibc
  binary that Android cannot exec directly. The debug build honours
  `BNL_NO_REAPER=1` (patch in `Utils/Process.cpp`) and spawns its child directly.

With those, `BnlGamescopeSessionAndroidTest` passes with the supervisor running
Xwayland against DroidDeck: `steamcompmgr got display`, no refusals, and the X11
probe reports `client setup ok`. The deferred display connection needed a retry
loop because Xwayland answers only after it finishes its software glamor setup.
