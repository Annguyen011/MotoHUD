#!/usr/bin/env bash
set -euo pipefail

firmware_dir=$(cd "$(dirname "$0")" && pwd)
local_tools="$firmware_dir/.build/rust-tools"
python3 "$firmware_dir/../scripts/prepare_local.py" --firmware
export PATH="$HOME/.cargo/bin:$local_tools/bin:$local_tools:$PATH"

esp_env=${WAYDIAL_ESP_ENV:-"$HOME/export-esp.sh"}
if [[ -f "$local_tools/export-esp.sh" && -z "${WAYDIAL_ESP_ENV:-}" ]]; then
    esp_env="$local_tools/export-esp.sh"
fi
if [[ -f "$esp_env" ]]; then
    source "$esp_env"
fi

for tool in cargo ldproxy espflash python3 openssl; do
    if ! command -v "$tool" >/dev/null; then
        printf 'Missing %s. See firmware/README.md for toolchain setup.\n' "$tool" >&2
        exit 1
    fi
done

signing_key=${WAYDIAL_OTA_SIGNING_KEY:-"$firmware_dir/.ota/ota-signing.pem"}
if [[ ! -s "$signing_key" ]]; then
    if [[ -n "${WAYDIAL_OTA_SIGNING_KEY:-}" ]]; then
        printf '%s\n' 'The OTA signing key was not found.' >&2
        exit 1
    fi
    mkdir -p "$firmware_dir/.ota"
    (umask 077; openssl ecparam -name prime256v1 -genkey -noout -out "$signing_key")
fi
signing_key="$(cd "$(dirname "$signing_key")" && pwd)/$(basename "$signing_key")"

# ESP-IDF and its compiler tools require a build path without spaces.
# Prefer persistent NVMe cache under ~/.cache (reusing existing ESP-IDF installs
# and avoiding small RAM-backed /tmp tmpfs exhaustion).
workspace_id=$(printf '%s' "$firmware_dir" | cksum | awk '{print $1}')
default_cache="${TMPDIR:-/tmp}/waydial-esp-$UID-$workspace_id"
if [[ -n "${HOME:-}" && "$HOME" != *[[:space:]]* ]]; then
    if [[ -d "$HOME/.cache/waydial-esp-build" ]]; then
        default_cache="$HOME/.cache/waydial-esp-build"
    else
        default_cache="$HOME/.cache/waydial-esp-$UID-$workspace_id"
    fi
fi
cache=${WAYDIAL_RUST_BUILD_DIR:-"$default_cache"}
mkdir -p "$cache" "$firmware_dir/.build"
rm -f "$firmware_dir/.build/last-elf"
cache=$(cd "$cache" && pwd -P)
if [[ "$cache" == *[[:space:]]* ]]; then
    printf 'Choose a path without spaces for WAYDIAL_RUST_BUILD_DIR.\n' >&2
    exit 1
fi
cp -pR "$firmware_dir/"{.cargo,src,assets} "$cache/"
cp -p "$firmware_dir/"{Cargo.toml,Cargo.lock,build.rs,sdkconfig.defaults} "$cache/"
openssl ec -in "$signing_key" -pubout -outform DER -conv_form uncompressed -out "$cache/ota-public.der" 2>/dev/null

(
    cd "$cache"
    export WAYDIAL_OTA_PUBLIC_KEY="$cache/ota-public.der"
    cargo +esp build --release --locked
    espflash save-image --skip-update-check --chip esp32s3 --flash-size 16mb --flash-mode dio --flash-freq 80mhz \
        --partition-table "$firmware_dir/partitions.csv" --target-app-partition app0 \
        .build/rust-target/xtensa-esp32s3-espidf/release/waydial-firmware "$firmware_dir/WayDialBLE.app.bin"
    # Normal USB upload uses separate segments (espflash flash) rather than
    # a merged image that may overwrite the existing NVS region.
)
python3 "$firmware_dir/pack-ble-update.py" --key "$signing_key"
printf '%s\n' "$cache/.build/rust-target/xtensa-esp32s3-espidf/release/waydial-firmware" > "$firmware_dir/.build/last-elf.tmp"
mv "$firmware_dir/.build/last-elf.tmp" "$firmware_dir/.build/last-elf"
