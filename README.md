<p align="center">
  <img src="docs/assets/motohud_hero.png" alt="MotoHUD Banner" width="100%"/>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Hardware-ESP32--S3%20LCD%201.47%22-0F766E?style=for-the-badge" alt="ESP32-S3 LCD147"/>
  <img src="https://img.shields.io/badge/Firmware-Rust%20%2B%20ESP--IDF%20v5.5.3-DEA584?style=for-the-badge&logo=rust&logoColor=000" alt="Rust ESP-IDF"/>
  <img src="https://img.shields.io/badge/Android-Java%208%20(API%2026--34)-3DDC84?style=for-the-badge&logo=android&logoColor=000" alt="Android Java"/>
  <img src="https://img.shields.io/badge/Radio-BLE%205.0%20NimBLE%20Pure-1D4ED8?style=for-the-badge&logo=bluetooth&logoColor=fff" alt="BLE 5.0"/>
  <img src="https://img.shields.io/badge/License-MIT-059669?style=for-the-badge" alt="MIT License"/>
</p>

# MotoHUD — Hệ thống hiển thị dẫn đường xe máy thông minh (ESP32-S3 & Android qua BLE)

> ⚡ **Web Flasher (nạp trực tiếp trên Chrome/Edge)**: [`docs/index.html`](docs/index.html) (GitHub Pages: `https://annguyen011.github.io/MotoHUD/` hoặc chạy cục bộ bằng `bash scripts/web-flasher.sh`) · 📦 **Tải APK & Firmware `.bin`**: [Release `v0.18.0-motohud`](https://github.com/Annguyen011/MotoHUD/releases/tag/v0.18.0-motohud)

**MotoHUD** là hệ thống hiển thị dẫn đường phụ (Head-Up Display) hai nút dành cho xe máy, kết nối giữa **ứng dụng Android chạy nền độc lập** (`vn.waydial.app`, Java 8, API 26–34) và bo mạch nhúng **Waveshare ESP32-S3-Touch-LCD-1.47** (Rust + ESP-IDF v5.5.3 + Apache NimBLE 5.0 thuần, **không bật Wi-Fi AP**).

Điện thoại được cất an toàn trong túi áo hoặc cốp xe để xử lý GPS/GNSS, định tuyến xe máy, tải bản đồ vector và đọc giọng nói tiếng Việt (TTS), trong khi màn hình phụ `172×320` gắn ghi-đông hiển thị trực quan bản đồ 3D phối cảnh, hướng rẽ, giới hạn tốc độ, cảnh báo và lưu hộp đen hành trình trên thẻ nhớ MicroSD.

> **Ghi công & bản quyền**: Dự án được port và mở rộng từ [WayDial](https://github.com/trungtranchplay/waydial-source/tree/d9211cacb11d8e0f59bf99541e8723a627fef786) (commit `d9211cacb11d8e0f59bf99541e8723a627fef786`, giấy phép [MIT](LICENSE), tác giả `trungtranchplay`). Toàn bộ giao thức UUID WayDial/HLP, cơ chế ghép đôi MITM 6 số và xác thực chữ ký OTA ECDSA P-256 đều được bảo toàn. Xem chi tiết điều khoản dữ liệu mở tại [GHI-CONG.md](GHI-CONG.md).

---

## Giao diện hiển thị thực tế 172×320 px (Direct Firmware Renders)

Năm khung hình dưới đây được kết xuất trực tiếp từ bộ dựng hình Rust `RGB565` (`portrait.rs` / `views.rs`) qua biến môi trường kiểm thử `WAYDIAL_PREVIEW`:

<p align="center">
  <img src="_report/academic_review/03_so_do_va_hinh_anh/png/fig3_1_firmware_renders.png" alt="Giao diện thực tế 172x320 từ firmware Rust LCD147" width="92%"/>
</p>

---

## Điểm nổi bật kỹ thuật

| Phân hệ | Tính năng cốt lõi |
|---|---|
| **Android MotoHUD** (`32` lớp Java · `13.092` LOC) | Tìm kiếm địa điểm tiếng Việt (Photon + dự phòng Nominatim, bộ đệm LRU 64); định tuyến xe máy **Valhalla** (tránh cao tốc/thu phí) kèm đua tuyến dự phòng **OSRM / OSM DE**; `NavigationService` chạy nền (`PARTIAL_WAKE_LOCK`, nhịp `250 ms`); bám tuyến theo hướng lái & tự tái định tuyến sau 3 mẫu lệch; bản đồ OLED 4 luồng (đệm 256 tile OpenFreeMap MVT); giọng nói tiếng Việt (TTS); Google **Conscrypt 2.10.0** + ghim 6 chứng chỉ gốc Mozilla; Phòng Demo & chế độ lái thử `SimDrive` (cờ `DEMO`). |
| **Firmware Rust ESP32-S3** (`20` tệp · `11.561` LOC) | Dựng hình gốc `172×320` RGB565 trên **SPI2 Mode 3 @ 40 MHz** với luồng `lcd-dma` tách riêng (`16 KB` DMA tĩnh, `dirty_rows`, điều nhịp `12/16/24 ms`); 3 chế độ lái + 3 tiện ích + **6 chủ đề OLED Pro** + 4 mặt đồng hồ; cảm ứng điện dung **AXS5106L** (I2C 400 kHz, Khóa mưa Rain Lock, vuốt 4 hướng); **Chế độ Ngủ phần cứng** (`BL=0` + `DISPOFF/SLPIN`) và đánh thức tức thì **DoubleTapWake** (`40–650 ms`, `≤ 76 px`); bảo vệ quá nhiệt `ThermalGuard` & bấm giờ `DragTimer 0–60 km/h`. |
| **BLE 5.0 & Bảo mật** | Ngăn xếp **Apache NimBLE 5.0** thuần (tắt Bluedroid & Wi-Fi AP); ghép đôi **MITM + Passkey 6 số + Bonding NVS** (≤ 8 máy); xử lý dứt điểm lỗi ngắt 25–35 s do `Service Changed`; thương lượng `ATT MTU 517`, chủ động kẹp ảnh SD ở `244 B` (1 PDU DLE, giãn nhịp `12 ms`); cập nhật **OTA ký số ECDSA P-256 + SHA-256** với 2 khe `4 MiB` tự rollback. |
| **Hộp đen MicroSD FAT32** | Gắn kết trực tiếp qua `sys::esp_vfs_fat_sdmmc_mount()` (khắc phục lỗi `drive_path_from(0)` của `esp-idf-svc 0.54.2`), tự hạ cấp `4-bit 20/10 MHz → 1-bit 20/10 MHz`, **tuyệt đối không tự format thẻ** (`format_if_mount_failed = false`); ghi `stats.json` nguyên tử (`stats.tmp + fsync`), nhật ký chuyến `trips/trip_XXXX.csv`, chụp ảnh `BMP 172×320` và bộ nén **`zlib` stack thấp `< 1 KB`** (RFC 1950/1951) truyền ảnh về điện thoại qua BLE. |

---

## Kiến trúc hệ thống & Phần cứng

### 1. Sơ đồ khối tổng thể & Ngăn xếp công nghệ 4 tầng
<p align="center">
  <img src="_report/academic_review/03_so_do_va_hinh_anh/png/fig3_1_block_diagram.png" alt="Sơ đồ khối tổng thể MotoHUD" width="92%"/>
</p>
<p align="center">
  <img src="_report/academic_review/03_so_do_va_hinh_anh/png/fig1_1_tech_stack.png" alt="Kiến trúc ngăn xếp công nghệ MotoHUD" width="92%"/>
</p>

### 2. Ánh xạ phần cứng Waveshare ESP32-S3-Touch-LCD-1.47
<p align="center">
  <img src="_report/academic_review/03_so_do_va_hinh_anh/png/fig3_2_hardware_arch.png" alt="Sơ đồ phần cứng và ánh xạ GPIO LCD147" width="92%"/>
</p>

| Phân hệ ngoại vi | Bus / Tốc độ | Chân GPIO | Ghi chú mã nguồn (`main.rs` / `sdcard.rs`) |
|---|---|---|---|
| Màn hình IPS 1.47" JD9853 | SPI2 Mode 3 · **40 MHz** | SCLK `38`, MOSI `39`, CS `21`, DC `45`, RST `40` | GRAM `240×320`, cửa sổ `172×320`, `X-offset = 34`, DMA `16 KB` |
| Đèn nền LCD | LEDC Timer0 PWM · **12 kHz** | BL `46` | Fade mượt `~200 ms`, tắt `0` khi vào chế độ Ngủ |
| Cảm ứng AXS5106L (`0x63`) | I2C0 Fast · **400 kHz** | SDA `42`, SCL `41`, RST `47`, INT `48` | Đọc thanh ghi `0x01` (14 B), tự đổi Split/Repeated-START khi NACK |
| Khe thẻ nhớ MicroSD | SDMMC Slot 1 (4-bit → 1-bit) | CLK `16`, CMD `15`, D0–D3 `17/18/13/14` | FAT32 ≤ 128 GB, POSIX VFS + DMA nội `4 KB`, không tự format |
| USB gỡ lỗi & nạp | USB-Serial-JTAG | D- `19`, D+ `20` | Cổng `/dev/ttyACM0`, không cần chip cầu UART rời |

---

## Giao thức BLE GATT & Lưu đồ hoạt động Firmware

### Cấu trúc gói tin `NavPacket` (Little-Endian)
<p align="center">
  <img src="_report/academic_review/03_so_do_va_hinh_anh/png/fig3_9_packet_format.png" alt="Cấu trúc gói tin NavPacket theo từng byte" width="92%"/>
</p>

### Lưu đồ vòng lặp chính (`main.rs`) & luồng `sd-worker` (`sdcard.rs`)
<p align="center">
  <img src="_report/academic_review/03_so_do_va_hinh_anh/png/fig3_16_firmware_main_flowchart.png" alt="Lưu đồ vòng lặp chính firmware ESP32-S3" width="92%"/>
</p>
<p align="center">
  <img src="_report/academic_review/03_so_do_va_hinh_anh/png/fig3_17_sd_worker_flowchart.png" alt="Lưu đồ luồng sd-worker và nén zlib stack thấp" width="92%"/>
</p>

---

## Kết quả kiểm thử máy chủ (Host Verification)

> Dự án phân tách rành mạch giữa **kiểm thử tự động trên máy chủ (Host Verification)**, **mô phỏng phần mềm tái lập** và **kiểm định phần cứng/thực địa trên bo mạch thật**.

| Nhóm kiểm thử | Lệnh chạy | Kết quả thực tế |
|---|---|---|
| **Rust Firmware Lib** (`x86_64`) | `cargo +stable test --locked --lib` | **80 / 80 PASS** (`0 failed`, `4 ignored`, `1,02 s`) |
| **Java Android Core** (`JDK 21`) | `NavPacketTest`, `BlePolicyTest`, `WazeHostsTest`, `DriveRouteTest` | **4 / 4 PASS** |
| **Python Security & Ops** | `test_android_packaging`, `test_ble_trace`, `test_dev_commands`, `test_routing_security` | **13 / 13 PASS** (`0,125 s`) *(lưu ý: `test_port.py` cần cài `Pillow/PIL`)* |
| **Giới hạn lý thuyết SPI 40 MHz** | `172×320×16 bit / 40 MHz` | `110.080 B/khung` · `22,016 ms` · trần **`45,42 FPS`** |

---

## Hướng dẫn biên dịch, kiểm thử và nạp an toàn (Linux / Fedora)

### 1. Cài đặt môi trường & chạy kiểm thử tự động
```bash
# Cài toolchain Rust ESP nếu chưa có (Fedora)
bash scripts/setup-fedora.sh

# Chạy bộ kiểm thử máy chủ (Python + Java + Rust)
bash scripts/dev.sh host-tests
```

### 2. Biên dịch firmware & ứng dụng Android
```bash
# Biên dịch firmware ESP32-S3 release (dùng cache NVMe ~/.cache/waydial-esp-build)
bash scripts/dev.sh esp-build

# Biên dịch và kiểm định APK Android (verify_apk.py) -> ~/Downloads/MotoHUD-debug.apk
bash scripts/dev.sh android-build

# (Tùy chọn) Bản Gradle độc lập (package vn.motohud.waydial)
bash scripts/dev.sh android-build-gradle
```

### 3. Nạp USB an toàn & đọc log BLE 2 chiều
> **An toàn dữ liệu**: Build riêng **không bao giờ tự nạp**. Các lệnh nạp chủ động giữ nguyên phân vùng **NVS (`0x9000`)**, **không xóa toàn bộ Flash** và **không định dạng thẻ MicroSD**. Đóng serial monitor trước khi nạp.

```bash
# Menu nạp tương tác an toàn cho cả ESP32-S3 và Android APK
bash scripts/flash-menu.sh

# Hoặc nạp trực tiếp bằng scripts/dev.sh:
bash scripts/dev.sh esp-upload /dev/ttyACM0
bash scripts/dev.sh esp-monitor /dev/ttyACM0

# Bắt nhật ký chẩn đoán BLE 2 chiều (chỉ đọc, không reset bo, tự ẩn MAC/tọa độ)
bash scripts/ble-trace.sh /dev/ttyACM0 120
```

---

## Tài liệu đồ án, Slide bảo vệ & Cấu trúc thư mục

```text
MotoHUD/
├── android/                           # Ứng dụng Android MotoHUD (32 lớp Java · 13.092 LOC)
├── firmware/                          # Firmware nhúng Rust ESP-IDF v5.5.3 (20 tệp · 11.561 LOC)
├── scripts/                           # dev.sh, flash-menu.sh, verify_apk.py, ble-trace.sh
├── tests/                             # Kiểm thử tự động Java (4 bộ) & Python (5 mô-đun)
├── docs/                              # BOARD_LCD147.md, KNOWN_ISSUES.md, assets/motohud_hero.png
└── _report/
    ├── Bao_cao_do_an_tot_nghiep_MotoHUD_VN.docx   # Báo cáo đồ án chính (Form VKU, 25 OMML)
    ├── MotoHUD_Slide_BaoVe_VN.pptx                # Slide bảo vệ 12 trang (Form VKU 16:9)
    └── academic_review/                           # 6 ngăn tài liệu học thuật, 15 SVG/19 PNG,
                                                   # PDF báo cáo & slide, 52 câu hỏi, kịch bản thuyết trình
```

---

## Giấy phép & Ghi công

- Mã nguồn MotoHUD / WayDial: giấy phép [MIT](LICENSE) (`Copyright (c) 2026 trungtranchplay (WayDial)`).
- Dữ liệu bản đồ OpenStreetMap / OpenFreeMap: [ODbL 1.0](https://opendatacommons.org/licenses/odbl/1-0/).
- Thời tiết Open-Meteo: **CC BY 4.0**; Font chữ dựng sẵn: **DejaVu Sans Bold** ([FONT-LICENSE-DejaVu.txt](FONT-LICENSE-DejaVu.txt)); TLS Android: **Google Conscrypt (Apache 2.0)**.
- Chi tiết đầy đủ xem tại [GHI-CONG.md](GHI-CONG.md) và [docs/KNOWN_ISSUES.md](docs/KNOWN_ISSUES.md).
