# Embedded Buran runtime

Gameplay includes Buran in the modern ARM64 variants. The module contains its own sources and build inputs. The legacy variants build without it.

Box64 uses a Linux ARM64 glibc Fossilize layer and replayer, not the Android
Bionic libraries. To rebuild the packaged Box64 payload, run
`bash tools/build-box-fossilize.sh` from the repository root with CMake, Ninja,
and an AArch64 Linux cross toolchain. Box64 captures and replays into its own
per-game state. If the glibc payload is absent, Fossilize is skipped and the
game still launches. The packaged `box-gamepad` bridge is built from
`gamescope/runtime-gamepad.c` using the same compiler and sysroot as
`gamescope/runtime-stage.sh`; it also enables the mapper with cached rootfs images.

## Clean Linux build

Use Linux x86-64, JDK 17, Android SDK 36, NDK 27.3.13750724 and Rustup. The toolchain file selects Rust 1.89.0 and the Android ARM64 target. Install the archive tools on Debian or Ubuntu before the first build.

```sh
sudo apt-get install binutils curl dpkg python3 unzip xz-utils zstd
sdkmanager --install 'platforms;android-36' 'ndk;27.3.13750724'
./gradlew :app:assembleModernDebug
```

The signed modern release uses the same runtime preparation. Its signing setup is described in the [main build documentation](../README.md#updates-and-releases).

The Gradle task `:buran:prepareRuntime` builds the native runner and JNI libraries and prepares the pinned guest assets in `buran/build/runtime`. Source download caches live under `${XDG_CACHE_HOME:-$HOME/.cache}` by default. The first build needs network access for the Android toolchain, Rust dependencies and pinned runtime packages.

## Prebuilt Gameplay ports

The modern variants package the Steam bootstrap, redirect shims and KGSL shim from
`prebuilt/gameplay-ports`. Each build type uses binaries targeting its own Android
application ID. The guest binaries target Debian 12 (glibc 2.36). To update the
ports, import the matching `gameplay-ports` output from the native component build.

The public Gameplay build leaves out Framegen Free.

## BNL stage 1

The native loader experiment is described in [bnl/README.md](bnl/README.md). It
runs the Bionic control probe and a separate glibc ARM64 probe from **Settings →
System → Debug → Buran Native Loader**. It is an explicit diagnostic, not part of
the normal game launch path, and it has no PRoot fallback.

## Using an existing runtime

For Windows or macOS, or for a local build without the source download caches, prepare the runtime on a Linux x86-64 host from the same checkout and copy the result to `buran/.runtime`. Use the entire directory, including `assets` and `jniLibs`.

```sh
./gradlew :buran:prepareRuntime
```

If `buran/.runtime` exists, Gradle uses it and validates the required nonempty files in [runtime-files.txt](runtime-files.txt), the Gamescope rootfs SHA-256 and the checked-in desktop-exit helper executables. Use a current cache from the same revision after changes to native code or runtime packages.

The Windows helpers come from Buran's desktop-exit probe and are distributed with their source. To regenerate them, set `LLVM_BIN` to the NDK LLVM bin directory and run `bash buran/native/windows/build-desktop-exit.sh` from the project root. See [NOTICE](NOTICE) for runtime provenance.

## Verifying a launch fix

If a device-side change makes a game work, put that change in the build or the
normal launcher before counting the fix as verified. Test the resulting APK
through **Play** on the game card with a prefix the launcher prepared. Record the
last screen reached. For a menu regression, verify the menu responds to input.
When testing Steam integration, also verify that the game sees the signed-in client.

Thor launch regressions reproduced through the Steam game card:

- Audiosurf (12900): the packaged Gamescope fix addresses partial frames from
  reused shared-memory buffers. The player log confirms Steam login and ownership.
  The subsequent white loading screen is a separate crash in the game's
  `Awesomium.dll` at RVA `0x476a04` while the news URL is displayed. The
  same crash reproduces with the shared fonts visible to Fontconfig.
- Castle of Illusion (227600): after the signed-in client services the game's
  `SteamClient012` requests, DXVK reports a `vkQueuePresentKHR` access violation
  during the windowed-to-fullscreen resize. Setting Mesa's presentation mode to
  FIFO did not fix the crash on Thor. Disabling Wine Desktop instead produced
  a null read at `0x004a2df2` in the game before it created a swapchain.

## Private Android Steam test payload

Set `GAMEPLAY_ANDROID_STEAM_RUNTIME` to the absolute path of a locally supplied `steam-androidarm64-20260709.tzst` archive and place `lsteamclient-arm64ec-proton10.tzst` next to it. The build verifies both SHA-256 checksums and includes five Android client libraries and three Proton 10 ARM64EC bridge binaries in the debug assets. Keep both archives outside Git. A `tar` with Zstandard decompression support is required. This payload is specific to Android Bionic and its matching Proton 10 guest.
