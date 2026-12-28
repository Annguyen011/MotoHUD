# PHẢN BIỆN HỘI ĐỒNG (3 GIẢNG VIÊN) — MOTOHUD

## Đánh giá tổng quan theo tiêu chí hội đồng (thang 10)

| Tiêu chí | Trọng số | Điểm ước tính sau rà soát | Nhận xét ngắn gọn |
|---|---:|---:|---|
| 1. Cơ sở lý thuyết & mô hình toán học | 25% | **8.8 / 10** | Đã bao phủ đầy đủ 12 mảng lý thuyết gắn mã nguồn, 25 công thức OMML có ví dụ kiểm chứng. Điểm trừ: một số công thức phức tạp (ma trận 2D, căn bậc hai, phân số) hiện ở dạng tuyến tính trong `<m:oMath>` thay vì dựng cây `<m:f>`, `<m:rad>`, `<m:sSup>` đầy đủ. |
| 2. Phân tích, thiết kế & tính chính xác mã nguồn | 25% | **9.0 / 10** | 12 sơ đồ vector mới, bảng byte-by-byte chính xác (đã sửa lỗi bit `DEMO`), minh bạch ranh giới kế thừa WayDial. Điểm trừ: `BOARD_LCD147.md` ngoài báo cáo vẫn còn ghi 32 MHz cũ (chưa sửa mã nguồn theo quy tắc). |
| 3. Thực nghiệm, số liệu & phương pháp đánh giá | 25% | **7.8 / 10** | Rất trung thực khi tách rõ kiểm thử máy chủ và để trống bảng đo phần cứng. **Điểm trừ lớn nhất trước khi bảo vệ**: chưa có số liệu đo thực địa/phần cứng thật (dòng tiêu thụ mA, độ trễ đầu cuối, FPS thực tế ngoài trời, sai số GNSS) trên commit `9566854`. |
| 4. Tài liệu tham khảo & liêm chính học thuật | 15% | **9.3 / 10** | 28 nguồn chính thống, có DOI xác thực, phân định rõ nguồn kế thừa MIT/ODbL/CC BY 4.0, không bịa số liệu hay tài liệu. |
| 5. Trình bày, ngôn ngữ & cấu trúc | 10% | **8.7 / 10** | Bố cục 4 chương chuẩn mực, văn phong khách quan, loại bỏ ngôn từ quảng cáo. Dung lượng PDF hiện là 41 trang (ngắn hơn định hướng 70–90 trang nhưng súc tích, không độn lý thuyết vô nghĩa). |
| **Tổng điểm quy đổi** | **100%** | **8.6 / 10** *(có thể đạt 9.2–9.5 sau khi bổ sung số liệu đo thực tế)* | Đủ chất lượng nội dung học thuật cao; yếu tố quyết định để chạm mốc 9–10 điểm là **đo đạc thực nghiệm thật** theo `KE_HOACH_THUC_NGHIEM.md`. |

---

## Phản biện Giảng viên 1: Chuyên gia Hệ thống nhúng & Điện tử
- **Điểm mạnh**: Hiểu sâu phân tầng bộ nhớ ESP32-S3 (SRAM nội vs Octal PSRAM 8 MB, quy tắc DMA 4 KB), tính đúng băng thông SPI 40 MHz (`110.080 B`, `22,016 ms`, `45,42 FPS`), chẩn đoán trúng gốc lỗi `esp-idf-svc 0.54.2` (`drive_path_from(0)`) và tràn stack `miniz_oxide::deflate` (~150 KB).
- **Điểm yếu cần khắc phục trước khi bảo vệ**:
  1. Chưa có **số liệu đo dòng điện thực tế** (mA) bằng USB Power Meter hoặc PPK2 ở chế độ Hoạt động (50%/100% sáng) vs chế độ Ngủ (`BL=0 + SLPIN`).
  2. Chưa đo dạng sóng PWM 12 kHz hoặc xung nhịp SPI 40 MHz thực tế bằng máy hiện sóng / logic analyzer để xác nhận thời gian truyền 1 khung hình thực tế so với `22,016 ms`.
  3. Độ tin cậy cơ khí: chưa đánh giá nhiệt độ bo mạch khi phơi nắng và chưa thiết kế ngàm giảm chấn / chống nước IP65.
- **Câu hỏi khó**: *"Tại sao không bật Light Sleep ngay khi tắt màn hình mà vẫn để CPU chạy vòng chờ 80 ms? Có chắc tiết kiệm được nhiều dòng điện không?"*

## Phản biện Giảng viên 2: Chuyên gia Phần mềm, Thuật toán & Android
- **Điểm mạnh**: Đã minh bạch hóa kiến trúc Java SDK thuần (không bịa MVVM/Coroutines), tách riêng `NavPacket` và `BlePolicy` để kiểm thử tự động trên JDK 21, giải quyết tốt bài toán Android 8–13 thiếu chứng chỉ gốc bằng Conscrypt 2.10 + `routing_security.xml`, có cơ chế chống dao động (hysteresis) 3 mẫu trước khi tái định tuyến.
- **Điểm yếu cần khắc phục trước khi bảo vệ**:
  1. Một số lớp Android khá lớn (`MainActivity.java` 4.447 dòng, `WayDialBle.java` 1.622 dòng, `NavigationService.java` 1.416 dòng) — khó bảo trì và mở rộng nếu không tách nhỏ dần.
  2. `test_port.py` bị lỗi thiếu thư viện `PIL` trên Python hệ thống; nên chuẩn hóa môi trường ảo `venv` / `requirements.txt` cho host tests.
  3. Chưa có bài kiểm thử tự động cho `DriveApi.raceRoutes()` với dữ liệu JSON giả lập timeout/500 từ Valhalla và OSRM.
- **Câu hỏi khó**: *"Nếu đường truyền BLE có `MTU_ATT = 517`, vì sao firmware lại cố tình kẹp ảnh SD xuống 244 byte? Liệu có cách thích ứng động theo từng mẫu điện thoại không?"*

## Phản biện Giảng viên 3: Chuyên gia Nghiên cứu khoa học & Phương pháp thực nghiệm
- **Điểm mạnh**: Liêm chính học thuật rất cao — phân biệt rõ thông số lý thuyết, cấu hình mã nguồn, kết quả host test và phần chưa đo thực nghiệm; không bịa DOI hay tài liệu; giữ nguyên lời cam đoan và sửa lỗi bit cờ `DEMO`.
- **Điểm yếu cần khắc phục trước khi bảo vệ**:
  1. Chưa có tập dữ liệu thực nghiệm `n ≥ 30` để tính `Mean`, `Std`, `Median`, `P95`, `MAE`, `RMSE` thực tế cho độ trễ BLE, sai số GNSS và thời gian định tuyến.
  2. Chưa so sánh định lượng MotoHUD với ít nhất 1 baseline đo được (ví dụ: tốc độ khung hình trước và sau khi bật `dirty_rows`, thời gian truyền ảnh SD với MTU 23 vs DLE 244 B).
  3. Số trang báo cáo (41 trang PDF) cô đọng hơn khung định hướng 70–90 trang; nếu hội đồng của trường yêu cầu dày hơn, cần bổ sung thêm **kết quả đo thực địa, biểu đồ phân bố độ trễ và phân tích chi tiết các ca kiểm thử Rust/Java**.
- **Câu hỏi khó**: *"Trong đồ án này, làm sao hội đồng phân biệt được phần nào là đóng góp kỹ thuật của sinh viên và phần nào là chức năng sẵn có của WayDial cùng thư viện mã nguồn mở?"*
