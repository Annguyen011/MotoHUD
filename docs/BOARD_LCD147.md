# LCD147 hardware adapter

Verified against previous MotoHUD commit e5ef7315604c1ab3dada8a18273ba26dc36f08b4
files firmware/src/display/LGFX_LCD147.h and display_panel.cpp; this verifies
pin configuration, not the behavior of the new Rust driver.

| Signal | GPIO / parameters |
| --- | --- |
| LCD SCLK | 38, SPI2 mode 3, 32 MHz initial (old 40 MHz) |
| LCD MOSI | 39 |
| LCD CS | 21 |
| LCD DC | 45 |
| LCD Reset | 40 |
| Backlight | 46, active high, 12 kHz PWM |
| LCD GRAM | 240×320, visible 172×320, col offset 34 |
| Pixel order | RGB565, RGB, normal inversion |
| Portrait | vertical mirror (old LovyanGFX rotation 4) |
| TP SDA/SCL | 42/41, I2C 400 kHz |
| TP reset | 47, low 200 ms then high 300 ms |
| TP INT | 48 (polled, not used by new driver) |
| TP address | 0x63, register 0x01, 14-byte report |
| TF / SDMMC | Slot 1, CLK=16, CMD=15, D0=17, D1=18, D2=13, D3=14 (4-bit → 1-bit fallback, FAT32, never auto-formats) |

The new `main.rs` uses mipidsi ST7789; JD9853-specific panel initialization
and exact orientation/colors still require hardware verification. If screen
is dark verify SPI pins, offset and panel init first; do not repeatedly flash
unrelated builds. Touch mapping uses a calculated fallback, not the old
stored landscape calibration; verify direction and tap on the bench.

NVS 0x9000/0x6000 and PHY 0xf000/0x1000 match old table; new OTA slots
are 4 MiB. Old factory app layout is replaced. Do not use a full merged
image to preserve NVS, because it can include bytes in the NVS region.
No erase-all/NVS erase command is part of the normal path. Back up separately
if local NVS contents matter; new app/bootloader/OTA layout changes stored
firmware and is not compatible with the old firmware's OTA.
