# BNL stage 1 — native process probe

Status: `VERIFIED_ON_DEVICE` for the stage-1 scenario on AYN Thor (Android 13,
API 33, arm64-v8a, 4 KiB pages). This status does not include Gamescope,
Xwayland, 16 KiB devices, or the rest of the future BNL.

This directory contains the first Buran Native Loader experiment. It starts a
separate Linux ARM64 glibc process from the installed Gameplay APK without
PRoot, then proves the process can load a DSO, create a thread, spawn its own
child, exchange data with the supervisor, and exit cleanly. A Bionic control
probe runs through the same protocol so a BNL failure can be separated from an
Android launch failure.

The experiment is reachable only from **Settings → System → Debug → Buran
Native Loader → Run stage 1 probe**. Ordinary game launches do not use it.

## Audit snapshot

- Repository: `intercontinentalmassacre/Gameplay`
- Branch used for the verification: `bnl-stage1-verified` (BNL-only worktree).
- Base commit: `669e1a38c6adc72bd664fb4fcdf10edaafdf894f`
  (`Address Buran launch and native dependency review findings`)
- Target application context: modern ARM64 Gameplay (`app.gameplay.debug` in a
  debug build), `targetSdk 36`, `minSdk 29`.

### PRoot responsibility map

| PRoot function | Current consumer and code | Stage-1 replacement | Verification | Remaining blocker |
| --- | --- | --- | --- | --- |
| Virtual root and bind mounts | `app/src/main/java/com/winlator/xenvironment/components/GuestProgramLauncherComponent.java` builds `libproot.so --rootfs ... --bind ...`; `BoxRuntime.kt` and `GamescopeRuntime.kt` do the same for Buran modes | Explicit absolute paths for every BNL executable, DSO and resource. The glibc loader receives `--library-path <nativeLibraryDir>` | BNL report `launch.argv`, `launch.libraryPath`, stage `start` | Wine/Gamescope still require their imagefs/rootfs; BNL does not emulate a root |
| `/dev`, `/proc`, `/sys` | `GuestProgramLauncherComponent`, `BoxRuntime.kt`, `GamescopeRuntime.kt` bind them into the virtual root | Not provided. The probe does not need device nodes; it reads `/proc/self/status` and uses inherited file descriptors | BNL identity stage reports `tracer=0` | GPU, input and DRM components still need the existing mappings |
| `/tmp` and `/dev/shm` | Guest launchers bind host directories; `BoxRuntime.kt` binds a private `shm` for DXVK | The BNL session directory is the working directory and `TMPDIR`; the probe uses `socketpair`, not `/dev/shm` | Stages `resource`, `ipc` | Gamescope/Xwayland shared memory is outside this experiment |
| X11/Wayland sockets | `GamescopeRuntime.start` and `BionicProgramLauncherComponent.applyGamescopeEnv` | None. The probe is headless | n/a | Must be designed before moving Gamescope |
| GPU device/sysfs aliases | `GamescopeRuntime.kgslBinds` creates a private DRM/sysfs alias | None. The probe does not touch the GPU | n/a | KGSL/DRM aliases, Vulkan ICD discovery and loader paths are separate work |
| Child program execution | PRoot's loader intercepts `execve` in the virtual root | The glibc probe calls `fork` + `execve` itself. The child has a relative `PT_INTERP` (`ld-linux-aarch64.so.1`); the supervisor creates a per-session symlink to the packaged loader, so the child starts with the requested working directory | Host test `glibc_success_and_rerun`; device report stage `spawn` | Arbitrary third-party `exec` paths are not transparently supported |
| Process lifecycle, pause/resume | `BoxRuntime.setPaused` walks `TracerPid` and signals PRoot tracees; `GuestProgramLauncherComponent` kills by PID lists | BNL owns one process group rooted at the probe. `setpgid`, `PR_SET_PDEATHSIG`, a Unix control socket, and a session `flock` cover this limited graph. Pause/resume is intentionally not implemented | Host tests `timeout_kills_the_session`, `manager_death_stops_the_probe_and_child`, `busy_session_rejects_a_second_run` | Wine pause/resume still depends on the existing PRoot tracee sweep |
| Loader and library environment | `GlibcProgramLauncherComponent` builds `LD_LIBRARY_PATH`, `LD_PRELOAD`, `PATH`, imagefs paths | BNL clears the environment and sets only its own variables, `TMPDIR`, and glibc `LD_LIBRARY_PATH`. No inherited `LD_PRELOAD` reaches either probe | Report `launch.argv`; host tests | A future runtime must reproduce the real component's required environment explicitly |

`BionicSteamRuntime.start` already launches the installed Android ARM64EC
Proton `bin/wine` directly; that is the Bionic path, not evidence of glibc
working. `WindowsProbe.startWine` uses `libburan.so run-in` with its own loader
environment. Normal `run`/`run-in` replace the runner with `exec`; only the new
`bnl-run` command stays alive as supervisor. None of those game paths change.

## Packaged artifacts

`bnl/stage.sh` builds and stages these files in `jniLibs/arm64-v8a`:

| File | Role |
| --- | --- |
| `libbnl_ld.so` | glibc 2.43 loader from the pinned `linuxfs-r9` archive (SONAME `ld-linux-aarch64.so.1`) |
| `libbnl_libc.so` | matching glibc C library (SONAME `libc.so.6`) |
| `libbnl_probe.so` | glibc probe executable; `PT_INTERP` is the relative `libbnl_ld.so` |
| `libbnl_child.so` | glibc child executable, started by the glibc probe |
| `libbnl_dso.so` | control DSO loaded with `dlopen` |
| `libbnl_bionic_probe.so` | Bionic control probe, `PT_INTERP=/system/bin/linker64` |
| `libbnl_bionic_child.so` | Bionic child |
| `libbnl_bionic_dso.so` | Bionic control DSO |
| `libbnl_gamescope.so` | glibc preload: DRM device lookup, POSIX shm, `/tmp`, shell-free `execl` |
| `libbnl_launcher.so` | static bionic launcher for Xwayland and its `xkbcomp` |

The files are real files in the APK native library directory, not extracted
code in writable application storage. The loader and libc are packaged under
names ending in `.so` because APK native-library packaging accepts those names;
their internal SONAMEs remain `ld-linux-aarch64.so.1` and `libc.so.6`. The
supervisor creates per-session aliases for those SONAMEs, pointing at the files
in the native library directory. `android:extractNativeLibs="true"` and
`useLegacyPackaging = true` are already part of the application build. All BNL
inputs and outputs are linked or copied with `-Wl,-z,max-page-size=16384`;
`stage.sh` also checks every `LOAD` alignment before accepting the output.

Provenance and hashes are written to `assets/bnl/sources.txt` at build time.
The glibc license text is `buran/bnl/COPYING.LIB` and is packaged as
`assets/notices/bnl-glibc.txt`.

## Process and protocol

```
Gameplay app process
  └─ libburan.so bnl-run ...                 (Rust supervisor, separate process)
       └─ glibc loader + libbnl_probe.so      (separate ARM64 glibc process)
            └─ libbnl_child.so                (exec'd by the glibc probe)
       └─ Bionic control probe                (separate Bionic process, control run)
```

The supervisor:

1. Validates the session, ELF machine, executable bits, `PT_INTERP`, and the
   control DSO type before any `execve`. Staging checks the glibc `DT_NEEDED`
   entries and segment alignment.
2. Creates an `AF_UNIX` `SOCK_SEQPACKET` pair. The child end is inherited as
   `BNL_CONTROL_FD`; the supervisor keeps the other end.
3. Clears the inherited environment and starts the loader directly (glibc) or
   the probe directly (Bionic). Neither receives the app's lifetime pipe.
4. Waits for `ready` with a separate timeout, then for the session with the
   overall timeout.
5. Drains stdout and stderr on two threads so a full pipe cannot deadlock the
   session.
6. Writes `report.json` atomically. The report contains the actual executable,
   interpreter, library path, argv, cwd, PID/process group, every stage with
   duration/errno/detail, exit code or signal, timeout/cancel/control-loss flags,
   and bounded stdout/stderr tails.

The probe reports these stages on the control socket:

`start`, `identity`, `ready`, `dlopen`, `thread`, `resource`, `spawn`, `ipc`,
`child_result`, `exit`.

The child checks its `argv`, environment token/marker and working directory,
then answers `PING` with `PONG <token> <pid> <marker>` and exits with the
requested code (7 in the real run). The child is a real `execve` from the glibc
probe; the supervisor does not start it.

Stop guarantees for this limited graph:

- The probe is the process-group leader (`setpgid(0, 0)`).
- The supervisor sets `PR_SET_PDEATHSIG(SIGKILL)` on the probe.
- The probe sets `PR_SET_PDEATHSIG(SIGKILL)` on its child.
- Timeout/cancel sends `SIGKILL` to the probe's process group. The app keeps
  the runner's stdin pipe open without sending data. Cancel closes the pipe;
  Android process death closes it too. The supervisor records cancellation and
  waits for the probe before publishing the report.
- Closing the control socket makes the probe stop its child and exit.
- A `flock` in `<session>/.buran.lock` prevents a second run in the same
  session and is released by the kernel on exit or crash.

This does not make process groups a universal container for arbitrary
daemonizing descendants. It covers the probe and its direct child only.

## ELF preflight

`libburan.so bnl-probe PATH` prints the facts a launch validates without executing
anything: ELF machine and type, `PT_INTERP`, and whether the file is executable. It is
the same parser `bnl-run` uses, so it rejects truncated or non-ELF files with the same
error. Use it before staging a component or when a launch fails early:

```sh
adb shell run-as app.gameplay.debug \
  "<nativeLibraryDir>/libburan.so bnl-probe <absolute path>"
```

## Running from Gameplay

1. Build and install the modern debug variant:
   ```sh
   ./gradlew :app:assembleModernDebug
   adb install -r app/build/outputs/apk/modern/debug/app-modern-debug.apk
   ```
2. Open **Settings → System → Debug → Buran Native Loader**.
3. Select **Run stage 1 probe**. The app runs the Bionic control probe first,
   then the glibc probe. **Cancel BNL run** closes the lifetime pipe and stops
   the active probe.
4. Select **View last BNL report**, or pull it:
   ```sh
   adb exec-out run-as app.gameplay.debug cat files/bnl/last-report.json > bnl-stage1.json
   ```

Expected fields:

- `bionic.ok == true` and `glibc.ok == true`;
- `glibc.launch.executable` points at the packaged loader (`libbnl_ld.so`);
- `glibc.launch.interpreter` is `libbnl_ld.so`;
- `glibc.stages` contains `dlopen`, `thread`, `resource`, `spawn`, `ipc`,
  `child_result` with `code=7`, and `exit`;
- the `identity` detail contains `tracer=0`;
- no `proot` process appears in `ps` for the session.

There is no fallback. A missing file, wrong ELF machine, failed `execve`,
timeout or non-zero exit is reported as a failure.

## Reproducible build

The normal Buran build stages BNL automatically:

```sh
./gradlew :buran:prepareRuntime
```

To build only the BNL artifacts on Linux x86-64:

```sh
BURAN_BNL_CACHE=$HOME/.cache/buran-gamescope-runtime \
  bash buran/bnl/stage.sh /tmp/bnl-runtime \
  "$ANDROID_HOME/ndk/27.3.13750724"
```

The script downloads the pinned `linuxfs-r9` archive by SHA-256, extracts only
the glibc loader, libc and headers, cross-builds the probes with NDK clang, and
runs static ELF/interpreter/dependency/alignment checks. Network access is
needed only when the archive is not in the cache.
If `buran/.runtime` already exists, Gradle consumes it rather than preparing a
new runtime: point your build at an up-to-date runtime from this checkout.
Staging just the probes does not rebuild the `bnl-run` supervisor.

## Device result (AYN Thor)

Run on 2026-11-29 from an instrumentation process in the installed application
context (`app.gameplay.bnlverify`, the isolated BNL build whose package
suffix allowed installation beside the already signed `app.gameplay.debug`):

- device: AYN Thor, `kalama`, Android 13, API 33;
- target SDK: 36; ABI: `arm64-v8a`; page size: 4096;
- APK SHA-256: `9d9220f81bc6903ade5575da7cf51799b5c23d2b60b272fc49f0ef4c41dfea6f`;
- test APK SHA-256: `b25770cea34ce637734c3737dbe8e2a275c54ae20d80f343dadb7d7759024cc5`.

Both probes completed all stages in the same run:

```text
bionic: start, identity(tracer=0), ready, dlopen(4242), thread(0x5a5a5a5a),
        resource(46 bytes), spawn(pid), ipc, child_result(code=7), exit
glibc:  start, identity(tracer=0), ready, dlopen(4242), thread(0x5a5a5a5a),
        resource(46 bytes), spawn(pid), ipc, child_result(code=7), exit
```

The glibc launch used:

```text
/data/app/.../lib/arm64/libbnl_ld.so
  --library-path /data/user/0/app.gameplay.bnlverify/files/bnl/<session>:/data/app/.../lib/arm64
  --inhibit-cache /data/app/.../lib/arm64/libbnl_probe.so
```

The child was started by the glibc probe, not by the supervisor. The report
shows `interpreter=libbnl_ld.so`, `tracer=0`, and no PRoot path. Artifact
SHA-256 values from the report:

| Artifact | SHA-256 |
| --- | --- |
| `libburan.so` | `94c5149da97e6490ea66546b7294628c3c6229e8ad054fa6e74e2b14cfc17512` |
| `libbnl_ld.so` | `b1f2738bdb51e6419d7062f96c8a44bd68853698dc5ac624fa6ca9f9b03d456d` |
| `libbnl_libc.so` | `6ab264fb4e8df9942b0fb75b48fcd5c30b2f081d8dfaa6c25d7be1d3fce5b2ab` |
| `libbnl_probe.so` | `5a2de48219b76c4ba53b21ec850fc5727b8140f1619f2e73141181732d7065f6` |
| `libbnl_child.so` | `2b2b03666287be50a0dad82acb02c1084832b35b3997b4d299cb4b4c5b2a0456` |
| `libbnl_dso.so` | `8461e5bb18fa7e18a9e1018f59fe97ab51bda898e54fe8fbdf820ea79f696a37` |
| `libbnl_bionic_probe.so` | `925468d4efe8c7f246090880f862ef87c440a3f56d8773bd98308b9dc3d7fd33` |
| `libbnl_bionic_child.so` | `3a656c13ad193793fcdcf2f2515ee7f1a28dd5367929ec6fc398194cf1cb2f6d` |
| `libbnl_bionic_dso.so` | `f1d748c970af8a541c7ae93a9850ddfb1bed3b5f7e1e4c12618f337da3b0f17a` |

The same run can be repeated with:

```sh
./gradlew :app:assembleModernDebugAndroidTest
adb install -r -g app/build/outputs/apk/androidTest/modern/debug/app-modern-debug-androidTest.apk
adb shell am instrument -w \
  -e class app.gamenative.bnl.BnlStage1AndroidTest \
  app.gameplay.debug.test/androidx.test.runner.AndroidJUnitRunner
```

The installed debug package must match the test APK package. The instrumentation
test calls the same `BnlProbe.run` entry point as the Settings tile.

Not yet verified on this device: 16 KiB page configuration, UI tap on the
dual-screen shell (the same entry point was verified through instrumentation),
cancellation from the tile while a session is running, and all error paths on
device. Those error paths are covered by host tests.

## Host checks performed

```sh
cargo test --manifest-path buran/native/Cargo.toml --locked --offline -- --test-threads=1
cargo clippy --manifest-path buran/native/Cargo.toml --locked --offline --all-targets
```

The isolated BNL branch passed 31 Rust tests (13 for BNL). Clippy completed
with three existing warnings in `game_dependencies.rs`. The modified Rust
files pass `rustfmt --check`; the crate-wide check still reports pre-existing
formatting differences in `game_dependencies.rs`.

The `bnl` job in `pluvia-pr-check.yml` runs these three steps (host tests,
clippy, `rustfmt --check` on `bnl.rs` and `tests/bnl_stage1.rs`) on every push to
`nightly` and every pull request that targets `nightly` or `working-builds`.

The integration test builds host Bionic-like and glibc-like probes from the
same C sources and exercises:

- successful glibc and Bionic runs;
- rerun after a completed run (lock release);
- a second run while a session is busy;
- missing probe/artifact;
- non-ELF probe and wrong ELF machine;
- missing child executable at `execve` time;
- non-zero child exit and child signal;
- readiness/session timeout and process-group cleanup;
- 1 MiB stdout/stderr flood without a pipe deadlock;
- manager death leaving no token-bearing probe or child process.
- manager lifetime pipe closure, a persisted cancellation report, and reuse of
  the same session directory after cancellation.

These are host checks. They do not prove Android `execve` policy,
`nativeLibraryDir` extraction, SELinux, or 4 KiB/16 KiB device behavior.

## AYN Thor device procedure and record

Target device: AYN Thor. Record:

- model, Android release, API level, target SDK;
- `arm64-v8a` and `getconf PAGE_SIZE` (4 KiB or 16 KiB);
- SHA-256 of `libburan.so`, `libbnl_ld.so`, `libbnl_libc.so`, both probes and
  both children from `last-report.json`;
- actual launch argv, interpreter and cwd from the report;
- every stage result, exit code and duration;
- whether `ps -A` shows PRoot or a tracer for the probe.

The report includes all hashes and device fields except the exact `getconf`
value; the page size is in the `identity` stage. If a device is unavailable,
record that no device result exists. A run on the x86-64 emulator is not a
substitute for the ARM64 target.

## Next component

### Native Xwayland loader check

`BnlXwaylandAndroidTest` runs the existing Gamescope rootfs's `Xwayland
-version` using the packaged glibc loader, with no PRoot, inherited environment,
or changes to the normal graphics session. It exercises executable mapping and
dependency resolution from the Gameplay app context. It does **not** open a
Wayland connection or start an X11 server.

Build and install the matching instrumentation APK as above, then run:

```sh
adb shell am instrument -w \
  -e class app.gamenative.bnl.BnlXwaylandAndroidTest \
  app.gameplay.debug.test/androidx.test.runner.AndroidJUnitRunner
```

Use the matching package suffix if the app was installed alongside an existing
build. The test prints the actual argv and Xwayland output to Android logcat.

Passed on AYN Thor (Android 13 / API 33, target SDK 36, ARM64, 4 KiB pages)
in `app.gameplay.bnlverify`: instrumentation reported `OK (1 test)`, and
`Xwayland -version` exited with code 0. The actual argv used the packaged
`libbnl_ld.so` and the libraries and Xwayland executable from the installed
Gamescope rootfs. That rootfs supplied files only; it was not mounted as `/`.

### Private Xwayland session

A launch with every socket transport disabled fails on Thor with `Cannot
establish any listening sockets`. The diagnostic `bnl-xwayland SESSION LOADER
RUNTIME` instead binds `SESSION/x11.sock` in a mode-0700 directory and passes
that descriptor to Xwayland via `-listenfd` instead of creating its usual
listening sockets under `/tmp`. The instrumentation test starts DroidDeck on
a private Wayland socket, requests the software `-shm` path, waits for
`-displayfd`, then uses the existing Kotlin X11 client and an ephemeral
MIT-MAGIC-COOKIE-1 to check the setup reply. The runner uses `exec`, so the
test owns the Xwayland PID directly and stops it before removing the session.

On AYN Thor the private listener first stopped at the keymap compiler
(`sh: /usr/bin/xkbcomp: inaccessible or not found`, then
`Failed to activate virtual core keyboard: 2`). The session patch described below
fixed it. Verified on 2026-11-29 (Android 13 / API 33, target SDK 36, ARM64, 4 KiB
pages): Xwayland compiled its keymap through the session `xkbcomp` wrapper, logged
`The XKEYBOARD keymap compiler (xkbcomp) reports:` (non-fatal diagnostics from the
rootfs compiler), reached `-displayfd`, stayed alive, and the X11 setup reply passed;
instrumentation reported `OK (1 test)`. An unprivileged process still gets the
`-nolock` warning. Reproduce with:

```sh
adb shell am instrument -w -e bnlXwaylandReady true \
  -e class 'app.gamenative.bnl.BnlXwaylandAndroidTest#reachesXwaylandDisplayReadyOnDroidDeck' \
  app.gameplay.debug.test/androidx.test.runner.AndroidJUnitRunner
```

### xkbcomp reachability

The pinned Xwayland 24.1.13 keeps the keymap compiler directory in a compiled-in
`XKB_BINDIR` string (`/usr/bin`), and only `-xkbdir` is a runtime option. Android has no
`/usr/bin`, so the recorded failure (`sh: /usr/bin/xkbcomp: inaccessible or not found`)
cannot be fixed from the environment.

`bnl::xwayland` therefore copies Xwayland into the session, rewrites that one string to
`./bnlbin` (the copy is checked: the string must sit next to `/usr/share/X11/xkb`), and
writes a session `bnlbin/xkbcomp` wrapper that runs the rootfs compiler through the
packaged loader. Xwayland's `.xkm` output already lands in `XDG_RUNTIME_DIR`, which is
the session directory. Nothing is rebuilt, no preload is used, and the host tests cover
both the string patch and the wrapper contents.

The preload route was tried first and rejected: a `libbnl_xkbcomp.so` that overrides
`popen()` loads into Xwayland, but the server still binds libc's `popen`, so the command
was never rewritten.

Verified on AYN Thor on 2026-11-29 with the private-session instrumentation test above.
The PRoot graphics path is still the production one; Gamescope itself is the next
component to move.
### Gamescope migration

Status on AYN Thor (2026-11-29). The packaged Gamescope 3.16.29+ now runs with no PRoot
at all: `BnlGamescopeAndroidTest` loads it through the glibc loader (`--version`,
`--help`), and `BnlGamescopeSessionAndroidTest` (opt-in, `-e bnlGamescopeSession true`)
starts a real session on a private DroidDeck Wayland socket.

Reaching that session needed four host services that PRoot used to fabricate:

1. **DRM device** — `drmGetDeviceFromDevId()` failed because Turnip reports the KGSL
   device (475:0) while Android only exposes `/dev/dri/renderD128`. The shim answers
   with that render node.
2. **POSIX shm** — wlroots allocates anonymous shm through `shm_open` (`/dev/shm`).
   Names are mapped into `BNL_SHM_DIR` and unlinked immediately.
3. **`/tmp`** — wlroots claims a display by creating `/tmp/.X%d-lock`, `mkdir`s
   `/tmp/.X11-unix` and binds the socket there. Paths below `/tmp` are mapped into
   `BNL_SHM_DIR/tmp`; the abstract socket stays untouched.
4. **Shell-free spawn** — Xwayland's `xkbcomp` runs through `/bin/sh -c`, and the bionic
   shell aborts when the glibc host shim is in `LD_PRELOAD`. `execl` is intercepted and
   the command is executed directly.

Two more pieces come from the launcher and the session setup: a copied
`freedreno_icd.json` with an absolute `library_path`, and `-xkbdir` plus `-nolock`
appended to Xwayland (wlroots passes neither, so Xwayland looked for its keymap data
under the compiled-in `/usr/share/X11/xkb`).

The log now shows Gamescope selecting Turnip, initialising the Wayland backend,
running the compositor on `gamescope-0`, starting Xwayland through the launcher, and
`xkbcomp` compiling the keymap.

The session then stopped at gamescope's `CWaylandServer::on_xwayland_ready`, which runs
`dpy = XOpenDisplay(":0")`; `steamcompmgr.cpp` exits with `xwm: Can't open display`
when that returns null.

A second-client probe (`buran/bnl/bnl_x11_client.c`) shows the underlying problem:
Xwayland starts, falls back in glamor and compiles its keymap, but it never answers an
X11 connection setup. A client's `connect()` is queued by the wlroots-bound socket and
then blocks forever on the setup reply, for both the abstract socket and the
session-mapped `/tmp/.X11-unix/X0`. The shim's `XOpenDisplay` retry removes the
immediate `exit(1)` only because steamcompmgr now blocks inside that call, so the
session is *not* usable yet. `BnlGamescopeSessionAndroidTest` therefore asserts only
what is true (Xwayland started, keymap compiled, Gamescope alive) and prints the client
probe result; `-e bnlX11Client true` turns the probe into an assertion once it passes.

A process dump during the session narrows this down: Xwayland runs with seven threads,
sleeps in `do_sys_poll`, and holds both listening sockets (the abstract
`/tmp/.X11-unix/X0` and the session-mapped file, each with the listen flag and refcount
2). `/proc/<pid>/net/unix` also shows one connection queued on the abstract socket that
is never accepted, so Xwayland's main loop never reaches `accept()`.

The likely cause is a deadlock of the two halves: Xwayland is a Wayland client of
Gamescope and needs the Gamescope loop to answer its startup requests, while
`steamcompmgr` is blocked inside `XOpenDisplay` waiting for Xwayland. Breaking it means
making the display connect non-blocking: either run `XOpenDisplay` with a short timeout
in a helper thread, or make `connect()` fail fast instead of queueing, so
`steamcompmgr` keeps yielding to the compositor loop and retries. Once a client
handshake succeeds, `-e bnlX11Client true` turns the probe into an assertion.

Two further findings came out of that debugging. Gamescope imports `stat64`/`lstat64`
rather than plain `stat`, so the shim maps those as well; without it wlroots aborts with
`Failed to stat /tmp/.X11-unix` and no display is chosen at all. With the mapping in
place, Xwayland starts and compiles its keymap.

A 40-second client probe then answers the timing question: the connection is accepted
immediately, but the setup reply never arrives (the read times out with `EAGAIN`), so
this is not merely slowness. wlroots hands the compositor to Xwayland through the
`WAYLAND_SOCKET` descriptor pair rather than `WAYLAND_DISPLAY`; overriding
`WAYLAND_DISPLAY` was tried and reverted (DroidDeck still logs the Xwayland process
connecting to the host socket and disconnecting 17 seconds later). A pre-warmed-display
experiment (a helper thread opens the display while the loop is free and the shim hands
the cached connection to `XOpenDisplay`) was also reverted: it confirms the long delay
but does not complete the handshake.

Dumping the Xwayland environment does not settle the descriptor question: libwayland
unsets `WAYLAND_SOCKET` after taking the fd, so its absence in `/proc/<pid>/environ` is
expected and proves nothing either way. The child fd table confirms the process holds the
wlroots socketpair ends, so the fd is inherited; what fails is the X11 side, where the
server accepts a connection and never answers the setup request.

Tracing `accept()` from inside Xwayland is not possible the same way: Xwayland runs
without the host shim, and preloading it breaks its keymap compiler. The reason is
symbol interposition: the shim overrides `open`, `stat`, `mkdir`, `bind` and `shm_open`,
but Xwayland reaches `execl()` through a path the override does not take, so the bionic
shell tries to load the glibc shim and dies.

The launcher trace settles the descriptor question: wlroots passes
`-listenfd 39 -listenfd 40 -displayfd 44`, and at that moment all three are open (two
sockets and a pipe), so inheritance through the launcher, loader and Xwayland is intact.
Preloading the shim into Xwayland is possible after all: its `execl` override does fire
(earlier markers were hidden because wlroots sends the child stderr to `/dev/null`). A
`BNL_TRACE_ONLY` mode keeps path rewriting out of Xwayland while recording events, and it
shows that Xwayland spawns `xkbcomp` but never calls `accept()` at all. So the server
stops before its X11 event loop, most likely inside the Wayland roundtrip back to
Gamescope, whose loop is blocked in the ready callback. That is the deadlock to break,
and it cannot be fixed from outside: the next step is a Gamescope build from source with
wlroots logging (or a small patch to defer the ready callback) rather than more probes.

accepting. That keeps the debugging loop short and does not depend on Gamescope.'s
timing.

### Checking Xwayland glamor on Thor

The native session sets up the Turnip ICD and Mesa driver paths. On KGSL,
`MESA_LOADER_DRIVER_OVERRIDE=zink` alone can still leave EGL on llvmpipe
after a failed device probe. Xwayland rejects that renderer and disables
glamor. The launcher sets `GALLIUM_DRIVER=zink` for Xwayland so the retry
also uses Zink. An initial `ZINK: failed to choose pdev` can still appear.

With a game running in BNL Gamescope on a connected debug device, run
`python buran/bnl/check_glamor.py` from the repository root. Pass the
package name as an argument if it differs from `app.gameplay.debug`.
The check looks for a glamor fallback, verifies Turnip in the Xwayland
process and queries DRI3 on the authenticated X11 socket.

PipeWire capture remains unavailable because the runtime rootfs ships
`libpipewire` without the configuration, modules or SPA plugins it needs.
`BNL_TRACE=1` keeps the socket trace in `BNL_SHM_DIR/trace.log`.

## Steam login without PRoot

The three reverse-engineered ports (`steambootstrap`, `redirect`, `kgslshim`) are built
for bionic and staged next to the supervisor as `libburan_steambootstrap.so`,
`libburan_redirect_bionic.so` and `libburan_kgslshim.so`. The supervisor runs the login
component exactly like any other artifact:

```sh
HOME=<session or app files> \
Steam3Master=<path> \
SteamClientService=<path> \
BNL_PASS_SB_ACCOUNT=<account> \
BNL_PASS_SB_REFRESH_TOKEN=<refresh token> \
BNL_PASS_SB_STEAMID64=<steamid64> \
BNL_PASS_SB_ISOLATED_SESSION=1 \
BNL_PASS_SB_OVERLAY_SOCKET=<overlay socket name> \
libburan.so bnl-component <libdir>/libburan_steambootstrap.so <appid> <libdir>/libsteamclient.so <ready file>
```

`HOME`, `Steam3Master` and `SteamClientService` are copied from the supervisor
environment automatically; everything prefixed `BNL_PASS_` is forwarded without the
prefix, so credentials stay opt-in. Verified on Thor: the prebuilt reports `abi=bionic`
and reaches its `SteamHost: start` path, failing only because the probe passes a
nonexistent `libsteamclient.so` path.
