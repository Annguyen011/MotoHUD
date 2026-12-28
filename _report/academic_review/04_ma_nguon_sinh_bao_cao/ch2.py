# -*- coding: utf-8 -*-
"""Chương 2: Cơ sở lý thuyết (12 mục chuyên sâu 2.1 → 2.12 + công thức OMML + kết luận chương)."""
from report_data import h1, h2, h3, p, bullet, eq, table, note, code

BLOCKS = [
    h1("CHƯƠNG 2: CƠ SỞ LÝ THUYẾT"),
    p("Chương này xây dựng nền tảng lý thuyết chuyên sâu cho toàn bộ hệ thống MotoHUD, bám sát các công nghệ và thuật toán thực tế đang chạy trong mã nguồn. Thay vì liệt kê thông số rời rạc từ datasheet, mỗi phần trình bày nguyên lý hoạt động, kiến trúc, mô hình toán học, ưu/nhược điểm, lý do lựa chọn và mối liên hệ trực tiếp với bài toán hiển thị dẫn đường xe máy trên ESP32-S3 và Android."),

    # 2.1
    h2("2.1. Tổng quan hệ thống nhúng và phân chia tác vụ"),
    p("Hệ thống nhúng (embedded system) là hệ thống tính toán được tích hợp bên trong một thiết bị vật lý nhằm thực hiện một tập chức năng chuyên biệt dưới các ràng buộc chặt chẽ về bộ nhớ, năng lượng, kích thước và độ tin cậy. Trong MotoHUD, thiết bị gắn ghi-đông ESP32-S3-Touch-LCD-1.47 là một hệ thống nhúng tài nguyên giới hạn (512 KB SRAM nội, không có hệ điều hành đa dụng đầy đủ như Linux) phối hợp với điện thoại Android có năng lực xử lý cao hơn."),
    p("Về đặc tính thời gian thực, MotoHUD là hệ thống thời gian thực mềm (soft real-time): việc trễ một khung hình đồ họa vài mili-giây hoặc chậm một gói tin BLE không gây hỏng hóc vật lý ngay lập tức như hệ thời gian thực cứng (hard real-time, ví dụ bộ điều khiển túi khí hay phanh ABS), nhưng làm giảm trải nghiệm quan sát và tăng độ trễ phản ứng của người lái. Bốn chỉ tiêu chất lượng cốt lõi gồm: độ trễ đầu cuối (end-to-end latency), thông lượng dữ liệu (throughput), độ rung thời gian giữa các khung hình/gói tin (jitter) và thời hạn hoàn thành (deadline, ví dụ gói dẫn đường gửi mỗi 250 ms và hết hạn sau 3.500 ms tại navigation.rs)."),
    p("Theo nguyên lý đồng thiết kế phần cứng – phần mềm (hardware/software co-design), hệ thống phân chia tải theo thế mạnh từng nút: smartphone đảm nhận GNSS, kết nối mạng, định tuyến, tải mảnh bản đồ vector và TTS; vi điều khiển đảm nhận dựng hình gốc 172×320, truyền SPI DMA tốc độ cao, quét cảm ứng I2C, ghi hộp đen MicroSD và quản lý chế độ ngủ."),

    # 2.2
    h2("2.2. Kiến trúc vi điều khiển ESP32-S3"),
    p("ESP32-S3R8 là vi điều khiển SoC 32-bit của Espressif Systems [2], [3] sử dụng hai nhân CPU Xtensa LX7 chạy xung nhịp tối đa 240 MHz với kiến trúc đường ống (pipeline) hiệu quả và tập lệnh mở rộng hỗ trợ xử lý dữ liệu mảng/vector (SIMD). So với ESP32 truyền thống (nhân LX6), ESP32-S3 bổ sung USB-Serial-JTAG tích hợp trực tiếp trên chân GPIO19/20, nâng hỗ trợ RAM ngoài lên Octal PSRAM tốc độ cao (80 MHz) và cải thiện bộ thu phát BLE 5.0 (hỗ trợ DLE và các chế độ PHY mở rộng)."),
    p("Kiến trúc bộ nhớ của ESP32-S3 mang tính phân tầng rõ rệt: (1) SRAM nội (~512 KB, truy cập nhanh, bắt buộc dùng cho ngăn xếp tác vụ cốt lõi, bảng ngắt và bộ đệm DMA SDMMC/SPI); (2) Flash QIO gắn ngoài 16 MB (lưu bootloader, bảng phân vùng, hai khe firmware OTA 4 MiB và phân vùng ffat); (3) Octal PSRAM 8 MB (bộ đệm khung hình kép, bộ đệm mảnh bản đồ 448×448, bảng giải nén); (4) bộ nhớ đệm (Cache) giúp CPU truy cập Flash và PSRAM hiệu quả hơn nhưng vẫn chịu độ trễ lớn hơn SRAM nội."),
    p("Cần phân biệt rành mạch khả năng phần cứng lý thuyết với tài nguyên thực tế do firmware cấu hình (firmware/sdkconfig.defaults): firmware tắt Wi-Fi và Bluedroid để dành SRAM nội cho Apache NimBLE; đặt CONFIG_SPIRAM_MALLOC_ALWAYSINTERNAL = 4096 và CONFIG_SPIRAM_MALLOC_RESERVE_INTERNAL = 32768 để tránh tràn RAM nội khi cấp phát lớn."),
    table(
        "Bảng 2.1: So sánh lựa chọn phần cứng ESP32-S3 với các nền tảng thay thế",
        ["Tiêu chí", "ESP32 (cũ, LX6)", "ESP32-S3R8 (chọn)", "STM32H7 (ví dụ H743)", "Raspberry Pi Zero 2 W"],
        [
            ["CPU & Xung nhịp", "2× LX6 @ 240 MHz", "2× LX7 @ 240 MHz", "Cortex-M7 @ 480 MHz", "4× Cortex-A53 @ 1 GHz"],
            ["RAM & Bộ nhớ ngoài", "520 KB SRAM, QSPI PSRAM", "512 KB SRAM, 8 MB Octal PSRAM", "1 MB SRAM (thường không kèm Flash lớn)", "512 MB LPDDR2 (Linux)"],
            ["Vô tuyến tích hợp", "Wi-Fi + BT 4.2/BLE", "Wi-Fi + BLE 5.0 (DLE)", "Không tích hợp sẵn BLE", "Wi-Fi + BT 4.2/BLE"],
            ["Đồ họa & USB gốc", "Cần cầu UART rời", "USB-Serial-JTAG nội, LCD147 sẵn", "LTDC mạnh nhưng cần mạch phụ", "Mạnh (GPU), nhưng khởi động chậm"],
            ["Công suất & Hệ sinh thái", "Thấp, Bluedroid nặng", "Thấp, Rust + ESP-IDF + NimBLE tốt", "Rất thấp, chi phí BOM BLE cao", "Cao hơn nhiều, cần tắt nguồn sạch"],
            ["Lý do chọn / loại", "Loại: thiếu USB gốc & Octal PSRAM", "Chọn: cân bằng giá, BLE 5.0, màn 1.47\" tích hợp", "Loại: phải ghép chip BLE rời", "Loại: quá dư năng lực, tốn pin, rủi ro hỏng SD khi rút nguồn"],
        ]
    ),

    # 2.3
    h2("2.3. Cơ sở lý thuyết Bluetooth Low Energy (BLE 5.0)"),
    p("Bluetooth Low Energy [6] vận hành trên băng tần ISM 2,4 GHz (40 kênh rộng 2 MHz, gồm 3 kênh quảng bá 37, 38, 39 và 37 kênh dữ liệu). Ngăn xếp BLE gồm hai phần lớn giao tiếp qua HCI (Host Controller Interface): Controller (Physical Layer – PHY và Link Layer – LL) và Host (L2CAP, Security Manager Protocol – SMP, ATT, GATT và GAP)."),
    bullet("Mô hình vai trò (GAP): ESP32-S3 đóng vai trò Peripheral (quảng bá Advertising chu kỳ 20–40 ms, cấu hình min_interval=32, max_interval=64 theo đơn vị 0,625 ms trong bluetooth.rs) và GATT Server. Điện thoại Android đóng vai trò Central (quét Scanning, khởi tạo kết nối) và GATT Client."),
    bullet("Tổ chức dữ liệu (GATT/ATT): Dữ liệu được tổ chức thành Service → Characteristic → Descriptor, mỗi thành phần được định danh bởi UUID 16-bit chuẩn hoặc 128-bit tùy biến (trong MotoHUD là dịch vụ WayDial 9e4d0001-... và HLP 8a7e0001-...). Descriptor CCCD (0x2902) cho phép Client bật/tắt Notification hoặc Indication."),
    bullet("Tham số kết nối: Connection Interval (T_conn, từ 7,5 ms đến 4 s, bước 1,25 ms) quyết định tần suất đánh thức trao đổi dữ liệu; Peripheral/Slave Latency cho phép thiết bị ngoại vi bỏ qua một số sự kiện kết nối khi không có dữ liệu để tiết kiệm pin; Supervision Timeout (bước 10 ms) xác định thời gian tối đa không nhận gói hợp lệ trước khi xem là mất kết nối."),
    bullet("ATT MTU và DLE: Mặc định BLE sử dụng MTU_ATT = 23 byte. Khi bật thương lượng MTU (MotoHUD yêu cầu 517 byte) và Data Length Extension (DLE, khung dữ liệu tầng LL tới 251 byte gồm 4 byte tiêu đề L2CAP nên còn tối đa 247 byte ở tầng ATT và 244 byte tải hữu ích sau khi trừ 3 byte tiêu đề ATT Opcode + Handle), dữ liệu lớn giảm mạnh số lần phân mảnh."),
    bullet("Cơ chế ghi và thông báo: Write Request (có xác nhận ACK ở tầng ATT) bảo đảm tuần tự nhưng chậm hơn Write Command (không chờ ACK ứng dụng). Tương tự, Notification (Server đẩy không chờ xác nhận) nhanh hơn Indication (chờ xác nhận Confirmation; chính Indication của Service Changed từng gây timeout 25–35 s trên NimBLE nếu peer không phản hồi)."),
    p("Mô hình toán học tính kích thước tải hữu ích tầng ATT, số lượng gói phân mảnh, thông lượng hiệu dụng và thời gian truyền lý thuyết:"),
    eq("(2.1)", "eq_ble_patt", "P_ATT = MTU_ATT − 3  [byte]", "Trong đó: P_ATT là tải hữu ích tối đa trên một PDU thông báo/ghi ATT (byte); MTU_ATT là kích thước đơn vị truyền tối đa tầng ATT sau thương lượng (byte); 3 byte dành cho Opcode (1 B) và Attribute Handle (2 B)."),
    eq("(2.2)", "eq_ble_n", "N = ⌈ S / P_hữu_ích ⌉  [gói]", "Trong đó: N là số gói phân mảnh cần truyền; S là tổng kích thước dữ liệu cần gửi (byte); P_hữu_ích là số byte dữ liệu thực trên mỗi gói sau khi trừ thêm tiêu đề ứng dụng (nếu có)."),
    eq("(2.3)", "eq_ble_tput", "Throughput = D_hữu_ích / T  [byte/s hoặc bit/s]", "Trong đó: D_hữu_ích là tổng số byte dữ liệu ứng dụng nhận thành công không lỗi trong khoảng thời gian đo T (giây)."),
    eq("(2.4)", "eq_ble_time", "T_truyền = S / R_hữu_ích  [s]", "Trong đó: T_truyền là thời gian truyền ước tính (giây); R_hữu_ích là thông lượng ứng dụng đạt được thực tế (byte/s)."),
    p("Ví dụ tính toán thực tế từ mã nguồn MotoHUD (phân biệt rõ MTU 23 so với MTU 247/517 và lưu ý rằng tốc độ PHY 1 Mbps hoặc 2 Mbps KHÔNG bằng tốc độ tầng ứng dụng do tiêu đề gói, khoảng nghỉ IFS, ACK và độ trễ ứng dụng):"),
    bullet("Khi chưa nâng MTU (MTU_ATT = 23): P_ATT = 23 − 3 = 20 byte. Để truyền một ảnh chụp màn hình 172×320 nén zlib điển hình khoảng S = 15.000 byte kèm tiêu đề chia mảnh 6 byte ([kind, id, idx(u16), tot(u16)] trong trip.rs), phần dữ liệu mỗi gói chỉ còn P_hữu_ích = 20 − 6 = 14 byte → N = ⌈15.000 / 14⌉ = 1.072 gói."),
    bullet("Khi thương lượng MTU cao nhưng firmware chủ động giới hạn 1 PDU DLE (bluetooth.rs:1362: clamp(20, 244)): P_ATT = 244 byte (khớp MTU_ATT = 247), P_hữu_ích = 244 − 6 = 238 byte → N = ⌈15.000 / 238⌉ = 64 gói. Với nhịp giãn 12 ms/gói nhằm tránh tràn hàng đợi Notify trên Android 9, thời gian truyền tối thiểu theo cơ chế pacing là ≈ 63 × 0,012 s ≈ 0,76 s (chưa tính các gói bị xếp hàng hoặc thử lại). Điều này chứng minh MTU 247 hoặc 517 KHÔNG tự động đồng nghĩa với đạt thông lượng cực đại của tầng PHY."),

    # 2.4
    h2("2.4. Cơ sở lý thuyết giao tiếp SPI và I2C"),
    p("SPI (Serial Peripheral Interface) là giao tiếp nối tiếp đồng bộ toàn song công tốc độ cao gồm 4 tín hiệu chính: SCLK (xung nhịp do Master phát), MOSI (dữ liệu Master → Slave), MISO (dữ liệu Slave → Master, không dùng cho LCD chỉ ghi trong MotoHUD) và CS (Chip Select mức thấp). Chế độ SPI được xác định bởi cực tính xung nhịp CPOL và pha lấy mẫu CPHA. Trong firmware/src/main.rs, màn hình JD9853 vận hành ở SPI2 Mode 3 (CPOL = 1, CPHA = 1: xung nhịp nghỉ ở mức cao, lấy mẫu ở cạnh lên) tại tần số f_SPI = 40 MHz với chân điều khiển dữ liệu/lệnh DC (GPIO45) và bộ đệm DMA tĩnh 16 KB."),
    p("I2C (Inter-Integrated Circuit) là chuẩn giao tiếp nối tiếp đồng bộ hai dây bán song công: SDA (dữ liệu) và SCL (xung nhịp), đều hoạt động ở chế độ cực máng hở (open-drain) nên bắt buộc phải có điện trở kéo lên (pull-up resistor) để đưa đường dây về mức logic cao khi không bị kéo xuống. Mỗi giao dịch bắt đầu bằng điều kiện START, gửi địa chỉ 7-bit (AXS5106L có địa chỉ 0x63), bit đọc/ghi và chờ bit xác nhận ACK/NACK từ Slave. Trong main.rs, I2C0 chạy Fast-Mode 400 kHz trên GPIO42/41, đọc 14 byte từ thanh ghi 0x01; driver hỗ trợ luân chuyển giữa giao dịch tách STOP và Repeated-START khi gặp NACK."),
    p("Phân tích băng thông hiển thị lý thuyết cho màn hình màu 16-bit RGB565 (W = 172, H = 320, BPP = 16 bit/pixel, f_SPI = 40 MHz = 40 × 10⁶ bit/s):"),
    eq("(2.5)", "eq_spi_sframe", "S_frame = (W × H × BPP) / 8  [byte]", "Trong đó: W = 172 px, H = 320 px, BPP = 16 bit/pixel → S_frame = (172 × 320 × 16) / 8 = 110.080 byte (≈ 107,5 KiB)."),
    eq("(2.6)", "eq_spi_tmin", "T_frame_min = (W × H × BPP) / f_SPI  [s]", "Với f_SPI = 40 MHz, thời gian truyền lý thuyết thuần (chưa tính lệnh đặt cửa sổ MIPI DCS 0x2A/0x2B/0x2C và chia gói DMA): T_frame_min = 880.640 / (40 × 10⁶) = 0,022016 s = 22,016 ms."),
    eq("(2.7)", "eq_spi_fps", "FPS_max = 1 / T_frame_min  [FPS]", "Giới hạn tốc độ khung hình lý thuyết khi vẽ toàn màn hình ở 40 MHz là FPS_max = 1 / 0,022016 ≈ 45,42 FPS. (Tham khảo: nếu ở 32 MHz như ghi chú cũ trong BOARD_LCD147.md, T_frame_min = 27,52 ms và FPS_max ≈ 36,34 FPS.)"),
    note("Phân biệt rõ: 45,42 FPS là giới hạn trên thuần truyền bus SPI lý thuyết cho toàn khung hình. Tốc độ FPS thực tế phụ thuộc thời gian dựng hình CPU, độ rộng dải dòng thay đổi (dirty_rows) và đồng bộ BLE; khi chỉ cập nhật một vùng nhỏ (partial rendering), tốc độ cục bộ có thể cao hơn, ngược lại khi dựng phối cảnh 3D nặng sẽ thấp hơn giới hạn bus."),

    # 2.5
    h2("2.5. Lý thuyết đồ họa thời gian thực và biến đổi tọa độ 2D"),
    p("Trên vi điều khiển không có GPU chuyên dụng, quy trình hiển thị 2D/giả 3D gồm các khái niệm cốt lõi: (1) Framebuffer (mảng bộ nhớ chứa giá trị màu RGB565 cho từng điểm ảnh: 5 bit Đỏ [15:11], 6 bit Lục [10:5], 5 bit Lam [4:0]); (2) Double Buffering và kỹ thuật Ping-Pong DMA (cpu dựng khung N+1 trong khi DMA đang đẩy khung N qua SPI nhằm triệt tiêu xé hình/nhấp nháy); (3) Partial Rendering theo vùng dòng thay đổi (dirty_rows trong screen.rs/main.rs) giảm lưu lượng SPI; (4) Rasterization và Clipping (chỉ vẽ các điểm nằm trong khung cửa sổ 172×320)."),
    p("Để chiếu bản đồ quanh người lái và xoay theo hướng di chuyển (heading-up), tọa độ điểm (x, y) được biến đổi trong tọa độ đồng nhất 2D bằng tích các ma trận tịnh tiến T(t_x, t_y), phép quay R(θ) và phép co giãn S(s_x, s_y):"),
    eq("(2.8)", "eq_2d_matrix", "[x', y', 1]^T = T(t_x, t_y) · R(θ) · S(s_x, s_y) · [x, y, 1]^T", "Trong đó R(θ) = [[cos θ, −sin θ, 0], [sin θ, cos θ, 0], [0, 0, 1]] xoay bản đồ quanh vị trí xe để hướng tuyến luôn hướng thẳng lên trên màn hình."),
    p("Do gói tin GPS/BLE đến rời rạc (ví dụ mỗi 250–1.000 ms), việc cập nhật trực tiếp sẽ tạo cảm giác giật khi xe vào cua. MotoHUD áp dụng nội suy tuyến tính cho độ dịch nhỏ và nội suy góc quay theo cung ngắn nhất (shortest arc) để tránh xoay ngược 350° khi đi qua biên 0°/360°:"),
    eq("(2.9)", "eq_lerp", "P(t) = (1 − t)·P_0 + t·P_1 ,   t ∈ [0, 1]", "Nội suy tuyến tính giữa hai trạng thái vị trí P_0 và P_1 theo tham số chuẩn hóa t."),
    eq("(2.10)", "eq_short_arc", "Δθ = atan2(sin(θ_1 − θ_0), cos(θ_1 − θ_0))", "Công thức tính độ lệch góc theo đường ngắn nhất trong (−π, π], được triển khai trực tiếp trong NavEngine.shortArc() (Java) và bằng phép trừ wrapping_sub ép kiểu i16 trên đơn vị 1/65.536 vòng trong navigation.rs (Rust)."),
    p("Lưu ý đối chiếu mã nguồn: firmware/src/navigation.rs còn giới hạn thời gian chuyển tiếp góc ease_ms trong đoạn [180, 800] ms để tránh hiện tượng vọt lố (overshoot) hoặc đảo chiều khi xe rẽ liên tiếp, và chỉ trộn hiệu chỉnh GPS khi bình phương khoảng cách dịch ≤ 144 px² (12 px) trong cùng một mảnh bản đồ."),

    # 2.6
    h2("2.6. Cơ sở lý thuyết định vị GPS/GNSS và mô hình Haversine"),
    p("Hệ thống vệ tinh dẫn đường toàn cầu (GNSS, trong đó GPS là chòm vệ tinh phổ biến nhất) xác định vị trí máy thu thông qua phép đo khoảng cách giả (pseudorange) từ tối thiểu bốn vệ tinh (ba ẩn tọa độ x, y, z và một ẩn độ lệch đồng hồ máy thu) bằng phương pháp giao hội khoảng cách (trilateration). Vị trí thu được biểu diễn trên hệ trắc địa chuẩn WGS84 dưới dạng vĩ độ φ và kinh độ λ."),
    p("Trong môi trường đô thị, tín hiệu vệ tinh chịu nhiều nguồn sai số như phản xạ đa đường (multipath từ nhà cao tầng), che khuất tầng đối lưu/tầng điện ly và sai số hình học chòm vệ tinh. Trên Android, lớp Location tích hợp dữ liệu GNSS cùng định vị hỗ trợ mạng/Wi-Fi (khác với máy thu GNSS thuần độc lập). Vì vậy, MotoHUD áp dụng bộ lọc chất lượng nghiêm ngặt trong NavEngine.java: tuổi mẫu ≤ 5.000 ms, sai số ngang 0 < accuracy ≤ 35 m, vận tốc 0 ≤ v ≤ 75 m/s (270 km/h) và sai số tốc độ ≤ 2,5 m/s."),
    p("Để tính khoảng cách mặt cầu giữa hai tọa độ (φ_1, λ_1) và (φ_2, λ_2) tính bằng radian trên Trái Đất bán kính trung bình R = 6.371.008,8 m (NavEngine.EARTH_METERS), đồ án sử dụng công thức Haversine:"),
    eq("(2.11)", "eq_hav_a", "a = sin²(Δφ/2) + cos(φ_1)·cos(φ_2)·sin²(Δλ/2)", "Trong đó Δφ = φ_2 − φ_1 và Δλ = λ_2 − λ_1 (đơn vị: radian)."),
    eq("(2.12)", "eq_hav_c", "c = 2·atan2(√a, √(1 − a))", "Góc ở tâm (radian) giữa hai điểm trên mặt cầu đơn vị."),
    eq("(2.13)", "eq_hav_d", "d = R · c  [m]", "Khoảng cách đường chim bay (m) với R = 6.371.008,8 m."),
    p("Ví dụ minh họa có thể kiểm chứng: xét hai điểm gần nhau tại Đà Nẵng, P_1 = (15,97500° N, 108,25200° E) và P_2 = (15,97590° N, 108,25290° E). Khi đổi sang radian: Δφ ≈ 1,5708 × 10⁻⁵ rad, Δλ ≈ 1,5708 × 10⁻⁵ rad, cos(φ_1) ≈ 0,96138. Ta có a ≈ 1,1858 × 10⁻¹⁰, c ≈ 2,1779 × 10⁻⁵ rad, suy ra d = 6.371.008,8 × 2,1779 × 10⁻⁵ ≈ 138,8 m."),

    # 2.7
    h2("2.7. Cơ sở lý thuyết bản đồ số và phép chiếu Web Mercator"),
    p("Hệ thống thông tin địa lý (GIS) tổ chức dữ liệu không gian theo các lớp (đường bộ, sông ngòi, công trình, địa danh). Dữ liệu nguồn mở OpenStreetMap (OSM) [21] cung cấp đồ thị đường bộ toàn cầu theo giấy phép ODbL 1.0. Hai cách biểu diễn bản đồ phổ biến là Raster Map (ảnh điểm PNG/JPEG cố định theo từng mức zoom) và Vector Map (ví dụ Mapbox Vector Tile – MVT 2.1 [22] nén Protobuf, lưu hình học vector nên xoay/phóng mượt và dung lượng nhỏ hơn). MotoHUD sử dụng OpenFreeMap cung cấp mảnh vector MVT để dựng bản đồ OLED trên điện thoại và mảnh chỉ mục 448×448 cho ESP32."),
    p("Phép chiếu Web Mercator (EPSG:3857) biến đổi kinh độ λ và vĩ độ φ (độ) thành chỉ số mảnh (tile) ở mức phóng đại z (quy ước 2^z × 2^z mảnh trên toàn cầu, mỗi mảnh tiêu chuẩn 256 hoặc 512 px; tại MapPatch.java: z = 14, SIZE = 448 px, 1 m/px). Công thức thực thi trực tiếp trong MapPatch.java:"),
    eq("(2.14)", "eq_merc_x", "x_tile = ((λ + 180) / 360) · 2^z", "Kinh độ λ ∈ [−180°, 180°]."),
    eq("(2.15)", "eq_merc_y", "y_tile = (1 − ln(tan(φ_r) + 1/cos(φ_r)) / π) / 2 · 2^z", "Trong đó φ_r = φ · π / 180. Do hàm tan(φ_r) và 1/cos(φ_r) tiến ra vô cực ở hai cực, Web Mercator bị giới hạn vĩ độ trong khoảng ≈ ±85,0511°."),
    eq("(2.16)", "eq_merc_scale", "px_per_tile = (40.075.016,686 / 2^z) · cos(φ_r) / MPP", "Độ phân giải mét/pixel thay đổi theo cos(φ_r); với chu vi xích đạo 40.075.016,686 m, z = 14 và MPP = 1 m/px (MapPatch.java)."),
    p("Cần phân biệt rõ ba dịch vụ độc lập: dịch vụ bản đồ (OpenFreeMap MVT), dịch vụ tìm kiếm địa điểm/geocoding (Photon, Nominatim) và dịch vụ định tuyến (Valhalla, OSRM). Ngoài ra, quá trình gắn tọa độ GPS nhiễu vào mạng đường bộ (map matching) có thể tiếp cận bằng mô hình xác suất như Hidden Markov Model (HMM) của Newson & Krumm [13] trên máy chủ; trên ứng dụng MotoHUD, bài toán bám tuyến đơn giản hơn được giải quyết bằng chiếu trực giao (route snapping) lên đoạn polyline tuyến đã chọn có xét góc hướng lái."),

    # 2.8
    h2("2.8. Cơ sở lý thuyết thuật toán tìm đường"),
    p("Mạng lưới đường bộ được mô hình hóa thành đồ thị có hướng và có trọng số G = (V, E), trong đó V là tập giao lộ (đỉnh), E là tập đoạn đường (cạnh) và hàm chi phí w: E → ℝ⁺ phản ánh thời gian di chuyển, chiều dài hoặc hệ số ưu tiên phương tiện (ví dụ mô hình chi phí motorcycle của Valhalla tránh đường cao tốc)."),
    p("Hai thuật toán cổ điển là Dijkstra (1959) [10] và A* (Hart, Nilsson & Raphael, 1968) [11]. Dijkstra mở rộng đỉnh theo thứ tự chi phí g(n) nhỏ nhất từ điểm xuất phát; A* bổ sung hàm heuristic chấp nhận được h(n) (ví dụ khoảng cách Haversine đến đích) để hướng tìm kiếm theo hàm đánh giá:"),
    eq("(2.17)", "eq_astar", "f(n) = g(n) + h(n)", "Trong đó g(n) là chi phí thực tế từ đỉnh xuất phát đến n, và h(n) là ước lượng chi phí không vượt quá thực tế từ n đến đích."),
    code("Thuật toán A* (mã giả minh họa):\n  open ← {s}; g[s] ← 0; f[s] ← h(s)\n  while open ≠ ∅:\n      u ← argmin_{v ∈ open} f[v]\n      if u = t: return reconstruct_path(parent, t)\n      remove u from open\n      for each edge (u, v) ∈ E with cost w(u, v):\n          cand ← g[u] + w(u, v)\n          if cand < g[v]:\n              parent[v] ← u; g[v] ← cand; f[v] ← cand + h(v)\n              add v to open"),
    p("Ví dụ đồ thị nhỏ 4 đỉnh (S → A: 2, S → B: 5, A → C: 2, B → C: 1, A → B: 1, h = 0 suy biến về Dijkstra): bắt đầu tại S (g=0); mở rộng A (g=2) và B (g=5); qua A cập nhật B xuống g = 2+1 = 3 và C = 2+2 = 4; qua B cập nhật C = 3+1 = 4 (không nhỏ hơn nên giữ nguyên). Tuyến tối ưu là S → A → C với tổng chi phí 4."),
    p("Trên đồ thị đường bộ quy mô quốc gia (hàng chục triệu đỉnh), Dijkstra/A* thuần quá chậm cho truy vấn thời gian thực. Do đó các máy chủ định tuyến hiện đại sử dụng kỹ thuật tiền xử lý phân cấp: Contraction Hierarchies (CH, Geisberger et al., 2008) [14] được dùng trong OSRM (Luxen & Vetter, 2011) [15], và Customizable Route Planning / Multi-Level Dijkstra (CRP/MLD, Delling et al., 2017) [16]."),
    table(
        "Bảng 2.2: So sánh các thuật toán và động cơ tìm đường (áp dụng với heap nhị phân)",
        ["Thuật toán / Hệ thống", "Độ phức tạp truy vấn", "Tiền xử lý / Bộ nhớ", "Đặc điểm & Phạm vi trong MotoHUD"],
        [
            ["Dijkstra [10]", "O((|V|+|E|) log |V|)", "Không cần / O(|V|)", "Bảo đảm tối ưu với w ≥ 0; cơ sở lý thuyết."],
            ["A* [11]", "Tốt hơn Dijkstra khi h(n) chặt", "Không cần / O(|V|)", "Tối ưu nếu h(n) chấp nhận được (admissible)."],
            ["CH / OSRM [14], [15]", "Rất nhanh (vài ms nhờ shortcut)", "Tiền xử lý nặng / cao hơn", "Chạy trên máy chủ OSRM/OSM DE (dự phòng)."],
            ["CRP / MLD [16]", "Nhanh, hỗ trợ đổi trọng số động", "Phân vùng đồ thị + pha customize", "Phù hợp giao thông thời gian thực trên server."],
            ["Valhalla [23]", "Truy vấn theo ô phân cấp (tile)", "Linh hoạt nhiều costing model", "Máy chủ chính định tuyến xe máy (API HTTPS)."],
        ]
    ),
    note("Khẳng định trung thực: Sinh viên KHÔNG tự triển khai thuật toán tìm đường trên Android hay ESP32-S3. Toàn bộ việc tính tuyến được thực hiện trên các máy chủ mở (Valhalla, OSRM, routing.openstreetmap.de) thông qua API HTTPS; ứng dụng Android chỉ gửi yêu cầu, đua dự phòng và thực hiện bám tuyến cục bộ."),

    # 2.9
    h2("2.9. Xử lý, lọc dữ liệu định vị và cơ chế Hysteresis"),
    p("Dữ liệu GPS thô trên điện thoại luôn chứa nhiễu ngẫu nhiên và hiện tượng trôi vị trí khi đứng yên. Ba phương pháp làm mượt phổ biến gồm: (1) Trung bình trượt (Moving Average – trọng số đều trên W mẫu gần nhất); (2) Trung bình trượt hàm mũ (Exponential Moving Average – EMA); và (3) Bộ lọc Kalman (1960) [12] ước lượng trạng thái tối ưu theo mô hình tuyến tính động học và hiệp phương sai nhiễu."),
    eq("(2.18)", "eq_ema", "y(k) = α · x(k) + (1 − α) · y(k − 1) ,   α ∈ (0, 1]", "Trong đó x(k) là giá trị đo tại bước k, y(k) là giá trị đã lọc, α càng nhỏ thì đường càng mượt nhưng độ trễ đáp ứng càng lớn."),
    p("Đối chiếu mã nguồn thực tế: MotoHUD hiện KHÔNG triển khai bộ lọc Kalman trên Android hoặc ESP32-S3 (được ghi nhận là phương pháp tham khảo / hướng phát triển tương lai). Thay vào đó, mã nguồn áp dụng: lọc ngưỡng cứng chất lượng GPS (≤ 35 m, ≤ 5 s), chiếu bám tuyến có xét góc hướng lái khi v ≥ 2,2 m/s (DriveRoute.java), cơ chế chống dao động (hysteresis) yêu cầu 3 mẫu hợp lệ liên tiếp lệch hành lang trước khi kích hoạt tái định tuyến nhằm tránh tính lại tuyến liên tục do nhiễu đơn lẻ, và cơ chế bảo vệ nhiệt có trễ (hysteresis trong ThermalGuard của trip.rs)."),

    # 2.10
    h2("2.10. Kiến trúc ứng dụng Android"),
    p("Ứng dụng MotoHUD (vn.waydial.app, Java 8, minSdk 26, targetSdk 34) được xây dựng thuần Android SDK [19], không sử dụng Kotlin Coroutines, MVVM hay Repository Pattern — báo cáo tuân thủ nguyên tắc chỉ mô tả đúng kiến trúc thực tế trong mã nguồn:"),
    bullet("Activity Lifecycle: Một MainActivity duy nhất (singleTask) điều phối 3 tab chính (Trang chính, Bản đồ, Cài đặt) và các trang con trượt mượt."),
    bullet("Foreground Service: NavigationService khai báo foregroundServiceType=\"location|connectedDevice\", stopWithTask=\"false\" và giữ PARTIAL_WAKE_LOCK để không bị Doze Mode ngắt nhịp đồng bộ 250 ms khi người lái khóa màn hình."),
    bullet("BluetoothGatt & đồng bộ hóa luồng: WayDialBle tuần tự hóa toàn bộ lệnh ghi/đọc GATT qua một hàng đợi duy nhất (serialized ATT writer) có giới hạn thời gian WRITE_TIMEOUT_MS = 10.000 ms và giãn cách gói BULK_GAP_MS = 10 ms theo BlePolicy.java để tránh xung đột bất đồng bộ trên ngăn xếp BLE Android."),
    bullet("Quyền truy cập: Áp dụng đặc quyền tối thiểu (ACCESS_FINE_LOCATION, BLUETOOTH_SCAN có cờ neverForLocation, BLUETOOTH_CONNECT, POST_NOTIFICATIONS, không dùng QUERY_ALL_PACKAGES)."),

    # 2.11
    h2("2.11. Lập trình Rust trên hệ thống nhúng"),
    p("Firmware MotoHUD được viết bằng Rust (edition 2021, toolchain esp) chạy trên nền ESP-IDF v5.5.3 và hệ điều hành thời gian thực FreeRTOS (KHÔNG dùng esp-hal bare-metal hay Embassy async). Các đặc tính cốt lõi của Rust [8], [9] mang lại lợi thế lớn cho hệ nhúng:"),
    bullet("Ownership, Borrowing và Lifetime: Kiểm soát quyền sở hữu bộ nhớ và chống tranh chấp dữ liệu (data race) ngay tại thời điểm biên dịch thông qua kiểm tra Send/Sync mà không cần bộ thu gom rác (Garbage Collector – GC), đảm bảo tính xác định thời gian (determinism)."),
    bullet("Xử lý lỗi tường minh: Sử dụng kiểu Result<T, E> và Option<T> buộc lập trình viên xử lý mọi tình huống lỗi ngoại vi (I2C NACK, thẻ SD chưa gắn, gói BLE hỏng) thay vì trả về con trỏ NULL."),
    bullet("Khả năng kiểm thử trên máy chủ (Host-testable): Nhờ crate thư viện lib.rs tách khỏi phụ thuộc esp-idf-svc, 80 bài kiểm thử đơn vị có thể chạy trên Linux x86_64 trong ~1 giây."),
    p("Hạn chế của Rust trên ESP-IDF là thời gian biên dịch lần đầu dài, yêu cầu chuỗi công cụ Xtensa chuyên biệt và đôi khi cần gọi trực tiếp FFI unsafe tới API C (ví dụ esp_vfs_fat_sdmmc_mount để vượt qua lỗi của esp-idf-svc 0.54.2)."),

    # 2.12
    h2("2.12. Cơ sở lý thuyết bảo mật và độ tin cậy"),
    bullet("Bảo mật HTTPS/TLS trên Android: Mọi yêu cầu định tuyến/bản đồ/thời tiết đều tắt HTTP thuần (usesCleartextTraffic=\"false\"). Trên Android 8–13, MotoHUD dùng Google Conscrypt 2.10.0 [20] và ghim 6 chứng chỉ gốc Mozilla (routing_roots.pem) giới hạn đúng 3 tên miền định tuyến trong routing_security.xml."),
    bullet("Bảo mật BLE Pairing & Bonding: Kích hoạt MITM + Passkey 6 chữ số hiển thị trên màn hình LCD147 + Bonding lưu khóa trong NVS; mọi đặc tính ghi dữ liệu nhạy cảm yêu cầu WRITE_ENC | WRITE_AUTHEN."),
    bullet("Tính toàn vẹn OTA: Gói cập nhật .mnav kèm phần đầu 104 byte chứa mã băm SHA-256 [28] và chữ ký số đường cong Elliptic ECDSA P-256 [27], xác minh bằng khóa công khai nhúng cứng ota-public.der trước khi kích hoạt khe ota_1; hỗ trợ tự rollback nếu không gọi confirm_boot()."),
    bullet("Độ tin cậy và phục hồi kết nối: Áp dụng timeout (10 s ghi GATT, 3,5 s hết hạn gói dẫn đường), retry, backoff tăng dần (BlePolicy.RECONNECT = {400, 1.000, 2.000, 4.000, 8.000, 30.000} ms) và đặt lại cấp backoff sau 60 s ổn định."),
    p("Phân tích rủi ro trung thực: (1) Nếu kẻ tấn công có quyền vật lý đọc Flash không bật Flash Encryption/Secure Boot phần cứng, dữ liệu NVS và khóa công khai có thể bị trích xuất (khóa bí mật OTA không nằm trên thiết bị nên không thể tự ký firmware giả); (2) Việc phụ thuộc máy chủ bản đồ/định tuyến công cộng chịu rủi ro gián đoạn dịch vụ hoặc giới hạn tốc độ truy vấn (rate limit); (3) Thẻ MicroSD FAT32 không mã hóa nội dung nên dữ liệu hộp đen CSV có thể được đọc nếu tháo thẻ."),

    h2("2.13. Kết luận Chương 2"),
    p("Chương 2 đã hệ thống hóa 12 mảng cơ sở lý thuyết gắn kết trực tiếp với mã nguồn MotoHUD cùng 18 công thức toán học (2.1)–(2.18) và ví dụ tính toán có thể kiểm chứng. Mọi ranh giới giữa phần đã triển khai, phần sử dụng API ngoài và phần tham khảo đều được phân tách rành mạch. Chương 3 sẽ trình bày chi tiết phân tích, thiết kế kiến trúc, sơ đồ UML, cấu trúc gói tin byte-by-byte và quyết định đánh đổi thiết kế."),
]
