#!/usr/bin/env bash
set -uo pipefail
pw() { printf '%s\n' '1234'; }
R=/opt/arm64s

pw | sudo -S -p '' chroot "$R" bash -c '
    export DEBIAN_FRONTEND=noninteractive
    apt-get install -y --no-install-recommends glslang-tools python3
' >/tmp/glslang.log 2>&1
echo "glslang install status=$?"
tail -3 /tmp/glslang.log

pw | sudo -S -p '' chroot "$R" bash -c '
    cd /root/gs/gamescope || exit 1
    rm -rf build
    meson setup build --buildtype=debugoptimized -Dwerror=false \
        -Denable_openvr_support=false -Denable_tests=false -Denable_gamescope_wsi_layer=false > /root/setup.log 2>&1
    echo "setup status=$?"
    tail -6 /root/setup.log
'
