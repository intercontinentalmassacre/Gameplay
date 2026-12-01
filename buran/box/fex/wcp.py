#!/usr/bin/env python3
"""Inspect or unpack Winlator Component Packages without applying their profiles."""

import argparse
from contextlib import contextmanager
import json
import lzma
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
import tarfile
import tempfile


PROFILE = ("profile.json",)
PROFILE_LIMIT = 1024 * 1024
TARGET_VARIABLE = re.compile(r"\${[a-zA-Z_][a-zA-Z_0-9]*}")


@contextmanager
def tar_stream(package):
    with package.open("rb") as source:
        magic = source.read(6)
        source.seek(0)
        if magic.startswith(b"\xfd7zXZ\0"):
            with lzma.LZMAFile(source) as stream:
                yield stream
        elif magic.startswith(b"\x28\xb5\x2f\xfd"):
            # Python 3.14 introduced a standard-library Zstandard reader.
            try:
                from compression.zstd import ZstdError, ZstdFile
            except ImportError:
                zstd = shutil.which("zstd")
                if zstd is None:
                    raise ValueError("tar.zst requires Python 3.14+ or the zstd executable")
                with subprocess.Popen([zstd, "-dc"], stdin=source, stdout=subprocess.PIPE) as process:
                    try:
                        yield process.stdout
                        if process.wait() != 0:
                            raise ValueError("invalid Zstandard stream")
                    finally:
                        if process.poll() is None:
                            process.kill()
            else:
                try:
                    with ZstdFile(source) as stream:
                        yield stream
                except ZstdError as error:
                    raise ValueError("invalid Zstandard stream") from error
        else:
            raise ValueError("expected an XZ or Zstandard compressed tar archive")


def path_parts(name, *, link=False):
    if not isinstance(name, str) or not name or name.startswith("/"):
        raise ValueError(f"invalid archive path {name!r}")
    if any(char in name for char in ("\\", ":", "\0", "\r", "\n")):
        raise ValueError(f"invalid archive path {name!r}")
    parts = tuple(part for part in name.split("/") if part not in ("", "."))
    if not link and ".." in parts:
        raise ValueError(f"archive path escapes its root: {name!r}")
    return parts


def link_destination(path, name, *, directories, symlink):
    parent = path[:-1] if symlink else ()
    parts = path_parts(name, link=symlink)
    for index, part in enumerate(parts):
        if part == "..":
            if not parent:
                raise ValueError(f"link escapes archive root: {'/'.join(path)} -> {name}")
            parent = parent[:-1]
        else:
            parent += (part,)
        if index < len(parts) - 1 and parent not in directories:
            raise ValueError(f"link traverses a non-directory: {'/'.join(path)} -> {name}")
    return parent


def validate_members(members):
    directories = {()}
    for path, member in members.items():
        if member.isdir():
            directories.add(path)
        directories.update(path[:depth] for depth in range(1, len(path)))
    for path in directories:
        if path in members and not members[path].isdir():
            raise ValueError(f"non-directory used as a parent: {'/'.join(path)}")

    links = {}
    for path, member in members.items():
        if member.issym() or member.islnk():
            target = link_destination(
                path, member.linkname, directories=directories, symlink=member.issym()
            )
            if member.islnk():
                if target not in members or not members[target].isreg():
                    raise ValueError(f"hard link must target a regular file: {'/'.join(path)}")
            elif target not in members and target not in directories:
                raise ValueError(f"unresolved symbolic link: {'/'.join(path)}")
            links[path] = target

    for path in links:
        visited = set()
        while path in links:
            if path in visited:
                raise ValueError(f"cyclic symbolic link: {'/'.join(path)}")
            visited.add(path)
            path = links[path]
    return directories, links


def validate_profile(raw, members, directories, expected_type):
    if raw is None:
        raise ValueError("archive has no root profile.json")
    profile = json.loads(raw)
    if not isinstance(profile, dict):
        raise ValueError("profile.json must be an object")
    component_type = profile.get("type")
    for field in ("type", "versionName"):
        if not isinstance(profile.get(field), str) or not profile[field].strip():
            raise ValueError(f"profile requires a non-empty {field}")
    if expected_type and component_type.casefold() != expected_type.casefold():
        raise ValueError(f"expected type {expected_type}, got {component_type}")
    version_code = profile.get("versionCode")
    if not (
        type(version_code) is int and version_code >= 0
        or isinstance(version_code, str) and version_code.isascii() and version_code.isdecimal()
    ):
        raise ValueError("profile requires a non-negative versionCode")

    files = profile.get("files")
    if not isinstance(files, list):
        raise ValueError("profile requires a files array")
    for entry in files:
        if not isinstance(entry, dict):
            raise ValueError("profile file entry must be an object")
        source = path_parts(entry.get("source"))
        if source not in members or not (members[source].isreg() or members[source].islnk()):
            raise ValueError(f"missing regular component file: {entry.get('source')!r}")
        target = path_parts(entry.get("target"))
        if len(target) < 2 or not TARGET_VARIABLE.fullmatch(target[0]):
            raise ValueError(f"invalid component target: {entry.get('target')!r}")

    wine = profile.get("wine")
    if wine is not None or component_type.casefold() in ("wine", "proton"):
        if not isinstance(wine, dict):
            raise ValueError("Wine/Proton profile requires a wine object")
        for field in ("binPath", "libPath"):
            path = path_parts(wine.get(field))
            if not path or path not in directories:
                raise ValueError(f"missing Wine directory: {wine.get(field)!r}")
        prefix = path_parts(wine.get("prefixPack"))
        if prefix not in members or not members[prefix].isreg():
            raise ValueError(f"missing Wine prefix pack: {wine.get('prefixPack')!r}")


def apply_metadata(path, member):
    path.chmod(member.mode & 0o777)
    os.utime(path, (member.mtime, member.mtime))


def read_package(package, expected_type=None, output=None):
    members = {}
    profile = None
    with tar_stream(package) as stream:
        with tarfile.open(fileobj=stream, mode="r|") as archive:
            for member in archive:
                path = path_parts(member.name)
                if not path and not member.isdir():
                    raise ValueError("archive root must be a directory")
                if path in members:
                    raise ValueError(f"duplicate archive member: {member.name}")
                if member.issparse() or not (
                    member.isreg() or member.isdir() or member.issym() or member.islnk()
                ):
                    raise ValueError(f"unsupported archive member: {member.name}")
                members[path] = member
                if path == PROFILE:
                    if not member.isreg() or not 0 < member.size <= PROFILE_LIMIT:
                        raise ValueError("invalid profile.json member")
                    profile = archive.extractfile(member).read()
                    if output is not None:
                        (output / PROFILE[0]).write_bytes(profile)
                elif output is not None and member.isreg():
                    destination = output.joinpath(*path)
                    destination.parent.mkdir(parents=True, exist_ok=True)
                    with archive.extractfile(member) as source, destination.open("xb") as target:
                        shutil.copyfileobj(source, target)
        # Read through the compression trailer to verify the full stream.
        while stream.read(256 * 1024):
            pass

    directories, links = validate_members(members)
    validate_profile(profile, members, directories, expected_type)
    if output is not None:
        for path in sorted(directories, key=len):
            output.joinpath(*path).mkdir(exist_ok=True)
        for path, target in links.items():
            member = members[path]
            destination = output.joinpath(*path)
            if member.issym():
                destination.symlink_to(member.linkname)
            else:
                destination.hardlink_to(output.joinpath(*target))
        for path, member in sorted(members.items(), key=lambda entry: -len(entry[0])):
            if member.isreg() or member.isdir():
                apply_metadata(output.joinpath(*path), member)
    return profile


def extract_package(package, destination, expected_type):
    if os.path.lexists(destination):
        raise ValueError(f"destination already exists: {destination}")
    with tempfile.TemporaryDirectory(prefix=".wcp-", dir=destination.parent) as work:
        staging = Path(work) / "package"
        staging.mkdir()
        read_package(package, expected_type, staging)
        if os.path.lexists(destination):
            raise ValueError(f"destination already exists: {destination}")
        staging.rename(destination)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    inspect = commands.add_parser("inspect", help="verify archive and print its profile.json")
    extract = commands.add_parser("extract", help="verify and unpack archive into a new directory")
    for command in (inspect, extract):
        command.add_argument("package", type=Path)
        command.add_argument("--type", help="require this component type")
    extract.add_argument("destination", type=Path)
    args = parser.parse_args()
    try:
        if args.command == "inspect":
            profile = read_package(args.package, args.type)
            sys.stdout.buffer.write(profile if profile.endswith(b"\n") else profile + b"\n")
        else:
            extract_package(args.package, args.destination, args.type)
    except (OSError, EOFError, lzma.LZMAError, tarfile.TarError, ValueError) as error:
        parser.exit(1, f"wcp: {error}\n")


if __name__ == "__main__":
    main()
