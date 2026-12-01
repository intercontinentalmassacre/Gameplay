#!/usr/bin/env bash
# Stage the Buran FEX (arm64ec Proton + FEX) runtime from the pinned Nightlies
# release. Produces assets/wine-runtime.zip, wine-links.tsv, wine-payload.id and
# the libburan_wine*.so wrappers, i.e. everything the FEX engine needs without PRoot.
set -euo pipefail

output=${1:?Usage: fex-stage.sh OUTPUT [NDK]}
ndk=${2:-}
root=$(cd "$(dirname "$0")" && pwd)
cache=${BURAN_FEX_CACHE:-"${XDG_CACHE_HOME:-$HOME/.cache}/buran-fex-runtime"}
work=$(mktemp -d "$output/.fex-stage.XXXXXXXX")
trap 'rm -rf "$work"' EXIT

mkdir -p "$output" "$cache"

verify() {
    printf '%s  %s\n' "$1" "$2" | sha256sum -c --status
}

fetch() {
    local name=$1 url=$2 hash=$3
    if [[ ! -f "$cache/$name" ]] || ! verify "$hash" "$cache/$name"; then
        curl --retry 3 -fLSs "$url" -o "$work/$name"
        verify "$hash" "$work/$name"
        mv -f "$work/$name" "$cache/$name"
    fi
}

proton=proton-11.0-arm64ec-20260422.1559.wcp
fex=FEX-2611+134-Nightly-324f17b10.wcp
nightlies=https://github.com/The412Banner/Nightlies/releases/download
fetch "$proton" "$nightlies/Proton-11/$proton" 0fcad2f92a3f7726d74da8ad29a855577a4b1e50a03c06040b15db3d50683083
fetch "$fex" "$nightlies/nightly-20261201-081746/FEX-2611%2B134-Nightly-324f17b10.wcp" 7b0e46f88142443e083de1fe4ddfce46d1b8079a021cf5c04715ede109950371
wine_source=https://raw.githubusercontent.com/maxjivi05/proton-wine/2642b4dce9c29c9b895dda61de03408a18d5dfb1
fetch Wine-LICENSE.txt "$wine_source/LICENSE" ae025f125a5d639f0f7abe5146efa1e3d7453cc10b744b2910806fa3f46626ef
fetch Wine-COPYING.LIB.txt "$wine_source/COPYING.LIB" e237fa56668030e928551ddd60f05df5fe957f75eab874bbd017e085ed722e7c
fetch FEX-LICENSE.txt https://raw.githubusercontent.com/FEX-Emu/FEX/2498816b307ee341e3af9056e19fcdb54e1c3f3a/LICENSE f34a779f56b36d22b20e1b990d23e583a6a7ca071331925fa46156441c77a1ee

mkdir -p "$work/assets/notices" "$work/jniLibs/arm64-v8a"
for license in Wine-LICENSE.txt Wine-COPYING.LIB.txt FEX-LICENSE.txt; do
    cp "$cache/$license" "$work/assets/notices/"
done
cp "$root/fex/runtime-notices.txt" "$work/assets/notices/windows-runtime.txt"
python3 "$root/fex/wcp.py" extract "$cache/$proton" "$work/proton" --type Proton
python3 "$root/fex/wcp.py" extract "$cache/$fex" "$work/fex" --type FEXCore

python3 - "$work" <<'PYTHON_STAGE'
from pathlib import Path
import shutil
import hashlib
import struct
import sys
from zipfile import ZIP_DEFLATED, ZipFile

work = Path(sys.argv[1])
proton = work / "proton"
assets = work / "assets"
native = work / "jniLibs/arm64-v8a"
unix = Path("lib/wine/aarch64-unix")
links = {
    unix / "wine": "libburan_wine.so",
    unix / "wine-preloader": "libburan_wine_preloader.so",
    Path("bin/wineserver"): "libburan_wineserver.so",
}
for module in sorted((proton / unix).glob("*.so")):
    links[module.relative_to(proton)] = f"libburan_wine_{module.name}"

def check_elf(path):
    with path.open("rb") as binary:
        header = binary.read(20)
    if header[:6] != b"\x7fELF\x02\x01" or struct.unpack_from("<H", header, 18)[0] != 183:
        raise ValueError(f"Expected an AArch64 ELF file at {path}")

def pe_machine(path):
    data = path.read_bytes()
    offset = struct.unpack_from("<I", data, 0x3C)[0]
    return struct.unpack_from("<H", data, offset + 4)[0]

for source, name in links.items():
    check_elf(proton / source)
    shutil.copyfile(proton / source, native / name)

links[Path("bin/wine")] = links[unix / "wine"]
links[Path("bin/wine-preloader")] = links[unix / "wine-preloader"]

with (assets / "wine-links.tsv").open("w", encoding="utf-8") as table:
    for source, name in links.items():
        table.write(f"{source.as_posix()}\t{name}\n")

with ZipFile(assets / "wine-runtime.zip", "w", ZIP_DEFLATED, compresslevel=3) as archive:
    for subtree in ("lib/wine/aarch64-windows", "lib/wine/i386-windows", "share/wine"):
        for file in sorted((proton / subtree).rglob("*")):
            if file.is_file() and file.suffix != ".a":
                with file.open("rb") as binary:
                    if binary.read(4) == b"\x7fELF":
                        raise ValueError(f"Native ELF must use APK native libraries: {file}")
                archive.write(file, file.relative_to(proton).as_posix())
    # ARM64EC images keep an AMD64 COFF machine and mark ARM64EC in load config.
    for name, machines in (("libarm64ecfex.dll", (0xA641, 0x8664)), ("libwow64fex.dll", (0xAA64,))):
        path = "system32/" + name
        source = work / "fex" / path
        if pe_machine(source) not in machines:
            raise ValueError(f"Unexpected PE machine in {source}")
        archive.write(source, "fex/" + path)
    for internal in ("lib/wine/aarch64-windows/ntdll.dll", "share/wine/wine.inf", "share/wine/nls/l_intl.nls"):
        archive.getinfo(internal)
    digest = hashlib.sha256()
    for entry in archive.infolist():
        digest.update(f"{entry.filename}\0{entry.file_size}\0{entry.CRC}\n".encode())
    (assets / "wine-payload.id").write_text(digest.hexdigest() + "\n")
PYTHON_STAGE

if [[ ${BURAN_FEX_SKIP_SHIM:-0} != 1 ]]; then
    compiler=${BURAN_FEX_CC:-}
    if [[ -z $compiler && -n $ndk ]]; then
        compiler="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android29-clang"
    fi
    if [[ -z $compiler || ! -x $compiler ]]; then
        printf 'Set BURAN_FEX_CC to an aarch64-linux-android clang, or BURAN_FEX_SKIP_SHIM=1.\n' >&2
        exit 1
    fi
    printf 'LIBC { global: realpath; local: *; };\n' > "$work/paths.map"
    "$compiler" -shared -fPIC -O2 -Wall -Wextra -Werror -Wl,--version-script="$work/paths.map" \
        -Wl,-soname,libburan_winepaths.so \
        "$root/fex/runtime-wine-paths.c" -ldl -o "$work/jniLibs/arm64-v8a/libburan_winepaths.so"
fi

mkdir -p "$output/assets/notices" "$output/jniLibs/arm64-v8a"
rm -f -- "$output/jniLibs/arm64-v8a"/libburan_wine*.so
mv -f "$work/assets/wine-links.tsv" "$work/assets/wine-runtime.zip" "$work/assets/wine-payload.id" "$output/assets/"
mv -f "$work/assets/notices/"* "$output/assets/notices/"
if [[ -d $work/jniLibs/arm64-v8a ]]; then
    mv -f "$work/jniLibs/arm64-v8a/"* "$output/jniLibs/arm64-v8a/" 2>/dev/null || true
fi
