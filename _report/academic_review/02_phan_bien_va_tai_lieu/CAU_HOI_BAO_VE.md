# 52 CÂU HỎI PHẢN BIỆN & TRẢ LỜI (DỰA TRÊN MÃ NGUỒN MOTOHUD)

## A. Tổng quan, Đóng góp & Liêm chính học thuật (1–8)
1. **Đề tài kế thừa những gì từ WayDial?**
   Kế thừa từ commit `d9211cacb11d8e0f59bf99541e8723a627fef786` (MIT): định danh BLE UUID (`9e4d0001`, `8a7e0001`), khung `NavPacket` 20 B, giao thức HLP/1, kiến trúc OTA ECDSA P-256 + SHA-256 và khung NimBLE cơ bản (`LICENSE`, `GHI-CONG.md`).
2. **Đóng góp mới nổi bật nhất của sinh viên là gì?**
   Dẫn đường xe máy độc lập trên Android (Valhalla + đua dự phòng OSRM/OSM DE), dựng hình gốc 172×320 RGB565, hộp đen MicroSD SDMMC 4-bit dùng POSIX VFS + DMA nội 4 KB (khắc phục lỗi `esp-idf-svc 0.54.2`), bộ nén zlib RFC 1950/1951 `< 1 KB` stack, thư viện ảnh SD qua BLE, chế độ Ngủ `SLPIN` + `DoubleTapWake`, 6 chủ đề Pro, `DragTimer` và `SimDrive`.
3. **Vì sao không gắn trực tiếp điện thoại lên ghi-đông?**
   Gây quá nhiệt, rung hỏng OIS camera, rủi ro nước mưa, hao pin, khó thao tác khi đeo găng và nguy cơ mất mát khi dừng đèn đỏ.
4. **Vì sao so sánh MotoHUD với Google Maps cần tách nhóm?**
   Google Maps là ứng dụng phần mềm đóng yêu cầu smartphone sẵn có; MotoHUD là nguyên mẫu phần cứng nhúng mở kết nối BLE. Không thể so trực tiếp giá "miễn phí" với chi phí bo mạch.
5. **Đề tài có tự viết thuật toán tìm đường không?**
   Không. Định tuyến chạy trên máy chủ API mở (Valhalla, OSRM, `routing.openstreetmap.de`). Ứng dụng Android chỉ gọi API, đua tuyến dự phòng và thực hiện bám tuyến cục bộ (`DriveRoute.java`).
6. **Vì sao đề tài không dùng Wi-Fi AP trên ESP32?**
   Wi-Fi SoftAP chiếm dụng nhiều SRAM nội, làm tăng tiêu thụ điện và tranh chấp băng tần 2,4 GHz với BLE.
7. **Có được phép phân phối lại `font.dat` gốc WayDial (Arial) không?**
   Không. Do Arial không thuộc MIT, đồ án sinh font mở DejaVu Sans Bold tại máy build bằng `scripts/font_asset.py` (giữ `FONT-LICENSE-DejaVu.txt`).
8. **Số liệu trong báo cáo có phải toàn bộ là đo thực tế không?**
   Không. Báo cáo phân biệt rõ 4 loại: thông số lý thuyết (SPI `45,42 FPS`, Haversine), cấu hình code (`40 MHz`, `MTU 517`), kết quả host test thực chạy (`Rust 80/80`, `Java 4/4`, `Python 13/13`) và bảng thực địa để trống chờ đo thật.

## B. Phần cứng ESP32-S3, SPI, I2C, SDMMC & Năng lượng (9–20)
9. **Vì sao chọn ESP32-S3R8 thay vì ESP32 cũ, STM32H7 hay Pi Zero 2 W?**
   ESP32-S3R8 có 2 nhân LX7 240 MHz, USB-Serial-JTAG nội, Octal PSRAM 8 MB 80 MHz, BLE 5.0 (DLE) và tích hợp sẵn trên bo LCD147 giá rẻ; STM32H7 cần chip BLE rời; Pi Zero 2 W quá tốn pin và dễ hỏng SD khi rút nguồn đột ngột.
10. **Tần số SPI thực tế điều khiển màn hình JD9853 là bao nhiêu?**
    `40 MHz`, Mode 3 (`CPOL=1, CPHA=1`), cấu hình tại `firmware/src/main.rs:116`. (Đã ghi chú tài liệu cũ `docs/BOARD_LCD147.md` còn ghi 32 MHz.)
11. **Vì sao phải cấu hình `display_offset(34, 0)`?**
    IC điều khiển JD9853 có GRAM 240×320 nhưng tấm nền vật lý chỉ hiển thị 172×320 ở chính giữa: `(240 − 172) / 2 = 34` pixel.
12. **Một khung hình RGB565 chiếm bao nhiêu byte và giới hạn FPS lý thuyết là bao nhiêu?**
    `S_frame = 172 × 320 × 2 = 110.080 byte`. Ở 40 MHz, `T_frame_min = 880.640 / 40.000.000 = 22,016 ms` → `FPS_max ≈ 45,42 FPS` (thuần bus SPI).
13. **Kỹ thuật ping-pong DMA 16 KB giải quyết vấn đề gì?**
    Cho phép luồng `lcd-dma` đẩy khung N qua SPI song song trong khi nhân CPU còn lại dựng khung N+1, sau đó hoàn trả bộ đệm qua kênh `recycle_tx`.
14. **Tại sao đèn nền PWM chạy ở tần số 12 kHz (`GPIO46`)?**
    Đủ cao để không nhấp nháy với mắt người và hạn chế sọc ngang trên camera, vẫn tương thích tốt với LEDC Timer0 trên ESP32-S3.
15. **Cảm ứng AXS5106L giao tiếp qua bus nào và xử lý NACK ra sao?**
    I2C0 Fast-Mode 400 kHz (`SDA=42`, `SCL=41`), địa chỉ `0x63`, đọc 14 byte từ thanh ghi `0x01`. Driver tự luân chuyển giữa giao dịch tách STOP và Repeated-START khi gặp NACK (`main.rs:546–548`).
16. **Vai trò của điện trở kéo lên trên bus I2C?**
    Do SDA/SCL là cực máng hở (open-drain), điện trở kéo lên đưa đường dây về mức cao khi không có thiết bị nào kéo xuống mức thấp.
17. **Vì sao phải đặt bộ đệm DMA SDMMC 4 KB trong SRAM nội thay vì PSRAM?**
    Bộ điều khiển DMA ngoại vi SDMMC trên ESP32-S3 yêu cầu bộ đệm căn chỉnh 4 byte nằm trong vùng SRAM nội (`MALLOC_CAP_DMA | MALLOC_CAP_INTERNAL`), không truy cập trực tiếp ổn định vào PSRAM.
18. **Lỗi của `esp-idf-svc 0.54.2` khi gắn kết thẻ MicroSD là gì?**
    `Fatfs::drive_path_from(0)` trả về `[0, 0]` (chuỗi rỗng) thay vì `"0:"` và `MountedFatfs::mount()` bỏ qua mã lỗi `f_mount`. Giải pháp là gọi trực tiếp `sys::esp_vfs_fat_sdmmc_mount()`.
19. **Tại sao thẻ MicroSD không bao giờ bị tự format khi lỗi mount?**
    Để bảo vệ dữ liệu sẵn có của người dùng, `format_if_mount_failed` luôn khóa `false` (tuân thủ `AGENTS.md`).
20. **Vì sao thay `miniz_oxide::deflate` bằng `compress_zlib_low_stack`?**
    `miniz_oxide::deflate::CompressorOxide` cấp phát ~150 KB trên stack, làm tràn stack 16 KB của `sd-worker`. Bộ nén Fixed-Huffman LZ77 tự viết dùng `< 1 KB` stack và bảng băm 16 KB trên heap (`trip.rs`).

## C. BLE 5.0, Giao thức & Bảo mật (21–32)
21. **Phân biệt tốc độ PHY BLE với thông lượng tầng ứng dụng?**
    PHY 1/2 Mbps là tốc độ bit vật lý thô. Tầng ứng dụng thấp hơn nhiều do tiêu đề LL/L2CAP/ATT, khoảng nghỉ IFS, gói ACK, connection interval và giãn nhịp `12 ms` ở ứng dụng.
22. **Tại sao `MTU_ATT = 517` không đồng nghĩa với tải 514 B mỗi gói ảnh SD?**
    Firmware chủ động kẹp `.clamp(20, 244)` tại `bluetooth.rs:1362` (khớp 1 PDU DLE 251 B tầng LL) để tránh phân mảnh L2CAP gây rớt gói trên Android 9.
23. **Truyền ảnh zlib 15.000 B cần bao nhiêu gói với MTU 23 so với DLE 244 B?**
    Trừ 6 B tiêu đề chunk ứng dụng: MTU 23 còn 14 B/gói → `⌈15.000/14⌉ = 1.072` gói. DLE 244 còn 238 B/gói → `⌈15.000/238⌉ = 64` gói.
24. **Nguyên nhân gây lỗi BLE tự ngắt sau 25–35 s?**
    Chỉ thị `Service Changed` (Indication) không được xác nhận khiến `ble_gattc_timer` của NimBLE đóng kết nối (`BLE_HS_ETIMEOUT`).
25. **Gói `NavPacket` cơ sở dài bao nhiêu byte và dùng byte order nào?**
    20 byte, thứ tự byte **Little-Endian** (`navigation.rs:178–197`).
26. **Cờ `DEMO` nằm ở bit nào trong byte `B1 (flags)`?**
    **Bit 3** (`DEMO = 8 = 0x08`). Bit 4 là `FROM_PHONE = 16 = 0x10`. (Đã sửa lỗi trong báo cáo gốc!)
27. **Khi nào `NavPacket` bị bộ giải mã Rust từ chối?**
    Khi `version != 1`, `meters > 2.000.000`, `speed_tenths > 2.700`, `excess > 270`, hoặc cờ `WARNING`/`LIMIT`/`GUIDANCE`/`SPEED` mâu thuẫn giá trị (`navigation.rs:202–214`).
28. **Cơ chế xác thực ghép đôi BLE hiện tại là gì?**
    MITM + Passkey 6 chữ số hiển thị trên LCD147 + Bonding lưu NVS (tối đa 8 thiết bị). Mọi đặc tính ghi nhạy cảm yêu cầu `WRITE_ENC | WRITE_AUTHEN`.
29. **Gói OTA `.mnav` được bảo vệ như thế nào?**
    Kèm header 104 byte chứa mã băm SHA-256 và chữ ký ECDSA P-256, kiểm chứng bằng khóa công khai nhúng cứng `ota-public.der`. Tự rollback nếu không gọi `confirm_boot()`.
30. **Kẻ tấn công đọc được Flash vật lý có thể tự ký firmware giả không?**
    Không, vì chỉ **khóa công khai** nằm trong firmware (`ota-public.der`); khóa bí mật không bao giờ lưu trên thiết bị hay commit vào Git.
31. **Android 8–13 gặp lỗi TLS khi gọi Valhalla/OSRM thì xử lý ra sao?**
    Dùng Google Conscrypt 2.10.0 kết hợp 6 chứng chỉ gốc Mozilla (`routing_roots.pem`) ghim đúng 3 tên miền định tuyến trong `routing_security.xml`, vẫn giữ `usesCleartextTraffic="false"`.
32. **Có lỗ hổng Path Traversal khi tải/xóa ảnh MicroSD qua BLE không?**
    Không, firmware kiểm tra tên tệp qua hàm danh sách trắng `is_safe_shot_name()` trong `trip.rs` trước khi ghép đường dẫn POSIX.

## D. Android, Định vị, Bản đồ & Thuật toán (33–45)
33. **Android có dùng MVVM hay Kotlin Coroutines không?**
    Không. Toàn bộ là Java 8 thuần Android SDK (32 lớp, 13.092 LOC), chạy bất đồng bộ bằng luồng nền và `Handler`/hàng đợi tuần tự.
34. **Vì sao `NavigationService` chạy được khi khóa màn hình?**
    Khai báo `foregroundServiceType="location|connectedDevice"`, `stopWithTask="false"` và giữ `PARTIAL_WAKE_LOCK` để cập nhật nhịp 250 ms.
35. **Bộ lọc chất lượng GPS trong `NavEngine.java` dùng các ngưỡng nào?**
    Tuổi mẫu `≤ 5.000 ms`, sai số `0 < accuracy ≤ 35 m`, vận tốc `0 ≤ speed ≤ 75 m/s` (270 km/h), `speedAccuracy ∈ [0, 2,5] m/s`.
36. **Công thức tính khoảng cách địa lý trong mã nguồn là gì?**
    Haversine với bán kính Trái Đất trung bình `R = 6.371.008,8 m` (`NavEngine.java:8, 55`).
37. **Vì sao cần công thức `shortArc()` khi nội suy góc quay?**
    Tránh việc góc nhảy từ `359°` sang `1°` bị xoay ngược `358°`. `Math.atan2(Math.sin(a), Math.cos(a))` đưa độ lệch về `(−π, π]`.
38. **Phép chiếu Web Mercator bị giới hạn vĩ độ nào?**
    Khoảng `±85,0511°` do hàm `ln(tan(φ) + 1/cos(φ))` tiến ra vô cực tại hai cực.
39. **Một mảnh bản đồ HUD (`MapPatch`) có kích thước và zoom bao nhiêu?**
    `448 × 448 px`, `ZOOM = 14`, tỷ lệ `1 m/px`, `LEAD_METERS = 90 m`, nén zlib gửi qua đặc tính `9e4d0007`.
40. **Cơ chế đua tuyến `DriveApi.raceRoutes()` hoạt động thế nào?**
    Ưu tiên gửi Valhalla (mô hình `motorcycle`); nếu sau `700 ms` chưa trả về thì gửi song song sang OSRM/OSM DE làm dự phòng.
41. **Sự khác nhau giữa thuật toán trên máy chủ và trên điện thoại?**
    Valhalla/OSRM dùng phân cấp đồ thị (CH/CRP/MLD) trên máy chủ; điện thoại chỉ gọi HTTPS API và thực hiện route snapping trực giao cục bộ.
42. **Làm sao tránh tái định tuyến liên tục do nhiễu GPS?**
    Áp dụng hysteresis: yêu cầu **3 mẫu GPS hợp lệ liên tiếp** nằm ngoài hành lang tuyến mới kích hoạt gọi lại bộ định tuyến.
43. **MotoHUD có dùng bộ lọc Kalman không?**
    Chưa. Báo cáo trình bày Kalman (1960) như phương pháp tham khảo lý thuyết và hướng phát triển tương lai.
44. **Backoff kết nối lại BLE trên Android được cấu hình ra sao?**
    `RECONNECT = {400, 1.000, 2.000, 4.000, 8.000, 30.000} ms`; reset về mức 0 sau `60.000 ms` ổn định (`BlePolicy.java`).
45. **Làm sao cô lập dữ liệu mô phỏng (`SimDrive`) khỏi ODO thật?**
    Mọi gói mô phỏng gắn bit cờ `DEMO` (`0x08`); `trip.rs` kiểm tra cờ này trước khi cộng dồn ODO hay ghi kỷ lục `DragTimer`.

## E. Rust, Kiểm thử & Thực nghiệm (46–52)
46. **Firmware chạy Rust bare-metal (`esp-hal`) hay ESP-IDF?**
    Chạy **Rust trên ESP-IDF v5.5.3 + FreeRTOS** (không dùng `esp-hal` hay Embassy async).
47. **Ưu điểm lớn nhất của Rust trong đồ án này là gì?**
    An toàn bộ nhớ không GC tại thời điểm biên dịch, ép xử lý lỗi qua `Result/Option`, và tách `lib.rs` để chạy **80 unit tests trên x86_64 chỉ trong ~1 s**.
48. **Vì sao `test_port.py` báo lỗi trong lượt kiểm thử này?**
    Do Python 3.14 hệ thống chưa cài thư viện `PIL` (Pillow) mà `scripts/font_asset.py` yêu cầu. 13/13 ca Python còn lại đều đạt PASS.
49. **Làm sao kiểm chứng giao diện 172×320 mà không cần nạp board?**
    Chạy test Rust với biến môi trường `WAYDIAL_PREVIEW` để xuất bộ đệm khung hình RGB565 ra tệp ảnh PPM.
50. **Cơ chế `DoubleTapWake` hoạt động với ngưỡng nào?**
    Cửa sổ thời gian giữa 2 chạm `40–650 ms`, khoảng cách `≤ 76 px` trong không gian logic `240×240`. Khi ngủ, polling giãn `42 ms` và tăng tốc `10 ms` ngay sau chạm thứ nhất (`touch.rs`, `main.rs`).
51. **Vì sao đồng hồ độc lập sai giờ nếu rút nguồn lâu?**
    Bo mạch LCD147 không có pin cúc áo RTC rời; khi khởi động lại thiết bị nạp mốc giờ gần nhất lưu trong NVS (`clk_epoch`) cho tới khi BLE đồng bộ lại từ điện thoại.
52. **Cần đo những gì tiếp theo để đạt 9–10 điểm trước hội đồng?**
    Thực hiện `KE_HOACH_THUC_NGHIEM.md`: đo dòng mA Hoạt động vs Ngủ, đo FPS thực tế từ log `alive`, đo độ trễ/mất gói BLE `n ≥ 30`, xác nhận chụp/tải ảnh SD không còn `ENOENT` trên bản `9566854` và ghi nhận GPS ngoài trời thật.
