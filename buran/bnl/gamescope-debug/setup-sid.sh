#!/usr/bin/env bash
set -euo pipefail
export DEBIAN_FRONTEND=noninteractive
pw() { printf '%s\n' '1234'; }
R=/opt/arm64s

pw | sudo -S -p '' rm -rf "$R"
pw | sudo -S -p '' debootstrap --arch=arm64 --foreign sid "$R" http://deb.debian.org/debian
pw | sudo -S -p '' chroot "$R" /debootstrap/debootstrap --second-stage
pw | sudo -S -p '' chroot "$R" bash -c '
    export DEBIAN_FRONTEND=noninteractive
    apt-get update
    apt-get install -y --no-install-recommends build-essential meson ninja-build pkg-config git ca-certificates \
        libwayland-dev wayland-protocols libxkbcommon-dev libxkbcommon-x11-dev \
        libdrm-dev libdisplay-info-dev libliftoff-dev libpixman-1-dev libgbm-dev \
        libegl-dev libgl-dev libvulkan-dev libepoxy-dev libglm-dev libstb-dev \
        libpipewire-0.3-dev libdecor-0-dev libinput-dev libseat-dev libei-dev \
        libx11-dev libx11-xcb-dev libxcb1-dev libxcb-composite0-dev libxcb-damage0-dev \
        libxcb-res0-dev libxcb-randr0-dev libxcb-shm0-dev libxcb-xfixes0-dev \
        libxcb-sync-dev libxcb-util-dev libxcb-icccm4-dev libxext-dev libxrender-dev \
        libxres-dev libxcvt-dev libxmu-dev libxtst-dev libxfixes-dev libxi-dev \
        libxdamage-dev libxcomposite-dev libxrandr-dev libxcursor-dev libxkbfile-dev \
        libcap-dev libsdl2-dev libavif-dev libluajit-5.1-dev libudev-dev hwdata \
        libwayland-bin libxss-dev libxkbcommon-dev
'
pw | sudo -S -p '' chroot "$R" pkg-config --modversion wayland-server
echo "== sid done =="
