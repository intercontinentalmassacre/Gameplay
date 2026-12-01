#!/usr/bin/env bash
# Build the pinned BNL stage-1 probes and package the glibc loader/library pair.
set -euo pipefail
export LC_ALL=C

output=${1:?Usage: stage.sh OUTPUT NDK}
ndk=${2:?Usage: stage.sh OUTPUT NDK}
script=$(cd "$(dirname "$0")" && pwd)
src=$(cd "$script/../native/bnl" && pwd)
# The bionic launcher and the host shim live next to this script, while the
# bionic/glibc probes live in native/bnl.
shim=$(cd "$script" && pwd)
cache=${BURAN_BNL_CACHE:-${BURAN_GAMESCOPE_CACHE:-"${XDG_CACHE_HOME:-$HOME/.cache}/buran-gamescope-runtime"}}
mkdir -p "$cache"
work=$(mktemp -d "$cache/.stage.XXXXXXXX")
trap 'rm -r -- "$work"' EXIT

linuxfs=linuxfs-r9.tar.zst
linuxfs_sha=d3240c1531531615b0dd06b6ad56e92db9015a8641eb18c3a613835ae45992e7
linuxfs_url=https://github.com/The412Banner/winlator-contents/releases/download/linuxfs-r9/linuxfs.tar.zst
glibc_version=2.43+r22+g8362e8ce10b2-2

mkdir -p "$cache" "$output/assets/bnl" "$output/assets/notices" "$output/jniLibs/arm64-v8a"
native="$output/jniLibs/arm64-v8a"
clang="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/clang"
clang_rt=$(find "$ndk/toolchains/llvm/prebuilt/linux-x86_64/lib/clang" \
    -path '*/linux/libclang_rt.builtins-aarch64-android.a' -print -quit)
if [[ ! -x $clang || -z $clang_rt ]]; then
    printf 'BNL requires the Android NDK clang and compiler-rt: %s\n' "$clang" >&2
    exit 1
fi

fetch() {
    local file=$1 url=$2 digest=$3
    if [[ ! -f "$cache/$file" ]] || ! printf '%s  %s\n' "$digest" "$cache/$file" | sha256sum -c --status; then
        curl -fLSs --retry 2 "$url" -o "$work/$file"
        printf '%s  %s\n' "$digest" "$work/$file" | sha256sum -c --status
        mv "$work/$file" "$cache/$file"
    fi
}

fetch "$linuxfs" "$linuxfs_url" "$linuxfs_sha"
sysroot="$work/sysroot"
mkdir -p "$sysroot"
tar --zstd -xf "$cache/$linuxfs" -C "$sysroot" \
    ./usr/include ./usr/lib/libc.so.6 ./usr/lib/ld-linux-aarch64.so.1 \
    ./usr/lib/Scrt1.o ./usr/lib/crti.o ./usr/lib/crtn.o ./usr/lib/libc_nonshared.a ./usr/lib/libc.so

# Bionic control probe: the ordinary Android ABI, direct execve from the app.
"$clang" --target=aarch64-linux-android29 -O2 -Wall -Wextra -Werror -fPIE -pie \
    -Wl,-z,max-page-size=16384 -Wl,-rpath,'$ORIGIN' \
    -o "$native/libbnl_bionic_probe.so" "$src/bnl_probe.c" -ldl
"$clang" --target=aarch64-linux-android29 -O2 -Wall -Wextra -Werror -fPIE -pie \
    -Wl,-z,max-page-size=16384 -Wl,-rpath,'$ORIGIN' \
    -o "$native/libbnl_bionic_child.so" "$src/bnl_child.c"
"$clang" --target=aarch64-linux-android29 -O2 -Wall -Wextra -Werror -fPIC -shared \
    -Wl,-soname,libbnl_bionic_dso.so -Wl,-z,max-page-size=16384 \
    -o "$native/libbnl_bionic_dso.so" "$src/bnl_dso.c"

# glibc probe: a normal glibc PIE whose PT_INTERP is a relative file name.
# The supervisor creates that name in the per-session directory so the child
# exec can use the packaged loader without a package-specific absolute path.
# Static bionic launcher: a shell script cannot start while a glibc object is in
# LD_PRELOAD, so Xwayland and xkbcomp go through this launcher instead.
"$clang" --target=aarch64-linux-android29 -static -O2 -Wall -Wextra -Werror \
    -Wl,-z,max-page-size=16384 -o "$native/libbnl_launcher.so" "$shim/bnl_launcher.c"
glibc_flags=(
    --target=aarch64-linux-gnu --sysroot="$sysroot" -fuse-ld=lld -O2
    -Wall -Wextra -Werror -nostdlib
    -Wl,--dynamic-linker=libbnl_ld.so -Wl,-rpath,'$ORIGIN'
    -Wl,-z,max-page-size=16384
)
"$clang" "${glibc_flags[@]}" \
    "$sysroot/usr/lib/Scrt1.o" "$sysroot/usr/lib/crti.o" \
    "$src/bnl_probe.c" "$sysroot/usr/lib/crtn.o" \
    -L"$sysroot/usr/lib" -lc "$clang_rt" -o "$native/libbnl_probe.so"
"$clang" "${glibc_flags[@]}" \
    "$sysroot/usr/lib/Scrt1.o" "$sysroot/usr/lib/crti.o" \
    "$src/bnl_child.c" "$sysroot/usr/lib/crtn.o" \
    -L"$sysroot/usr/lib" -lc "$clang_rt" -o "$native/libbnl_child.so"
"$clang" --target=aarch64-linux-gnu --sysroot="$sysroot" -fuse-ld=lld -O2 \
    -Wall -Wextra -Werror -fPIC -shared -nostdlib \
    -Wl,-soname,libbnl_dso.so -Wl,-rpath,'$ORIGIN' -Wl,-z,max-page-size=16384 -Wl,-z,defs \
    "$src/bnl_dso.c" -L"$sysroot/usr/lib" -lc "$clang_rt" -o "$native/libbnl_dso.so"

# Gamescope host shims: DRM device lookup, POSIX shm and the X11 socket path,
# all of which PRoot used to fabricate. Like the probes it links against no libc.
"$clang" --target=aarch64-linux-gnu -O2 -Wall -Wextra -Werror -fPIC -shared -nostdlib \
    -Wl,-soname,libbnl_gamescope.so -Wl,-z,max-page-size=16384 \
    "$shim/bnl_gamescope.c" -o "$native/libbnl_gamescope.so"
cp "$sysroot/usr/lib/ld-linux-aarch64.so.1" "$native/libbnl_ld.so"
cp "$sysroot/usr/lib/libc.so.6" "$native/libbnl_libc.so"

check_elf() {
    local path=$1 machine=$2
    if ! readelf -h "$path" | grep -q "Machine:.*$machine"; then
        printf 'Unexpected ELF machine in %s\n' "$path" >&2
        exit 1
    fi
}
check_interp() {
    local path=$1 interp=$2
    if ! readelf -l "$path" | grep -Fq "Requesting program interpreter: $interp"; then
        printf 'Unexpected PT_INTERP in %s, expected %s\n' "$path" "$interp" >&2
        exit 1
    fi
}
for path in libbnl_ld.so libbnl_libc.so libbnl_probe.so libbnl_child.so libbnl_dso.so \
            libbnl_bionic_probe.so libbnl_bionic_child.so libbnl_bionic_dso.so libbnl_gamescope.so libbnl_launcher.so; do
    check_elf "$native/$path" AArch64
done
check_interp "$native/libbnl_probe.so" libbnl_ld.so
check_interp "$native/libbnl_child.so" libbnl_ld.so
check_interp "$native/libbnl_bionic_probe.so" /system/bin/linker64
check_interp "$native/libbnl_bionic_child.so" /system/bin/linker64
for path in libbnl_probe.so libbnl_child.so libbnl_dso.so; do
    needed=$(readelf -d "$native/$path" | sed -n 's/.*NEEDED.*\[\(.*\)\].*/\1/p' | tr '\n' ' ')
    if [[ $needed != "libc.so.6 " ]]; then
        printf 'Unexpected glibc dependencies in %s: %s\n' "$path" "$needed" >&2
        exit 1
    fi
done
check_pages() {
    local path=$1 align
    while IFS= read -r align; do
        case "$align" in
            0x4000|0x10000|0x20000|0x40000|0x80000|0x100000) ;;
            *)
                printf '%s has LOAD alignment %s, below 16 KiB\n' "$path" "$align" >&2
                exit 1
                ;;
        esac
    done < <(readelf -lW "$native/$path" | awk '/^  LOAD/ {print $NF}')
}
for path in libbnl_ld.so libbnl_libc.so libbnl_probe.so libbnl_child.so libbnl_dso.so \
            libbnl_bionic_probe.so libbnl_bionic_child.so libbnl_bionic_dso.so libbnl_gamescope.so libbnl_launcher.so; do
    check_pages "$path"
done

{
    printf 'glibc version: %s\n' "$glibc_version"
    printf 'source archive: %s\n' "$linuxfs_url"
    printf 'source archive sha256: %s\n' "$linuxfs_sha"
    printf 'glibc source: https://sourceware.org/git/glibc.git (tag glibc-2.43)\n'
    printf 'glibc license: LGPL-2.1-or-later (COPYING.LIB)\n'
    for path in libbnl_ld.so libbnl_libc.so libbnl_probe.so libbnl_child.so libbnl_dso.so \
                libbnl_bionic_probe.so libbnl_bionic_child.so libbnl_bionic_dso.so libbnl_gamescope.so libbnl_launcher.so; do
        printf '%s sha256: %s\n' "$path" "$(sha256sum "$native/$path" | cut -d ' ' -f 1)"
    done
} > "$output/assets/bnl/sources.txt"

cp "$script/COPYING.LIB" "$output/assets/notices/bnl-glibc.txt"
cat >> "$output/assets/notices/bnl-glibc.txt" <<EOF

Buran BNL stage 1 packages glibc $glibc_version from:
$linuxfs_url
$linuxfs_sha
EOF
