#!/usr/bin/env bash
set -uo pipefail
pw() { printf '%s\n' '1234'; }
R=/opt/arm64s
SHA=696b14cd6006ae9ca174e6164450619ace043283

pw | sudo -S -p '' chroot "$R" bash -c "
    set -e
    cd /root/gs/gamescope/src
    rm -rf reshade
    git clone --quiet https://github.com/Joshua-Ashton/reshade reshade
    cd reshade
    git fetch --quiet origin $SHA
    git checkout --quiet FETCH_HEAD
    git submodule update --init --recursive --quiet || true
    echo 'reshade at' \$(git rev-parse --short HEAD)
"

pw | sudo -S -p '' chroot "$R" bash -c '
    cd /root/gs/gamescope || exit 1
    ninja -C build -j4 > /root/build3.log 2>&1
    echo "build status=$?"
    tail -14 /root/build3.log
    ls -l build/src/gamescope 2>&1 | tail -2
'
