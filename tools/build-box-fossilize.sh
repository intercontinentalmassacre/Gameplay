#!/usr/bin/env bash
# Build the Linux ARM64 variant for the Box64 game's glibc Vulkan loader.
set -euo pipefail

repo=$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)
work=${FOSSILIZE_BOX_BUILD_DIR:-"$repo/build/box-fossilize"}
destination=${1:-"$repo/buran/prebuilt/box-fossilize/assets/box-fossilize"}
ref=556da9ff7d7616704dda515756219ab1dab693ec
mkdir -p "$work"
if [[ ! -d "$work/src/.git" ]]; then
    git clone https://github.com/ValveSoftware/Fossilize.git "$work/src"
fi
git -C "$work/src" checkout --detach "$ref"
git -C "$work/src" submodule update --init --recursive

cmake -S "$work/src" -B "$work/glibc-arm64" -G Ninja \
    -DCMAKE_SYSTEM_NAME=Linux -DCMAKE_SYSTEM_PROCESSOR=aarch64 \
    -DCMAKE_C_COMPILER="${FOSSILIZE_BOX_CC:-aarch64-linux-gnu-gcc}" \
    -DCMAKE_CXX_COMPILER="${FOSSILIZE_BOX_CXX:-aarch64-linux-gnu-g++}" \
    -DCMAKE_BUILD_TYPE=Release -DFOSSILIZE_TESTS=OFF \
    -DFOSSILIZE_REPLAYER_SPIRV_VAL=OFF \
    -DCMAKE_SHARED_LINKER_FLAGS="-Wl,-z,max-page-size=16384" \
    -DCMAKE_EXE_LINKER_FLAGS="-Wl,-z,max-page-size=16384"
cmake --build "$work/glibc-arm64" --target VkLayer_fossilize fossilize-replay
mkdir -p "$destination"
install -m 0644 "$work/glibc-arm64/layer/libVkLayer_fossilize.so" "$destination/"
install -m 0644 "$work/glibc-arm64/layer/VkLayer_fossilize.json" "$destination/"
install -m 0755 "$work/glibc-arm64/cli/fossilize-replay" "$destination/"
"${FOSSILIZE_BOX_STRIP:-aarch64-linux-gnu-strip}" --strip-unneeded "$destination/fossilize-replay"
install -m 0644 "$work/src/LICENSE" "$destination/"
