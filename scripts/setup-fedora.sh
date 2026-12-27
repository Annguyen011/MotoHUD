#!/usr/bin/env bash
# Explicit user action: install Fedora packages and Rust ESP toolchain, no flash.
set -euo pipefail
sudo dnf install -y gcc gcc-c++ make cmake ninja-build clang clang-devel \
    openssl-devel systemd-devel pkgconf-pkg-config python3 python3-pillow dejavu-sans-fonts \
    fontconfig curl unzip zip git
export PATH="$HOME/.cargo/bin:$PATH"
if ! command -v rustup >/dev/null 2>&1; then
    tmp=$(mktemp)
    trap 'rm -f -- "$tmp"' EXIT
    curl --proto '=https' --tlsv1.2 -fsSL https://sh.rustup.rs -o "$tmp"
    sh "$tmp" -y --profile minimal --default-toolchain stable
fi
rustup toolchain install stable
for tool in espup ldproxy espflash; do
    if ! command -v "$tool" >/dev/null 2>&1; then
        cargo +stable install "$tool" --locked
    fi
done
if ! rustup toolchain list | grep -q '^esp[[:space:]]' || [[ ! -f "$HOME/export-esp.sh" ]]; then
    espup install --targets esp32s3
fi
echo "Toolchain ready. Use bash scripts/dev.sh esp-build and android-build."
