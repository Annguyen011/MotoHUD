# KẾ HOẠCH THỰC NGHIỆM & HƯỚNG DẪN THU THẬP SỐ LIỆU THỰC TẾ

> **Mục tiêu**: Lấp đầy Bảng 4.4 và Bảng 4.5 trong `MotoHUD_BaoCao_HocThuat.docx` bằng **số liệu đo thật** trên bo mạch Waveshare ESP32-S3-Touch-LCD-1.47 và smartphone Android (commit `9566854`). Tuyệt đối không ước lượng hay bịa số liệu.

## 1. Thiết bị & công cụ cần chuẩn bị
- Bo mạch Waveshare ESP32-S3-Touch-LCD-1.47 gắn thẻ nhớ MicroSD FAT32 (đã sao lưu dữ liệu quan trọng).
- Smartphone Android (ghi rõ hãng, model, phiên bản Android/API).
- Cáp USB Type-C truyền dữ liệu + đồng hồ đo dòng USB (hoặc Power Profiler Kit II).
- Máy trạm Linux chạy `bash scripts/ble-trace.sh /dev/ttyACM0 120` (chỉ đọc, không reset bo).

## 2. Kịch bản đo chi tiết

### Thí nghiệm 1: Kiểm chứng chụp & tải ảnh MicroSD qua BLE
1. Xác nhận đã nạp bản dựng từ commit `9566854` (không xóa NVS).
2. Ghép đôi BLE → mở **Cài đặt → Thư viện ảnh MicroSD**.
3. Thực hiện **n = 10 lần**: bấm **Chụp màn ESP32**, đợi ảnh hiển thị trên điện thoại, ghi:
   - Thời gian từ lúc bấm đến khi tải xong (ms).
   - Kích thước nén zlib (byte) và số gói `idx/tot` từ log serial.
   - Có xuất hiện lỗi `ENOENT` hay ngắt BLE (`GATT=8`) không.
   - Kiểm tra tệp lưu tại `Pictures/MotoHUD/`.

### Thí nghiệm 2: Tốc độ khung hình (FPS) thực tế & RAM/PSRAM
1. Kết nối serial read-only: `bash scripts/dev.sh esp-monitor /dev/ttyACM0`.
2. Ở chế độ Bản đồ 3D (đang nhận dữ liệu Demo hoặc thực tế), thu **n ≥ 60 dòng log** `LCD147 alive ...`:
   - Ghi cột `fps`, `internal`, `psram`, `temp`, `render_ms`, `spi_ms`, `rows`.
   - Tính `Mean`, `Std`, `Median`, `P95` và so sánh với trần lý thuyết SPI 40 MHz (`45,42 FPS`).

### Thí nghiệm 3: Dòng tiêu thụ điện (Hoạt động vs Ngủ)
1. Cấp nguồn bo mạch qua đồng hồ đo dòng USB (tắt serial monitor nếu cần đo độc lập).
2. Đo **n = 5 mẫu ổn định** ở từng trạng thái (chờ ổn định 10 s mỗi trạng thái):
   - Đang chạy, sáng 100%, đã kết nối BLE.
   - Đang chạy, sáng 50%, đã kết nối BLE.
   - Chế độ Ngủ (`BL=0 + DISPOFF/SLPIN`, chờ chạm 2 lần).
3. Kiểm tra độ nhạy `DoubleTapWake` khi chạm tay trần và khi đeo găng (n = 20 lần mỗi loại, ghi tỷ lệ thành công %).

### Thí nghiệm 4: Độ trễ kết nối, phục hồi & tỷ lệ mất gói BLE
1. Đo **n = 10 lần** thời gian từ lúc bấm Kết nối đến khi hiển thị `READY`.
2. Tắt/bật Bluetooth điện thoại 10 lần để đo thời gian tự kết nối lại.
3. Trong phiên dẫn đường 5 phút (`n ≥ 500` gói `NavPacket`), so sánh số `sequence` tăng thêm với số gói nhận được trên ESP32 để tính tỷ lệ mất gói ứng dụng (%).

### Thí nghiệm 5: Định vị GPS, tìm kiếm & định tuyến ngoài trời
> **An toàn**: Thực hiện khi **dừng đỗ an toàn** hoặc có **người ngồi sau thao tác**.
1. Bắt GPS ngoài trời thoáng (`n ≥ 10` lần khởi động ấm/lạnh): ghi thời gian đạt `accuracy ≤ 35 m`.
2. Đối chiếu `n ≥ 30` mẫu GPS tại 1 mốc tọa độ biết trước: tính `MAE` và `RMSE` (m).
3. Tìm kiếm `n = 20` truy vấn mới (không trúng LRU) và tính tuyến `n = 20` cặp điểm trên 4G: ghi `Median`, `P95`, tỷ lệ thành công (%).
4. Chủ động rẽ sang nhánh khác (`n = 10` lần tại đường an toàn): ghi độ trễ phát hiện lệch 3 mẫu và trả tuyến mới (s).

## 3. Mẫu bảng CSV thu thập thô
```csv
exp_id,trial,timestamp,metric_name,value,unit,device_state,notes
E1,1,,sd_shot_download_ms,,ms,BLE_ready,
E2,1,,fps_alive,,fps,Map3D,
E3,1,,current_sleep_ma,,mA,SLPIN_BL0,
E4,1,,ble_reconnect_ms,,ms,BT_toggle,
E5,1,,gps_ttff_35m_s,,s,outdoor_4G,
```
