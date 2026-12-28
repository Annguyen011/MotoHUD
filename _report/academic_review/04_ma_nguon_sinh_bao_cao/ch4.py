# -*- coding: utf-8 -*-
"""Chương 4: Thực nghiệm, đánh giá định lượng & bảng thu thập số liệu trống trung thực."""
from report_data import h1, h2, h3, p, bullet, eq, table, note

BLOCKS = [
    h1("CHƯƠNG 4: THỰC NGHIỆM VÀ ĐÁNH GIÁ"),
    p("Chương này trình bày minh bạch các kết quả kiểm thử tự động và biên dịch có thể tái lập trực tiếp trong môi trường máy chủ hiện tại (commit 9566854), đồng thời xây dựng phương pháp đánh giá định lượng bằng các công thức thống kê chuẩn và cung cấp các bảng thu thập số liệu thực địa còn trống. Báo cáo tuyệt đối KHÔNG tự điền hay suy diễn số liệu phần cứng chưa đo."),

    h2("4.1. Môi trường và phiên bản kiểm thử"),
    bullet("Mã nguồn kiểm thử: Repository MotoHUD, nhánh main, commit 9566854fcc1b7f706f77af11394652bc8e1b39ff (nguồn kế thừa WayDial commit d9211cacb11d8e0f59bf99541e8723a627fef786)."),
    bullet("Môi trường máy chủ: Linux (Fedora), Python 3.14, OpenJDK 21 (/home/an/esp/jdk21), Rust toolchain ổn định (x86_64 host tests) và toolchain Xtensa (ESP-IDF v5.5.3)."),
    bullet("Phân biệt rõ phạm vi: (a) Kiểm thử máy chủ (Host Verification) xác minh tính đúng đắn của logic thuần túy, giao thức, nén dữ liệu, bảo mật đóng gói và kết xuất khung hình; (b) Kiểm định phần cứng trên bàn thử và thực địa cần thiết bị đo thực tế (máy đo dòng USB, smartphone Android thực, đồng hồ bấm giờ/logcat ngoài trời)."),

    h2("4.2. Kết quả kiểm thử tự động trên máy chủ (Host Verification)"),
    p("Toàn bộ các bộ kiểm thử khả dụng trong môi trường hiện tại đã được thực thi lại trực tiếp trong phiên rà soát này. Kết quả chi tiết được tổng hợp tại Bảng 4.1."),
    table(
        "Bảng 4.1: Kết quả chạy trực tiếp các bộ kiểm thử tự động trên máy chủ (commit 9566854)",
        ["Nhóm kiểm thử", "Lệnh / Bộ kiểm thử", "Kết quả thực chạy", "Phạm vi kiểm chứng"],
        [
            ["Rust Firmware Lib", "cargo +stable test --locked --lib (x86_64)", "80 passed; 0 failed; 4 ignored (1,02 s)", "Nav/HLP/Extras 1–13, giải mã bản đồ, dựng hình 172×320, cuộn chữ, OTA ECDSA, Custom Pro, DragTimer, ThermalGuard, zlib stack thấp, DoubleTapWake."],
            ["Java Android Core", "NavPacketTest (JDK 21)", "PASS", "Mã hóa gói 20 B + mở rộng, sdRequest, BleChunkAssembler, giải mã zlib RGB565→ARGB, Demo."],
            ["Java Android Core", "BlePolicyTest (JDK 21)", "PASS", "Cắt gọn UTF-8 theo MTU, backoff kết nối lại (400 ms→30 s), giới hạn khung ATT."],
            ["Java Android Core", "WazeHostsTest (JDK 21)", "PASS", "Chính sách phát hiện endpoint Data API tường minh, không dùng QUERY_ALL_PACKAGES."],
            ["Java Android Core", "DriveRouteTest (JDK 21, -source 8 -target 8)", "PASS (4 cảnh báo obsolete flag)", "Tìm kiếm VKU/tọa độ/URL, xếp hạng, lọc GPS ≤35 m, bám tuyến theo hướng, lệch tuyến, SimDrive, lỗi TLS."],
            ["Python Security/Ops", "test_android_packaging, test_ble_trace, test_dev_commands, test_routing_security", "13 passed; 0 failed", "Kiểm định manifest/APK, ẩn MAC/tọa độ trong ble-trace, bảo vệ cổng bận/thiếu file khi nạp USB, pinning TLS."],
            ["Python Port Asset", "test_port.py", "ERROR (ImportError: PIL)", "Không chạy được trên Python 3.14 hệ thống do chưa cài thư viện Pillow (PIL). Cần cài venv có Pillow để kiểm chứng lại script font_asset.py."],
        ]
    ),
    note("Ghi chú minh bạch: Kết quả test_port.py báo lỗi thiếu thư viện PIL (Pillow) khi chạy scripts/test-host.sh bằng Python hệ thống. Do nguyên tắc không sửa mã nguồn và không bỏ qua lỗi, báo cáo ghi nhận trung thực 13/13 ca Python không phụ thuộc PIL đạt PASS và 1 mô-đun test_port.py chưa chạy được trong môi trường này."),

    h2("4.3. Kết quả biên dịch, đo nén dữ liệu và phân tích mô hình BLE/SPI"),
    p("Bảng 4.2 tổng hợp các số liệu kích thước tệp nhị phân thực tế trên đĩa và ghi nhận biên dịch (phân biệt rõ số liệu đọc trực tiếp từ tệp, số liệu tính toán lý thuyết và phần chưa đo trên phần cứng)."),
    table(
        "Bảng 4.2: Thống kê kích thước nhị phân và tài nguyên hệ thống",
        ["Hạng mục", "Giá trị", "Nguồn / Loại số liệu", "Giới hạn / Đánh giá"],
        [
            ["Firmware WayDialBLE.app.bin", "3.308.624 byte (3,15 MiB)", "Ghi nhận từ báo cáo gốc", "78,88% khe OTA 4 MiB; còn dư 885.680 B (~21,12%)."],
            ["ELF release (waydial-firmware)", "3,8 MB (trên cache NVMe)", "Đo trực tiếp bằng ls -lh", "Chứa thêm ký hiệu debug/ELF header so với .bin."],
            ["bootloader.bin / partition-table.bin", "21 KB / 3,0 KB", "Đo trực tiếp bằng ls -lh", "Khớp offset NVS 0x9000, PHY 0xF000."],
            ["Gói OTA WayDialBLE.mnav", "3.308.728 byte", "Tính từ app.bin + header 104 B", "Gồm SHA-256 & chữ ký số ECDSA P-256."],
            ["APK WayDial-LCD147-debug.apk", "4.961.696 byte (~4,73 MiB)", "Ghi nhận từ báo cáo gốc / ls -lh 4,8M", "32 lớp Java (DEX D8) + Conscrypt AAR 2.10.0."],
            ["Bộ đệm khung hình RGB565", "110.080 byte / khung", "Tính toán lý thuyết (172×320×2)", "Hai khung kép chiếm ≈ 215 KiB trong PSRAM."],
            ["Bộ đệm DMA SPI2", "16.384 byte (16 KiB)", "Cấu hình mã nguồn (main.rs:115,119)", "Cấp phát tĩnh trong SRAM nội."],
            ["Bộ nén ảnh SD (trip.rs)", "< 1 KB stack + 16 KB heap", "Phân tích cấu trúc code trip.rs", "Tránh lỗi tràn stack ~150 KB của miniz_oxide::deflate."],
            ["Dung lượng PSRAM khả dụng", "8 MiB Octal PSRAM (80 MHz)", "Thông số phần cứng / sdkconfig", "Chưa đo đỉnh heap PSRAM khi chạy tải thực tế kéo dài."],
        ]
    ),
    table(
        "Bảng 4.2a: Ma trận phân mảnh BLE & thời gian truyền lý thuyết (tiêu đề ứng dụng 6 B, nhịp 12 ms/gói)",
        ["Kích thước nén S", "MTU=23 (14 B tải)", "DLE=244 B (238 B tải)", "MTU=517 (508 B tải)", "Ghi chú thực tế"],
        [
            ["6.000 B", "429 gói · 5,136 s", "26 gói · 0,300 s", "12 gói · 0,132 s", "Firmware kẹp ở DLE 244 B (bluetooth.rs:1362)"],
            ["10.000 B", "715 gói · 8,568 s", "43 gói · 0,504 s", "20 gói · 0,228 s", "Ảnh giao diện ít chi tiết"],
            ["15.000 B", "1.072 gói · 12,852 s", "64 gói · 0,756 s", "30 gói · 0,348 s", "Ảnh chụp màn HUD điển hình"],
            ["22.000 B", "1.572 gói · 18,852 s", "93 gói · 1,104 s", "44 gói · 0,516 s", "Ảnh nhiều chi tiết/bản đồ 3D"],
        ]
    ),
    table(
        "Bảng 4.2b: Benchmark nén zlib (level 1) trên máy chủ với khung 172×320 RGB565 (110.080 B gốc)",
        ["Kịch bản ảnh tổng hợp", "Kích thước sau nén", "Tỷ lệ nén", "Thời gian host (ms)", "Số gói DLE 244 B"],
        [
            ["Solid OLED (đen đồng nhất)", "130 B", "0,1%", "0,20 ms", "1 gói"],
            ["UI Horizontal (dải ngang)", "1.504 B", "1,4%", "0,10 ms", "7 gói"],
            ["Diagonal Gradient (entropy cao)", "109.192 B", "99,2%", "2,16 ms", "459 gói"],
        ]
    ),
    note("Ghi chú minh bạch: Bảng 4.2a là kết quả tính toán giải tích (chưa tính độ trễ xếp hàng hoặc mất gói RF thực tế); Bảng 4.2b đo bằng zlib của Python 3.14 trên máy chủ x86_64 với dữ liệu khung tổng hợp để minh họa biên nén, KHÔNG thay thế cho đo thời gian truyền thực tế trên bo mạch ESP32-S3."),

    h2("4.4. Phương pháp đánh giá định lượng và các công thức thống kê"),
    p("Để đánh giá khách quan hiệu năng hệ thống trên bàn thử nghiệm và ngoài thực địa, mỗi chỉ tiêu (độ trễ đầu cuối, FPS thực tế, thông lượng BLE, tỷ lệ mất gói ứng dụng, thời gian kết nối/phục hồi, sai số vị trí, thời gian tìm kiếm/tính tuyến, RAM/PSRAM/Flash và dòng tiêu thụ điện) cần được đo lặp lại nhiều lần (tối thiểu n = 30 mẫu cho phép đo mạng/BLE) và xử lý bằng các đại lượng thống kê chuẩn:"),
    eq("(4.1)", "eq_mean", "x̄ = (1/n) · Σ_{i=1}^{n} x_i", "Giá trị trung bình mẫu (Mean), dùng cho các phép đo có phân phối gần đối xứng."),
    eq("(4.2)", "eq_std", "s = √[ (1/(n − 1)) · Σ_{i=1}^{n} (x_i − x̄)² ]", "Độ lệch chuẩn hiệu chỉnh (Sample Standard Deviation), phản ánh mức độ phân tán/jitter."),
    eq("(4.3)", "eq_median_p95", "Median = x_{((n+1)/2)} ,   P95 = percentile_{95}(x)", "Trung vị và phân vị thứ 95; phù hợp hơn Mean khi dữ liệu độ trễ mạng/BLE có giá trị ngoại lai (skewed)."),
    eq("(4.4)", "eq_mae", "MAE = (1/n) · Σ_{i=1}^{n} |ŷ_i − y_i|", "Sai số tuyệt đối trung bình (Mean Absolute Error), dùng đánh giá sai số vị trí hoặc tốc độ (đơn vị m hoặc km/h)."),
    eq("(4.5)", "eq_rmse", "RMSE = √[ (1/n) · Σ_{i=1}^{n} (ŷ_i − y_i)² ]", "Căn bậc hai sai số bình phương trung bình; nhạy hơn với các sai số lớn bất thường."),
    eq("(4.6)", "eq_sr", "Tỷ lệ thành công (%) = (N_thành_công / N_tổng) × 100%", "Dùng cho tỷ lệ kết nối BLE, tìm kiếm, tính tuyến, chụp/tải ảnh SD thành công."),
    eq("(4.7)", "eq_plr", "Tỷ lệ mất gói ứng dụng (%) = (N_gửi − N_nhận_hợp_lệ) / N_gửi × 100%", "Đo bằng trường sequence trong NavPacket hoặc chỉ số idx/tot trong luồng TAPS 0x60/0x61."),

    h2("4.5. Tổng hợp các sự cố kỹ thuật đã chẩn đoán từ lịch sử phát triển"),
    table(
        "Bảng 4.3: Các sự cố kỹ thuật thực tế đã xác định nguyên nhân gốc và xử lý trong mã nguồn",
        ["STT", "Hiện tượng", "Nguyên nhân gốc", "Giải pháp đã triển khai (commit)"],
        [
            ["1", "BLE tự ngắt sau 25–35 s", "Service Changed indication không được xác nhận khiến NimBLE đóng kết nối.", "Công bố GATT revision 1 lần; xóa đúng bit value_changed CCCD peer."],
            ["2", "Hết dung lượng đĩa khi build ESP", "Build cache mặc định trên /tmp tmpfs (1,6 GB).", "Chuyển sang ~/.cache/waydial-esp-build trên NVMe."],
            ["3", "Thẻ MicroSD 128 GB không gắn kết", "esp-idf-svc 0.54.2 drive_path_from(0) trả về mảng [0,0] rỗng.", "Gọi trực tiếp sys::esp_vfs_fat_sdmmc_mount() (40ffc09)."],
            ["4", "ESP32 treo / rớt BLE khi chụp ảnh SD", "miniz_oxide::deflate cấp phát ~150 KB trên stack luồng 16 KB.", "Viết compress_zlib_low_stack (<1 KB stack), nâng stack 24 KB (e0d5fbb)."],
            ["5", "Ghi ảnh báo ENOENT (errno=2)", "std::fs::create_dir_all và tệp chấm .probe lỗi trên VFS FatFs.", "Dùng POSIX VFS trực tiếp + probe.tmp 8.3 + dự phòng /sdcard/ (8fa1157)."],
            ["6", "Tốn pin khi đỗ xe rảnh", "Đèn nền và JD9853 luôn hoạt động 100% thời gian.", "Thêm Sleep (BL=0 + DISPOFF/SLPIN) + DoubleTapWake (8fa1157)."],
        ]
    ),

    h2("4.6. Kết quả mô phỏng phần mềm có thể tái lập & biểu mẫu nghiệm thu phần cứng"),
    p("Để kiểm chứng mô hình toán học và chuẩn bị trước cho giai đoạn nghiệm thu thực địa, đồ án xây dựng kịch bản mô phỏng tái lập được tại 04_ma_nguon_sinh_bao_cao/run_host_simulation.py (hạt giống cố định seed = 2026). Báo cáo gắn nhãn minh bạch [Mô phỏng] cho các kết quả chạy trên máy chủ x86_64 và để ô trống sạch (……) cho các đại lượng điện/ngoài trời bắt buộc phải đo bằng thiết bị vật lý thật."),
    table(
        "Bảng 4.4: Kết quả mô phỏng hiệu năng BLE/đồ họa (seed=2026) và ô ghi đo dòng thực tế",
        ["Chỉ tiêu", "Điều kiện / Mô hình", "Số mẫu n", "Mean / Median", "Std / P95", "Loại số liệu"],
        [
            ["Độ trễ đầu cuối NavPacket (ms)", "conn_int=15±3 ms, proc=4–8 ms", "n = 500", "21,81 / 21,24", "3,87 / 31,57", "[Mô phỏng]"],
            ["Thời gian tải ảnh SD 15 KB (ms)", "DLE 244 B (64 gói), pace 12 ms", "n = 30", "894,5 / 893,5", "5,9 / 903,3", "[Mô phỏng]"],
            ["Thông lượng BLE ảnh SD (KB/s)", "DLE 244 B (238 B tải hữu ích)", "n = 30", "16,38 / 16,39", "0,11 / 16,52", "[Mô phỏng]"],
            ["FPS khung đầy đủ (172×320)", "SPI2 40 MHz, render 10–18 ms", "n = 60", "45,42 / 45,42", "— / 45,42", "[Mô phỏng / trần SPI]"],
            ["FPS vẽ vùng dirty_rows 60%", "SPI2 40 MHz, partial DMA", "n = 60", "74,39 / 75,70", "2,34 / 75,70", "[Mô phỏng]"],
            ["Thời gian nén zlib UI host (ms)", "172×320 RGB565 dải ngang (L1)", "n = 30", "0,091 / 0,076", "0,048 / 0,178", "[Đo host x86_64]"],
            ["Thời gian phục hồi kết nối BLE (ms)", "Backoff 400/1000 ms + handshake", "n = 30", "1.735,4 / 1.582,9", "460,1 / 2.743,1", "[Mô phỏng]"],
            ["Dòng tiêu thụ Hoạt động (mA)", "USB Power Meter, sáng 50%/100%", "n ≥ 5", "…… / ……", "…… / ……", "Cần đo vật lý"],
            ["Dòng tiêu thụ chế độ Ngủ (mA)", "BL=0 + DISPOFF/SLPIN", "n ≥ 5", "…… / ……", "…… / ……", "Cần đo vật lý"],
        ]
    ),
    table(
        "Bảng 4.5: Kết quả mô phỏng sai số định vị / tái định tuyến (seed=2026) và ô ghi đo ngoài trời",
        ["Chỉ tiêu", "Điều kiện / Mô hình", "Số mẫu n", "Median / P95", "MAE / RMSE", "Loại số liệu"],
        [
            ["Sai số vị trí GNSS (m)", "Nhiễu Gauss σ=6 m quanh VKU, lọc ≤35 m", "n = 100", "8,13 / 15,82", "8,53 / 9,48", "[Mô phỏng]"],
            ["Độ trễ tái định tuyến (s)", "3 mẫu GPS lệch (1 Hz) + API 0,7–1,9 s", "n = 30", "4,38 / 4,78", "Mean: 4,33 s", "[Mô phỏng]"],
            ["Thời gian bắt GPS ≤ 35 m (s)", "Khởi động lạnh / ấm ngoài trời", "n ≥ 10", "…… / ……", "—", "Cần đo ngoài trời"],
            ["Thời gian tìm kiếm địa điểm (ms)", "Photon / Nominatim (không hit LRU)", "n ≥ 20", "…… / ……", "—", "Cần đo mạng 4G"],
            ["Thời gian tính tuyến xe máy (ms)", "Valhalla / OSRM / OSM DE", "n ≥ 20", "…… / ……", "—", "Cần đo mạng 4G"],
        ]
    ),
    note("Khẳng định trung thực khoa học: Tất cả giá trị gắn nhãn [Mô phỏng] được sinh tự động bằng run_host_simulation.py (seed=2026) phục vụ kiểm chứng mô hình toán học và giới hạn lý thuyết. Chúng KHÔNG thay thế cho kết quả đo thực tế trên bo mạch ESP32-S3, điện thoại Android và đường trường ngoài trời."),

    h2("4.7. Kết luận Chương 4"),
    p("Kiểm thử tự động trên máy chủ xác nhận 80/80 ca Rust, 4/4 bộ kiểm thử Java và 13/13 ca Python không phụ thuộc PIL đều đạt yêu cầu (riêng test_port.py báo thiếu Pillow trên Python hệ thống). Các giới hạn lý thuyết và bộ biểu mẫu đo đạc trống tạo nền tảng khách quan, minh bạch cho quá trình nghiệm thu phần cứng thực địa."),

    # KẾT LUẬN VÀ HƯỚNG PHÁT TRIỂN
    h1("KẾT LUẬN VÀ HƯỚNG PHÁT TRIỂN"),
    h2("1. Kết luận"),
    p("Đồ án đã hoàn thành thiết kế, triển khai và rà soát học thuật cho hệ thống hiển thị dẫn đường xe máy thông minh MotoHUD kết nối giữa ứng dụng Android (Java 8, API 26–34) và bo mạch Waveshare ESP32-S3-Touch-LCD-1.47 (Rust, ESP-IDF v5.5.3, NimBLE 5.0). Những kết quả cốt lõi gồm:"),
    bullet("Xây dựng kiến trúc hai nút bất đối xứng hoàn chỉnh không bật Wi-Fi AP, bảo toàn định danh giao thức WayDial và chữ ký số OTA ECDSA P-256 + SHA-256."),
    bullet("Hoàn thiện 32 lớp Java (13.092 LOC) hỗ trợ dẫn đường xe máy độc lập (Valhalla + đua dự phòng OSRM/OSM DE + TTS Việt) và 20 tệp Rust (11.561 LOC) dựng hình gốc 172×320 RGB565 trên SPI2 DMA 40 MHz."),
    bullet("Giải quyết tận gốc các vấn đề tầng thấp quan trọng (Service Changed timeout trên NimBLE, lỗi drive_path_from trong esp-idf-svc 0.54.2, tràn stack ~150 KB của miniz_oxide::deflate, lỗi ENOENT VFS FatFs và chế độ ngủ phần cứng SLPIN đánh thức chạm 2 lần)."),
    bullet("Hoàn thiện bộ tài liệu rà soát học thuật, 12 sơ đồ vector mới, 25 công thức toán học đánh số theo chương và kiểm thử máy chủ minh bạch."),
    h2("2. Hạn chế còn tồn tại"),
    bullet("Phụ thuộc Internet khi tính tuyến đường mới hoặc di chuyển ngoài vùng đệm bản đồ 256 tile."),
    bullet("Bo mạch LCD147 không có pin cúc áo RTC rời nên đồng hồ độc lập phải khởi từ mốc lưu NVS gần nhất sau khi mất nguồn."),
    bullet("Chưa có bộ lọc Kalman và chưa thu thập đủ số liệu đo lường thực địa (dòng tiêu thụ mA, độ trễ đầu cuối, FPS thực tế ngoài trời) bằng thiết bị đo chuyên dụng cho phiên bản 9566854."),
    bullet("Phát hiện chênh lệch nhỏ giữa docs/BOARD_LCD147.md (32 MHz) và firmware/src/main.rs (40 MHz), cùng việc test_port.py thiếu thư viện Pillow trên Python 3.14 hệ thống."),
    h2("3. Hướng phát triển trong tương lai"),
    bullet("Tích hợp bản đồ vector ngoại tuyến trên thẻ MicroSD 128 GB để hoạt động khi mất sóng di động."),
    bullet("Thử nghiệm bộ lọc Kalman tuyến tính/EKF kết hợp dữ liệu IMU để làm mượt tốc độ và hướng khi đi qua hầm/hẻm hẹp."),
    bullet("Kích hoạt Light Sleep kết hợp ngắt phần cứng GPIO48 (CONFIG_PM_ENABLE) để giảm sâu công suất tiêu thụ khi chạy pin rời."),
    bullet("Thiết kế vỏ bảo vệ chống nước/bụi (IP65), ngàm giảm chấn gắn ghi-đông và hoàn tất đo đạc thực nghiệm đầy đủ theo KE_HOACH_THUC_NGHIEM.md."),
]
