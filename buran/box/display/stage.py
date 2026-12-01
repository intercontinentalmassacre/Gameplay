#!/usr/bin/env python3
"""Stage the pinned Android Xvfb packages and relocate their Termux prefix."""
import concurrent.futures
import hashlib
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tempfile
import urllib.request
import zipfile

output = Path(sys.argv[1])
directory = Path(__file__).resolve().parent
cache = Path.home() / ".cache/buran-display"
cache.mkdir(parents=True, exist_ok=True)
packages = [line.split() for line in (directory / "packages.txt").read_text().splitlines()]
old_prefix = b"/data/data/com.termux/files/usr"
prefix = b"/data/data/org.buran.runtime/fs"
assert len(old_prefix) == len(prefix)

def download(row):
    name, expected, url = row
    path = cache / (expected + ".deb")
    if path.exists() and hashlib.sha256(path.read_bytes()).hexdigest() == expected:
        return name, path
    with urllib.request.urlopen(url, timeout=45) as response:
        data = response.read()
    if hashlib.sha256(data).hexdigest() != expected:
        raise ValueError(f"Package hash mismatch: {name}")
    path.write_bytes(data)
    return name, path

def renamed(name):
    if name == "Xvfb":
        return "libburan_xvfb.so"
    if name == "xkbcomp":
        return "libburan_xkbcomp.so"
    stem, tail = name.split(".so", 1)
    return ("libd" + (stem[3:] if tail else stem[4:])) + ".so"

with tempfile.TemporaryDirectory(prefix="buran-display-") as work:
    tree = Path(work) / Path(old_prefix.decode()).relative_to("/")
    with concurrent.futures.ThreadPoolExecutor(max_workers=8) as pool:
        for name, package in pool.map(download, packages):
            subprocess.run(["dpkg-deb", "-x", str(package), work], check=True)

    system = {"libc.so", "libm.so", "libdl.so", "liblog.so", "libandroid.so", "libz.so"}
    wine_aliases = {name: name for name in (
        "libX11.so", "libXext.so", "libXfixes.so", "libXrandr.so", "libXrender.so",
        "libXi.so", "libXcursor.so", "libXcomposite.so", "libfreetype.so",
    )}
    wine_aliases["libandroid-sysvshm.so"] = "libandroid-shmem.so"
    paths = {name: tree / "bin" / name for name in ("Xvfb", "xkbcomp")}
    paths.update({name: tree / "lib" / name for name in wine_aliases.values()})
    pending = list(paths)
    while pending:
        name = pending.pop()
        source = paths[name]
        if source.is_symlink():
            link = source.readlink()
            if link.is_absolute():
                source = tree / link.relative_to(old_prefix.decode())
                paths[name] = source
        dynamic = subprocess.check_output([sys.argv[2], "-d", str(source)], text=True)
        for dependency in re.findall(r"\(NEEDED\).*?\[([^]]+)\]", dynamic):
            if dependency not in system and dependency not in paths:
                paths[dependency] = tree / "lib" / dependency
                pending.append(dependency)

    native = output / "jniLibs/arm64-v8a"
    native.mkdir(parents=True, exist_ok=True)
    assert len({renamed(name) for name in paths}) == len(paths), "Library name collision"
    for name, source in paths.items():
        data = source.read_bytes()
        for shell in (b"/bin/sh", b"/bin/bash"):
            old = old_prefix + shell
            new = b"/system/bin/sh"
            data = data.replace(old + b"\0", new.ljust(len(old) + 1, b"\0"))
        data = data.replace(old_prefix, prefix)
        for library in paths.keys() - {"Xvfb", "xkbcomp"}:
            old = library.encode()
            new = renamed(library).encode()
            assert len(new) <= len(old)
            data = data.replace(old + b"\0", new.ljust(len(old) + 1, b"\0"))
        target = native / renamed(name)
        target.write_bytes(data)
        target.chmod(0o755)

    assets = output / "assets"
    assets.mkdir(parents=True, exist_ok=True)
    with (assets / "wine-display-links.tsv").open("w", encoding="utf-8") as table:
        for alias, name in sorted(wine_aliases.items()):
            table.write(f"lib/wine/aarch64-unix/{alias}\t{renamed(name)}\n")
    font = Path(work) / "usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"
    shutil.copy2(font, assets / "wine-display-font.ttf")

    with zipfile.ZipFile(assets / "display-data.zip", "w", zipfile.ZIP_DEFLATED) as bundle:
        xkb = tree / "share/X11/xkb"
        source = tree / xkb.readlink().relative_to(old_prefix.decode()) if xkb.is_symlink() else xkb
        for rule in sorted(source.rglob("*")):
            if rule.is_file():
                bundle.write(rule, "share/X11/xkb/" + str(rule.relative_to(source)))
        bundle.writestr("share/X11/xkb/compiled/", "")
        bundle.write(tree / "lib/xorg/protocol.txt", "lib/xorg/protocol.txt")

    notices = assets / "notices"
    notices.mkdir(exist_ok=True)
    shutil.copy2(directory / "packages.txt", notices / "display-packages.txt")
    shutil.copy2(directory / "notices.txt", notices / "display.txt")
    shutil.copy2(directory / "Xorg-COPYING.txt", notices / "display-xorg-server-COPYING.txt")
    shutil.copy2(directory / "FreeType-FTL.txt", notices / "display-freetype-FTL.txt")
    dejavu_notice = Path(work) / "usr/share/doc/fonts-dejavu-core/copyright"
    shutil.copy2(dejavu_notice, notices / "display-fonts-dejavu-core-copyright.txt")
    for name, _, _ in packages:
        documentation = tree / "share/doc" / name
        for source in sorted(documentation.glob("*")):
            if source.name.startswith(("copyright", "COPYING", "LICENSE")) and source.is_file():
                shutil.copy2(source, notices / f"display-{name}-{source.name}")
