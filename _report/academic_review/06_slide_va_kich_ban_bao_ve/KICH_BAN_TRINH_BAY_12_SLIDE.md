# KỊCH BẢN THUYẾT TRÌNH BẢO VỆ ĐỒ ÁN (12 SLIDE · ~10–12 PHÚT)

**Sinh viên**: Nguyễn Văn An — **MSV**: 21CE002 — **Lớp**: 21CE1  
**Đề tài**: Nghiên cứu và phát triển hệ thống hiển thị dẫn đường xe máy thông minh MotoHUD trên ESP32-S3 và Android qua BLE  
**Tệp trình chiếu**: `MotoHUD_Slide_BaoVe_VN.pptx` / `MotoHUD_Slide_BaoVe_VN.pdf`

---

## Bảng phân bổ thời gian tổng thể

| Slide | Chủ đề | Thời lượng | Trọng tâm cần nhấn mạnh |
|---:|---|---:|---|
| 1 | Trang bìa | 0:30 | Chào hội đồng, giới thiệu tên đề tài và thông tin sinh viên |
| 2 | Nội dung trình bày | 0:30 | Lướt nhanh 8 phần chính của bài bảo vệ |
| 3 | 1. Giới thiệu & Mục tiêu | 1:00 | Nêu vấn đề thực tế khi gắn ĐT trên xe máy (WHO 2023) và 3 mục tiêu |
| 4 | 2. Tổng quan hệ thống | 1:00 | Kiến trúc 2 nút bất đối xứng, không bật Wi-Fi AP trên ESP32 |
| 5 | 3. Giao thức BLE 5.0 & Bản đồ số | 1:15 | `NavPacket` 20 B (`DEMO = bit 3`), DLE 244 B, Haversine, Web Mercator |
| 6 | 4. Điều khiển, Đồng bộ & Ngủ | 1:15 | `shortArc()`, 3× reroute, `SLPIN` + `DoubleTapWake` |
| 7 | 5. Thiết kế Phần cứng | 1:00 | Bo Waveshare LCD147, SPI2 40 MHz, I2C 0x63, SDMMC 4-bit, phân tầng RAM |
| 8 | Thiết kế Phần mềm | 1:00 | 20 tệp Rust (4 HAL + 16 lib) & 32 lớp Java thuần SDK |
| 9 | 6. Giao diện & Hộp đen MicroSD | 1:00 | 3 chế độ lái, 3 tiện ích, ghi `stats.json` nguyên tử, nén zlib `< 1 KB` stack |
| 10 | 7. Kết quả kiểm thử & Đánh giá | 1:30 | Rust 80/80, Java 4/4, Python 13/13, trần SPI 45,42 FPS, tách rõ `[Mô phỏng]` |
| 11 | 8. Kết luận – Hướng phát triển | 0:45 | Tóm tắt 4 lỗi tầng thấp đã xử lý tận gốc & 3 hướng mở rộng |
| 12 | Cảm ơn | 0:15 | Cảm ơn hội đồng và mời quý Thầy/Cô đặt câu hỏi |

---

## Lời thoại gợi ý từng slide

### Slide 1 — Trang bìa (0:30)
> "Kính chào quý Thầy, Cô trong Hội đồng chấm đồ án tốt nghiệp. Em tên là Nguyễn Văn An, mã sinh viên 21CE002, lớp 21CE1. Hôm nay em xin trình bày đồ án tốt nghiệp với đề tài: *Nghiên cứu và phát triển hệ thống hiển thị dẫn đường xe máy thông minh MotoHUD trên nền tảng ESP32-S3 và Android qua Bluetooth Low Energy*."

### Slide 2 — Nội dung trình bày (0:30)
> "Bài trình bày của em gồm 8 phần: bắt đầu từ lý do chọn đề tài và mục tiêu, tiếp đến là kiến trúc tổng thể, giao thức BLE và bản đồ số, cơ chế điều khiển–đồng bộ–tiết kiệm pin, thiết kế phần cứng/phần mềm, giao diện triển khai cùng hộp đen MicroSD, kết quả kiểm thử đánh giá và cuối cùng là kết luận, hướng phát triển."

### Slide 3 — 1. Giới thiệu & Mục tiêu (1:00)
- **Chỉ tay vào thẻ trái trên**: Theo báo cáo WHO 2023, người đi xe hai và ba bánh chiếm 21% tổng số ca tử vong giao thông toàn cầu. Thực tế ở Việt Nam, gắn thẳng điện thoại lên ghi-đông gây quá nhiệt, rung hỏng chống rung OIS, dễ thấm mưa và mất an toàn tài sản.
- **Chỉ tay vào thẻ trái dưới & ảnh bên phải**: Mục tiêu của em là giữ điện thoại an toàn trong túi chạy nền ứng dụng Android Java dẫn đường xe máy độc lập (Valhalla, dự phòng OSRM/OSM DE, giọng nói tiếng Việt), chỉ đẩy gói tin tinh gọn qua BLE 5.0 sang màn hình phụ ESP32-S3 1,47 inch dựng hình gốc 172×320 như hình bên phải.

### Slide 4 — 2. Tổng quan hệ thống (1:00)
- **Chỉ sơ đồ khối trái & phần cứng phải**: Hệ thống chia tải bất đối xứng. Điện thoại lo GNSS, Internet, tính tuyến và tải bản đồ vector; ESP32-S3 chỉ tập trung dựng hình SPI DMA 40 MHz, quét cảm ứng I2C và ghi hộp đen MicroSD.
- **Điểm nhấn kỹ thuật**: Em chủ động **tắt Wi-Fi AP** trên ESP32-S3, chạy Apache NimBLE thuần để tránh xung đột băng tần 2,4 GHz và giữ trọn SRAM nội cho DMA.

### Slide 5 — 3. Giao thức BLE 5.0 & Bản đồ số (1:15)
- **Chỉ hình gói tin trên trái**: Hệ thống bảo toàn UUID WayDial (`9e4d0001` và `8a7e0001`), gói `NavPacket` cơ sở dài 20 byte Little-Endian (cờ `DEMO` ở bit 3 `0x08` để tách biệt dữ liệu lái thử khỏi ODO thật).
- **Chỉ các gạch đầu dòng bên phải**: Dù thương lượng ATT MTU 517 byte, luồng truyền ảnh SD chủ động kẹp ở **244 byte** (khớp 1 PDU DLE) giãn nhịp 12 ms để tránh phân mảnh L2CAP gây rớt gói trên Android 9. Định vị lọc chặt `≤ 35 m`, tuổi `≤ 5 s`, tính khoảng cách Haversine WGS84 và chiếu mảnh bản đồ `448×448` theo Web Mercator (`z=14`, `1 m/px`).

### Slide 6 — 4. Điều khiển, Đồng bộ & Chế độ Ngủ (1:15)
- **Chỉ 6 khối mũi tên trên cùng**: Luồng đi khép kín từ lọc GPS → bám tuyến theo hướng lái (chỉ tái định tuyến khi 3 mẫu hợp lệ liên tiếp lệch tuyến để tránh nhiễu) → gửi BLE 250 ms → nội suy góc cung ngắn nhất `shortArc()` (`180–800 ms`) → đẩy SPI DMA theo ngân sách khung `12/16/24 ms`.
- **Chỉ 2 lưu đồ bên dưới**: Khi đỗ xe rảnh, thiết bị tự tắt đèn nền PWM và gửi lệnh phần cứng `DISPOFF/SLPIN`, giảm nhịp quét I2C xuống `42 ms`; ngay khi nhận chạm đầu tiên sẽ tăng tốc lên `10 ms` để bắt `DoubleTapWake` (`40–650 ms`, `≤ 76 px`).

### Slide 7 — 5. Thiết kế Phần cứng (1:00)
- **Lướt nhanh 5 khối phần cứng**: Bo Waveshare ESP32-S3-Touch-LCD-1.47 dùng ESP32-S3R8 (2 nhân LX7 240 MHz, 16 MB Flash, 8 MB Octal PSRAM), màn hình JD9853 `172×320` chạy SPI2 Mode 3 ở `40 MHz` (`X-offset = 34`), cảm ứng AXS5106L I2C `0x63` `400 kHz`, đèn nền PWM `12 kHz` và khe MicroSD SDMMC 4-bit tự hạ 1-bit (tuyệt đối không tự format thẻ).
- **Chỉ hình phân vùng phải**: Hai khe OTA 4 MiB (`app0/app1`) hỗ trợ tự rollback, giữ nguyên NVS tại `0x9000` khi nạp lại.

### Slide 8 — Thiết kế Phần mềm (1:00)
- **Chỉ bảng module trái & hình phải**: Toàn bộ mã nguồn gồm 20 tệp Rust (`11.561` LOC) và 32 lớp Java thuần Android SDK (`13.092` LOC). Kiến trúc tách riêng 4 tệp HAL ESP-IDF (`main.rs`, `bluetooth.rs`, `sdcard.rs`, `ota.rs`) khỏi 16 tệp thư viện thuần giúp chạy 80 bài kiểm thử Rust trực tiếp trên máy chủ x86_64 chỉ trong ~1 giây.

### Slide 9 — 6. Giao diện triển khai & Hộp đen MicroSD (1:00)
- **Chỉ hình giao diện trái**: Giao diện gốc `172×320` hỗ trợ 3 chế độ lái, 3 tiện ích, 6 chủ đề màu OLED, Khóa mưa và đo tăng tốc 0–60 km/h (`DragTimer`).
- **Chỉ lưu đồ `sd-worker` phải**: Luồng `sd-worker` (stack 24 KB, DMA nội 4 KB) gọi trực tiếp `esp_vfs_fat_sdmmc_mount` để vượt lỗi `esp-idf-svc 0.54.2`, ghi `stats.json` nguyên tử qua `stats.tmp + fsync()`, và dùng bộ nén `zlib` stack thấp `< 1 KB` (thay cho `miniz_oxide::deflate` từng gây tràn stack ~150 KB) để truyền ảnh BMP về điện thoại.

### Slide 10 — 7. Kết quả kiểm thử & Đánh giá (1:30)
- **Chỉ bảng `KT01–KT06`**: Kiểm thử tự động trên host đạt **80/80 Rust**, **4/4 bộ Java**, **13/13 Python** (riêng `test_port.py` báo thiếu thư viện Pillow trên Python hệ thống, em ghi nhận minh bạch).
- **Nhấn mạnh tính trung thực**: Trần bus SPI 40 MHz tính ra `22,016 ms` (`45,42 FPS`). Các chỉ số độ trễ `21,81 ms`, truyền ảnh SD `894,5 ms` (`16,38 KB/s`), sai số GPS `MAE 8,53 m` đều là kết quả **mô phỏng tái lập (`seed=2026`)**, tách bạch với kế hoạch đo dòng `mA` và GPS ngoài trời thật trên phần cứng.

### Slide 11 — 8. Kết luận – Hướng phát triển (0:45)
- Nhấn mạnh 3 kết quả chính (hệ thống 2 đầu hoàn chỉnh, xử lý tận gốc 4 lỗi tầng thấp trên NimBLE/SDMMC/zlib/VFS, kiểm thử tự động chặt chẽ) và 3 hướng phát triển (bản đồ vector ngoại tuyến trên MicroSD 128 GB, lọc Kalman/EKF + IMU, Light Sleep ngắt `GPIO48` + vỏ chống nước IP65).

### Slide 12 — Cảm ơn (0:15)
> "Trên đây là toàn bộ phần trình bày đồ án tốt nghiệp MotoHUD của em. Em xin chân thành cảm ơn quý Thầy, Cô đã lắng nghe và rất mong nhận được các câu hỏi, góp ý từ Hội đồng ạ!"
