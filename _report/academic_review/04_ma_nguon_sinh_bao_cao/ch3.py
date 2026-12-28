# -*- coding: utf-8 -*-
"""Chương 3: Phân tích và thiết kế hệ thống (đầy đủ 12 sơ đồ + bảng chi tiết + đánh đổi thiết kế)."""
from report_data import h1, h2, h3, p, bullet, table, fig, code, note

BLOCKS = [
    h1("CHƯƠNG 3: PHÂN TÍCH VÀ THIẾT KẾ HỆ THỐNG"),
    p("Dựa trên cơ sở lý thuyết ở Chương 2, Chương 3 trình bày chi tiết quá trình phân tích yêu cầu, thiết kế kiến trúc phần cứng/phần mềm, 12 sơ đồ kỹ thuật xây dựng trực tiếp từ mã nguồn thực tế (commit 9566854), đặc tả gói tin BLE theo từng byte, ánh xạ chân GPIO, phân bổ bộ nhớ và phân tích sự đánh đổi của từng quyết định thiết kế."),

    h2("3.1. Phân tích yêu cầu chức năng và phi chức năng"),
    table(
        "Bảng 3.1: Danh sách yêu cầu chức năng (FR) của hệ thống MotoHUD",
        ["Mã", "Phân hệ", "Mô tả yêu cầu chức năng", "Trạng thái mã nguồn"],
        [
            ["FR1", "Android", "Tìm kiếm địa điểm tiếng Việt (Photon + dự phòng Nominatim, bộ đệm LRU 64 mục, lưu Nhà/Công ty, phân tích tọa độ trực tiếp).", "Đã triển khai"],
            ["FR2", "Android", "Định tuyến xe máy qua Valhalla (tránh cao tốc/thu phí) kèm đua tuyến dự phòng OSRM và OSM DE.", "Đã triển khai"],
            ["FR3", "Android", "Dẫn đường chạy nền Foreground Service (nhịp 250 ms), phát giọng nói TTS tiếng Việt khi khóa màn hình.", "Đã triển khai"],
            ["FR4", "Android", "Bám tuyến theo hướng lái và tự động tái định tuyến khi 3 mẫu GPS hợp lệ liên tiếp lệch hành lang.", "Đã triển khai"],
            ["FR5", "Android", "Hiển thị bản đồ điện thoại hai chế độ Sáng/Tối OLED (4 luồng tải tile, bộ đệm đĩa 256 tile).", "Đã triển khai"],
            ["FR6", "Android/ESP", "Ghép đôi BLE bảo mật (MITM + Passkey 6 số + Bonding NVS ≤ 8 thiết bị), đồng bộ tùy biến Pro 6 chủ đề OLED.", "Đã triển khai"],
            ["FR7", "ESP32-S3", "Hiển thị gốc 172×320 cho 3 chế độ lái (Bản đồ 3D, Chỉ dẫn rẽ, Xe 3D) và 3 tiện ích (4 Đồng hồ, Thời tiết, Nhạc).", "Đã triển khai"],
            ["FR8", "ESP32-S3", "Cảm ứng AXS5106L vuốt 4 hướng, Bảng điều khiển 4 trang, Khóa mưa (Rain Lock) và bảo vệ nhiệt tự hạ sáng.", "Đã triển khai"],
            ["FR9", "ESP32/SD", "Hộp đen MicroSD FAT32: tính ODO tổng, nhắc thay nhớt, ghi nhật ký CSV, ảnh nền đồng hồ và chụp/tải ảnh BMP qua BLE.", "Đã triển khai (cần xác nhận phần cứng bản mới)"],
            ["FR10", "ESP32-S3", "Chế độ Ngủ phần cứng (tắt PWM BL + DISPOFF/SLPIN) và đánh thức chạm 2 lần (DoubleTapWake).", "Đã triển khai"],
            ["FR11", "Android/ESP", "Phòng Demo / Chế độ Lái thử trò chơi (SimDrive) gắn cờ DEMO cô lập với ODO và kỷ lục DragTimer thật.", "Đã triển khai"],
            ["FR12", "Android/ESP", "Cập nhật OTA qua BLE có xác thực chữ ký số ECDSA P-256 + SHA-256 và tự rollback khi lỗi.", "Đã triển khai"],
        ]
    ),
    table(
        "Bảng 3.2: Danh sách yêu cầu phi chức năng (NFR)",
        ["Mã", "Thuộc tính", "Tiêu chí kỹ thuật / Ràng buộc", "Cơ chế đáp ứng"],
        [
            ["NFR1", "Tính toàn vẹn dữ liệu", "Không tự format thẻ MicroSD, không xóa NVS khi nạp lại firmware, không bịa GPS/biển báo.", "format_if_mount_failed=false; lọc GPS ≤35 m & ≤5 s; cờ DEMO."],
            ["NFR2", "Hiệu năng đồ họa", "Không chặn luồng dựng hình khi đẩy SPI hoặc ghi thẻ nhớ.", "Luồng lcd-dma tách riêng + DMA tĩnh 16 KB + sd-worker."],
            ["NFR3", "Bảo mật truyền thông", "Chặn HTTP thường, bảo vệ các lệnh ghi BLE nhạy cảm, xác thực chữ ký OTA.", "TLS Conscrypt + pinning CA; WRITE_ENC|AUTHEN; ECDSA P-256."],
            ["NFR4", "Tiết kiệm tài nguyên", "Không bật Wi-Fi AP; kiểm soát stack bộ nén ảnh dưới 1 KB.", "NimBLE thuần; compress_zlib_low_stack dùng heap 16 KB."],
            ["NFR5", "Khả năng kiểm thử", "Cho phép kiểm chứng logic cốt lõi không cần bo mạch thật.", "Tách crate lib.rs (80 test Rust) + 4 test Java + Python."],
            ["NFR6", "Khả năng tương thích", "Hỗ trợ đa đời smartphone từ Android 8.0 đến Android 14/15.", "minSdk 26, targetSdk 34, Java 8 bytecode + Conscrypt 2.10."],
        ]
    ),

    h2("3.2. Kiến trúc tổng thể và sơ đồ ngăn xếp công nghệ"),
    fig("Hình 1.1: Kiến trúc ngăn xếp công nghệ đa tầng (Technology Stack) của hệ thống MotoHUD", "fig1_1_tech_stack.png"),
    fig("Hình 3.1: Sơ đồ khối tổng thể hệ thống MotoHUD (Android ↔ BLE GATT ↔ ESP32-S3 LCD147)", "fig3_1_block_diagram.png"),
    p("Hệ thống được tổ chức thành bốn tầng công nghệ rõ rệt (Hình 1.1) và hai nút vật lý bất đối xứng (Hình 3.1). Cách bố trí này tách hẳn kết nối Internet nặng về điện thoại, giúp nút ESP32-S3 tập trung vào hiển thị thời gian thực và giao tiếp BLE 5.0 ổn định."),

    h2("3.3. Thiết kế phần cứng và ánh xạ chân GPIO"),
    fig("Hình 3.2: Sơ đồ kiến trúc phần cứng và ánh xạ chân GPIO trên Waveshare ESP32-S3-Touch-LCD-1.47", "fig3_2_hardware_arch.png"),
    table(
        "Bảng 3.3: Thông số phần cứng và ánh xạ chân GPIO (đối chiếu main.rs và sdcard.rs)",
        ["Phân hệ", "Giao thức / Tốc độ", "Tín hiệu", "GPIO", "Ghi chú thực tế trong mã nguồn"],
        [
            ["Màn hình IPS JD9853", "SPI2 Mode 3 · 40 MHz", "SCLK / MOSI", "38 / 39", "DMA tĩnh 16 KB trong SRAM nội; lưu ý BOARD_LCD147.md ghi cũ 32 MHz"],
            ["Màn hình IPS JD9853", "Điều khiển số", "CS / DC / RST", "21 / 45 / 40", "GRAM 240×320, cửa sổ hiển thị 172×320, X-offset = 34"],
            ["Đèn nền LCD", "LEDC Timer0 PWM", "BL_PWM", "46", "12 kHz, fade mượt ~200 ms, mức 0 khi vào chế độ ngủ"],
            ["Cảm ứng AXS5106L", "I2C0 Fast · 400 kHz", "SDA / SCL", "42 / 41", "Địa chỉ 7-bit 0x63, đọc thanh ghi 0x01 (14 byte)"],
            ["Cảm ứng AXS5106L", "Điều khiển số", "TP_RST / TP_INT", "47 / 48", "Reset Low 200 ms; INT Pull::Up (lưu dự phòng ngắt)"],
            ["Thẻ nhớ MicroSD", "SDMMC Slot 1 (4-bit)", "CLK / CMD", "16 / 15", "20/10 MHz, INTERNAL_PULLUP, không tự format"],
            ["Thẻ nhớ MicroSD", "SDMMC Slot 1 (4-bit)", "D0 / D1 / D2 / D3", "17 / 18 / 13 / 14", "Tự động hạ xuống chế độ 1-bit (D0) khi nhiễu đường truyền"],
            ["USB Serial/JTAG", "USB 2.0 FS", "D- / D+", "19 / 20", "Cổng /dev/ttyACM0 nạp firmware và đọc log"],
        ]
    ),

    h2("3.4. Kiến trúc phần mềm và biểu đồ UML"),
    fig("Hình 3.3: Sơ đồ kiến trúc phần mềm phân tầng (Android 32 lớp Java và Firmware 20 tệp Rust)", "fig3_3_software_arch.png"),
    fig("Hình 3.4: Biểu đồ Use-Case UML tổng thể hệ thống MotoHUD (11 ca sử dụng)", "fig3_4_use_case.png"),
    p("Hình 3.3 thể hiện ranh giới giữa 4 tệp HAL phụ thuộc phần cứng ESP-IDF (main.rs, bluetooth.rs, sdcard.rs, ota.rs) và 16 tệp thư viện thuần túy có thể chạy kiểm thử đơn vị trên máy Linux x86_64. Phía Android có 32 lớp Java (13.092 LOC) gom thành 4 tầng logic; phía firmware có 20 tệp Rust (11.561 LOC)."),
    fig("Hình 3.5: Activity Diagram – Quy trình tìm kiếm, đua tuyến, bám tuyến và tái định tuyến trên Android", "fig3_5_activity_nav.png"),
    fig("Hình 3.6: Sequence Diagram – Ghép đôi MITM, dẫn đường/bản đồ, chụp ảnh MicroSD và OTA ký số", "fig3_6_sequence_ble.png"),
    fig("Hình 3.7: State Machine Diagram – Vòng đời kết nối BLE, backoff và bảo vệ Service Changed", "fig3_7_ble_state_machine.png"),
    fig("Hình 3.8: Sơ đồ luồng dữ liệu định vị GPS và dẫn đường đầu cuối", "fig3_8_nav_gps_pipeline.png"),

    h2("3.5. Đặc tả giao thức BLE GATT và cấu trúc gói tin theo từng byte"),
    fig("Hình 3.9: Cấu trúc gói tin dẫn đường BLE (NavPacket) theo từng byte và byte cờ B1", "fig3_9_packet_format.png"),
    p("Tất cả số nguyên nhiều byte trong giao thức WayDial/MotoHUD đều sử dụng thứ tự byte Little-Endian (LSB trước). Bảng 3.4 đặc tả chính xác từng byte của khung cơ sở NavPacket (20 byte) đối chiếu trực tiếp từ hàm Navigation::decode trong firmware/src/navigation.rs:178–245."),
    table(
        "Bảng 3.4: Cấu trúc gói tin NavPacket (20 byte cơ sở + mở rộng, Little-Endian)",
        ["Offset", "Kích thước", "Tên trường", "Kiểu dữ liệu", "Ý nghĩa & Ràng buộc kiểm tra"],
        [
            ["0", "1 B", "version", "u8", "Phiên bản giao thức, bắt buộc bằng 1."],
            ["1", "1 B", "flags", "u8 (bitmask)", "bit0=GUIDANCE (0x01), bit1=SPEED (0x02), bit2=WARNING (0x04), bit3=DEMO (0x08), bit4=FROM_PHONE (0x10), bit5=CAMERA (0x20), bit6=HAZARD (0x40), bit7=LIMIT (0x80)."],
            ["2", "1 B", "maneuver", "u8", "Mã động tác rẽ (Maneuver::from_wire); bắt buộc Straight nếu không bật GUIDANCE."],
            ["3", "1 B", "speed_limit", "u8", "Giới hạn tốc độ (km/h); 10–150 khi bật LIMIT, ngược lại bằng 0."],
            ["4..7", "4 B", "session", "u32 LE", "Mã phiên dẫn đường hiện hành."],
            ["8..11", "4 B", "sequence", "u32 LE", "Số thứ tự gói tin trong phiên (loại bỏ gói cũ)."],
            ["12..15", "4 B", "meters", "u32 LE", "Khoảng cách tới điểm rẽ kế tiếp (m, ≤ 2.000.000)."],
            ["16..17", "2 B", "speed_tenths", "u16 LE", "Tốc độ × 10 (0,1 km/h/đơn vị, ≤ 2.700 tức 270 km/h)."],
            ["18..19", "2 B", "excess", "u16 LE", "Mức vượt giới hạn tốc độ (km/h, ≤ 270; > 0 khi bật WARNING)."],
            ["Tiếp", "1+4N B", "RouteShape", "u8 + N×(i16,i16)", "Tùy chọn: N ≤ 16 điểm (right, forward) đơn vị 0,5 m."],
            ["Tiếp", "7 B", "MapPose", "u8 + 3×u16 LE", "Tùy chọn: patch_id, x & y (1/64 px), heading (1/65.536 vòng)."],
            ["Cuối", "5 B", "SignDetail", "[0x57,0x53,u8,u16]", "Tùy chọn khi CAMERA|HAZARD bật: kind ≤ 22, meters ≤ 9.999."],
        ]
    ),
    note("Đính chính lỗi học thuật từ báo cáo gốc: Báo cáo gốc mục 3.4.3 ghi cờ DEMO nằm ở \"bit 4\". Kiểm tra trực tiếp firmware/src/navigation.rs dòng 4–5 cho thấy DEMO = 8 (bit 3, 0x08) và FROM_PHONE = 16 (bit 4, 0x10). Đã hiệu chỉnh toàn bộ trong báo cáo và Hình 3.9."),

    h2("3.6. Xử lý bản đồ, cảm ứng, bộ nhớ và lưu trữ"),
    fig("Hình 3.10: Sơ đồ xử lý bản đồ và ống dẫn đồ họa ping-pong SPI DMA trên ESP32-S3", "fig3_10_esp32_map_render.png"),
    fig("Hình 3.11: Sơ đồ xử lý cảm ứng AXS5106L, Khóa mưa và Double-Tap Wake", "fig3_11_reconnect_touch.png"),
    fig("Hình 3.12: Phân vùng bộ nhớ Flash 16 MB và chiến lược phân bổ SRAM nội / Octal PSRAM 8 MB", "fig3_2_memory_partitions.png"),
    fig("Hình 3.13: Giao diện hiển thị thực tế 172×320 px kết xuất trực tiếp từ firmware Rust LCD147", "fig3_1_firmware_renders.png"),
    table(
        "Bảng 3.5: Phân bổ phân vùng Flash 16 MB (firmware/partitions.csv)",
        ["Phân vùng", "Loại / Phụ", "Offset", "Kích thước", "Vai trò"],
        [
            ["nvs", "data / nvs", "0x009000", "24 KB", "Khóa Bonding BLE (≤ 8), cấu hình Pro, đồng hồ, auto-sleep"],
            ["phy_init", "data / phy", "0x00F000", "4 KB", "Hiệu chuẩn RF"],
            ["app0", "app / ota_0", "0x010000", "4,0 MiB", "Firmware chính (hiện chiếm 3.308.624 B = 78,88%)"],
            ["app1", "app / ota_1", "0x410000", "4,0 MiB", "Khe OTA dự phòng hỗ trợ rollback"],
            ["otadata", "data / ota", "0x810000", "8 KB", "Trạng thái khe khởi động OTA"],
            ["ffat", "data / fat", "0x812000", "7,80 MiB", "Ảnh nền đồng hồ WDF1 (128 KB đầu) & dữ liệu mở rộng"],
            ["coredump", "data / coredump", "0xFF0000", "64 KB", "Lưu dấu vết lỗi phần mềm phục vụ hậu kiểm"],
        ]
    ),

    h2("3.7. Thiết kế chi tiết sơ đồ khối phân hệ và lưu đồ hoạt động firmware"),
    p("Nhằm làm rõ luồng điều khiển thời gian thực, kênh giao tiếp liên luồng (IPC), cơ chế bảo vệ đồng thời và quy trình xử lý lỗi ở tầng thấp, mục này bổ sung sơ đồ khối chi tiết toàn hệ thống cùng hai lưu đồ hoạt động (flowchart) được dựng trực tiếp từ mã nguồn firmware/src/main.rs, bluetooth.rs và sdcard.rs."),
    h3("3.7.1. Sơ đồ khối chi tiết các phân hệ và kênh IPC"),
    fig("Hình 3.15: Sơ đồ khối chi tiết các phân hệ, kênh IPC, bộ đệm DMA và ngoại vi trên MotoHUD", "fig3_15_detailed_block_diagram.png"),
    p("Hình 3.15 thể hiện chi tiết đường đi dữ liệu giữa ba miền xử lý: (i) dịch vụ bản đồ/định tuyến mở và cảm biến điện thoại Android; (ii) ứng dụng Android MotoHUD (MainActivity, NavigationService, MapPatch, WayDialBle); và (iii) năm luồng thực thi trên ESP32-S3 (bluetooth.rs, main render, lcd-dma, touch-lcd147, sd-worker) giao tiếp thông qua Mutex<Link> thời gian khóa < 0,1 ms và các kênh đồng bộ giới hạn sync_channel(1)."),
    h3("3.7.2. Lưu đồ chi tiết vòng lặp chính firmware (main.rs)"),
    fig("Hình 3.16: Lưu đồ chi tiết vòng lặp chính firmware ESP32-S3, chế độ Ngủ/Đánh thức và điều nhịp 12/16/24 ms", "fig3_16_firmware_main_flowchart.png"),
    p("Mỗi vòng lặp trong main.rs thực hiện theo thứ tự xác định: đọc bản sao trạng thái không giữ khóa lâu → kiểm tra state.sleeping để chuyển sang tắt đèn nền PWM và gửi LcdJob::Sleep (DISPOFF + SLPIN, chu kỳ nghỉ 80 ms) hoặc gửi LcdJob::Wake (SLPOUT + DISPON) khi tỉnh dậy → cập nhật độ sáng có bảo vệ nhiệt ThermalGuard (~200 ms fade) → dựng khung hình 172×320 RGB565 kèm tính dirty_rows → bàn giao sang luồng lcd-dma đẩy SPI2 40 MHz song song → điều nhịp bằng ngân sách khung hình thích ứng 12 ms (busy), 16 ms (fading) hoặc 24 ms (bình thường)."),
    h3("3.7.3. Lưu đồ chi tiết luồng sd-worker và truyền ảnh MicroSD qua BLE"),
    fig("Hình 3.17: Lưu đồ chi tiết luồng sd-worker (mount 4 cấu hình, ghi nguyên tử stats.json và nén zlib stack thấp)", "fig3_17_sd_worker_flowchart.png"),
    p("Luồng sd-worker được cấp phát ngăn xếp 24 KB và bộ đệm DMA nội 4 KB (MALLOC_CAP_DMA | MALLOC_CAP_INTERNAL). Khi khởi động, luồng thử gắn kết FAT32 theo thứ tự hạ cấp an toàn (4-bit 20 MHz → 4-bit 10 MHz → 1-bit 20 MHz → 1-bit 10 MHz) với format_if_mount_failed = false, sau đó xác minh khả năng ghi bằng probe.tmp chuẩn tên 8.3 (dự phòng tại /sdcard/probe.tmp). Mọi cập nhật ODO đều cô lập cờ DEMO (bit 3 = 0x08) và ghi nguyên tử qua stats.tmp + fsync() trước khi đổi tên sang stats.json. Khi gửi ảnh qua BLE, bộ nén compress_zlib_low_stack tiêu thụ < 1 KB stack, chia gói ≤ 244 B (1 PDU DLE) và giãn nhịp 12 ms/gói để tránh tràn hàng đợi Notify trên Android 9."),

    h2("3.8. Phân tích lựa chọn công nghệ và sự đánh đổi (Design Trade-offs)"),
    table(
        "Bảng 3.6: Tổng hợp quyết định thiết kế, phương án thay thế và sự đánh đổi",
        ["Quyết định thiết kế", "Phương án thay thế", "Lý do chọn & Sự đánh đổi"],
        [
            ["BLE 5.0 NimBLE thuần (tắt Wi-Fi AP)", "Wi-Fi SoftAP / Arduino Bluedroid", "Tiết kiệm đáng kể SRAM nội, tránh tranh chấp 2,4 GHz, giảm tiêu thụ pin. Đánh đổi: băng thông truyền ảnh/bản đồ thấp hơn Wi-Fi (~0,8–1,5 s/ảnh nén)."],
            ["Rust trên ESP-IDF v5.5.3", "C/C++ ESP-IDF hoặc esp-hal", "An toàn bộ nhớ không GC, chạy 80 host tests dễ dàng, vẫn tận dụng được driver NimBLE/SDMMC của ESP-IDF. Đánh đổi: thời gian biên dịch dài hơn và cần FFI unsafe ở một vài điểm."],
            ["Bộ nén zlib stack thấp tự viết (trip.rs)", "miniz_oxide::deflate", "Giảm mức dùng stack từ ~150 KB xuống < 1 KB, triệt tiêu lỗi tràn stack sd-worker. Đánh đổi: chỉ dùng Fixed-Huffman nên tỷ lệ nén có thể kém đôi chút so với Dynamic-Huffman."],
            ["Gọi trực tiếp esp_vfs_fat_sdmmc_mount", "Lớp bọc esp-idf-svc Fatfs", "Khắc phục triệt để lỗi chuỗi rỗng drive_path_from(0) trong esp-idf-svc 0.54.2. Đánh đổi: mã phụ thuộc chữ ký C API của ESP-IDF v5.5.3."],
            ["Android Java SDK thuần + Conscrypt", "Kotlin / Google Play Services", "Chạy tốt trên Android 8–15 không cần dịch vụ Google, APK gọn 4,73 MiB. Đánh đổi: tự quản lý UI, thread và TLS pinning."],
            ["Giới hạn gói ảnh SD 244 B (1 PDU DLE)", "Gửi 514 B (MTU 517)", "Tránh phân mảnh L2CAP gây rớt gói trên điện thoại Android 9. Đánh đổi: nhiều gói hơn một chút khi truyền ảnh."],
            ["API định tuyến mở (Valhalla/OSRM)", "Tự chạy routing cục bộ trên ĐT", "Giảm dung lượng ứng dụng, luôn cập nhật đường mới từ OSM. Đánh đổi: cần Internet khi tính tuyến mới ngoài vùng đệm."],
        ]
    ),

    h2("3.9. Quy trình biên dịch, kiểm định và nạp USB an toàn"),
    fig("Hình 3.14: Quy trình biên dịch, kiểm thử tự động và nạp USB an toàn (Build, Verify & Flash Pipeline)", "fig3_4_build_pipeline.png"),
    h2("3.10. Kết luận Chương 3"),
    p("Chương 3 đã đặc tả đầy đủ yêu cầu chức năng/phi chức năng, hoàn thiện bộ 15 sơ đồ kỹ thuật (trong đó bổ sung sơ đồ khối phân hệ chi tiết và hai lưu đồ vòng lặp chính/sd-worker ở mục 3.7) cùng ảnh kết xuất 172×320 thực tế, hiệu chỉnh lỗi bit cờ DEMO trong bảng đặc tả gói tin và phân tích rõ ràng sự đánh đổi của từng quyết định thiết kế. Chương 4 sẽ trình bày kết quả kiểm thử tự động mới nhất, số liệu biên dịch, khung đánh giá thống kê và kế hoạch thu thập dữ liệu thực nghiệm."),
]
