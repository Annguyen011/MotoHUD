#!/usr/bin/env bash
# Serve the MotoHUD Web Flasher locally on http://localhost:8080 with local .bin files (zero CORS).
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/.." && pwd)
PORT="${1:-8080}"
REL_DIR="${WAYDIAL_ESP_BUILD:-$HOME/.cache/waydial-esp-build}/.build/rust-target/xtensa-esp32s3-espidf/release"

TMP_STAGE=$(mktemp -d)
trap 'rm -rf -- "$TMP_STAGE"' EXIT
cp -r "$ROOT/docs/"* "$TMP_STAGE/"

if [[ -f "$REL_DIR/bootloader.bin" && -f "$REL_DIR/partition-table.bin" && -f "$REL_DIR/waydial-firmware" ]]; then
  mkdir -p "$TMP_STAGE/local-bin"
  cp "$REL_DIR/bootloader.bin" "$TMP_STAGE/local-bin/bootloader.bin"
  cp "$REL_DIR/partition-table.bin" "$TMP_STAGE/local-bin/partition-table.bin"
  if command -v espflash >/dev/null 2>&1 || [[ -x "$HOME/.cargo/bin/espflash" ]]; then
    ESPFLASH=$(command -v espflash || echo "$HOME/.cargo/bin/espflash")
    "$ESPFLASH" save-image --chip esp32s3 --flash-size 16mb --flash-mode dio --flash-freq 80mhz \
      "$REL_DIR/waydial-firmware" "$TMP_STAGE/local-bin/WayDialBLE.app.bin" >/dev/null
    cat > "$TMP_STAGE/manifest-local.json" <<'EOF'
{
  "name": "MotoHUD ESP32-S3 LCD147 (Local Build)",
  "version": "0.18.0-motohud",
  "new_install_prompt_erase": false,
  "builds": [
    {
      "chipFamily": "ESP32-S3",
      "parts": [
        { "path": "local-bin/bootloader.bin", "offset": 0 },
        { "path": "local-bin/partition-table.bin", "offset": 32768 },
        { "path": "local-bin/WayDialBLE.app.bin", "offset": 65536 }
      ]
    }
  ]
}
EOF
    echo "Loaded local firmware binaries into http://localhost:${PORT}/manifest-local.json"
  fi
fi

echo "Serving MotoHUD Web Flasher at http://localhost:${PORT} (Ctrl+C to stop)"
cd "$TMP_STAGE"
exec python3 -m http.server "$PORT" --bind 127.0.0.1
