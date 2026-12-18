"""Check a running BNL Gamescope session on a debug Thor via adb."""
import base64
import re
import struct
import subprocess
import sys


def main(package):
    if not re.fullmatch(r"[a-zA-Z0-9_.]+", package):
        sys.exit("Expected an Android package name")

    def run(*args, packet=None):
        return subprocess.check_output(
            ["adb", "shell", "-T", "run-as", package, *args], input=packet, timeout=8
        )

    # Stale session directories can survive an interrupted launch.
    processes = run("ps", "-A", "-o", "PID,ARGS").decode()
    pattern = (r"^\s*(\d+)\s+libbnl_ld\.so .*? /data/data/" + re.escape(package)
               + r"/(buran-fs/tmp/bnl-gamescope-\d+)/Xwayland :(\d+) ")
    matches = re.findall(pattern, processes, re.MULTILINE)
    if len(matches) != 1:
        sys.exit("Expected one active BNL Xwayland. Start a game first.")
    pid, directory, display = matches[0]
    log = run("cat", "files/buran/gamescope-native.txt").lower()
    if b"disabling glamor" in log or b"failed to initialize glamor" in log:
        sys.exit("Xwayland disabled glamor")
    if b"/libvulkan_freedreno.so" not in run("cat", f"/proc/{pid}/maps"):
        sys.exit("Turnip is missing from the Xwayland process")

    # GamescopeX11 writes one FamilyWild record with a 16-byte cookie.
    auth = base64.b64decode(run("base64", directory + "/Xauthority"))
    if not auth.endswith(b"MIT-MAGIC-COOKIE-1\x00\x10" + auth[-16:]):
        sys.exit("Unexpected Xauthority record")
    setup = struct.pack("<BBHHHHH", 108, 0, 11, 0, 18, 16, 0)
    setup += b"MIT-MAGIC-COOKIE-1\x00\x00" + auth[-16:]
    query = struct.pack("<BBHHH", 98, 0, 3, 4, 0) + b"DRI3"
    # Keep binary replies out of the host shell's newline translation.
    command = f"'nc -q 1 -U buran-fs/tmp/.X11-unix/X{display} | base64'"
    reply = base64.b64decode(run("sh", "-c", command, packet=setup + query))
    if len(reply) < 8 or reply[0] != 1:
        sys.exit("X11 setup failed")
    offset = 8 + 4 * int.from_bytes(reply[6:8], "little")
    result = reply[offset:offset + 32]
    if len(result) != 32 or result[0] != 1 or result[8] != 1:
        sys.exit("Xwayland did not advertise DRI3")
    print(f"Xwayland :{display} pid={pid} has Turnip and DRI3, no glamor fallback")


if __name__ == "__main__":
    main(sys.argv[1] if len(sys.argv) > 1 else "app.gameplay.debug")
