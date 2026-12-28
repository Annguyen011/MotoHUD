# Tiến độ nâng cấp báo cáo đồ án MotoHUD

Cập nhật gần nhất: 2026-12-28 — **ĐÃ SẮP XẾP THƯ MỤC & BỔ SUNG MỤC 3.7 (3 SƠ ĐỒ CHI TIẾT MỚI)**

## Cấu trúc đã tổ chức trong `_report/academic_review/`
- `01_bao_cao_chinh/`:
  - `MotoHUD_BaoCao_HocThuat.docx` (`4,786,614` B | OOXML hợp lệ | 25 OMML | 19 ảnh nhúng | 46 headings | 15 bảng | 18 hình).
  - `MotoHUD_BaoCao_HocThuat.pdf` (`4,185,837` B | `%PDF-1.7` hợp lệ | **43 trang A4**).
- `02_phan_bien_va_tai_lieu/`: 5 tệp Markdown bàn giao (`DANH_SACH_CHINH_SUA.md`, `PHAN_BIEN_HOI_DONG.md`, `CAU_HOI_BAO_VE.md`, `KE_HOACH_THUC_NGHIEM.md`, `TAI_LIEU_THAM_KHAO.md`).
- `03_so_do_va_hinh_anh/`:
  - `svg/`: 15 mã nguồn vector SVG (gồm 3 sơ đồ chi tiết mới: `fig3_15_detailed_block_diagram.svg`, `fig3_16_firmware_main_flowchart.svg`, `fig3_17_sd_worker_flowchart.svg`).
  - `png/`: 19 ảnh PNG độ phân giải cao.
- `04_ma_nguon_sinh_bao_cao/`: toàn bộ script Python sinh báo cáo và sơ đồ (đã cập nhật đường dẫn mới).
- `05_du_lieu_tham_chieu/`: `original_report_text.txt`.
- `README.md`: hướng dẫn cấu trúc thư mục và lệnh dựng lại báo cáo.

## Mục mới bổ sung vào Chương 3
- **Mục 3.7. Thiết kế chi tiết sơ đồ khối phân hệ và lưu đồ hoạt động firmware** (`3.7.1`, `3.7.2`, `3.7.3`) kèm:
  - Hình 3.15: Sơ đồ khối chi tiết các phân hệ & kênh IPC (`Mutex<Link>`, `sync_channel(1)`, DMA 16 KB/4 KB).
  - Hình 3.16: Lưu đồ chi tiết vòng lặp chính firmware (`main.rs`: Sleep/Wake `DISPOFF/SLPIN`, `ThermalGuard` PWM fade, điều nhịp `12/16/24 ms`).
  - Hình 3.17: Lưu đồ chi tiết luồng `sd-worker` (`sdcard.rs`: stack 24 KB, mount 4 cấu hình không format, `probe.tmp`, ghi nguyên tử `stats.tmp → fsync → stats.json`, nén `zlib < 1 KB` stack truyền BLE 244 B DLE).

## Đồng bộ vào báo cáo chính
- [x] Đã sao lưu bản gốc tại `_report/academic_review/05_du_lieu_tham_chieu/Bao_cao_do_an_tot_nghiep_MotoHUD_VN.orig.docx`.
- [x] Đã ghi toàn bộ bản nâng cấp học thuật (`4,786,614` B, 25 OMML, 19 ảnh nhúng, 46 headings, 15 bảng, 18 hình gồm Mục 3.7 với 3 sơ đồ chi tiết mới) trực tiếp vào `/home/an/esp/MotoHUD/_report/Bao_cao_do_an_tot_nghiep_MotoHUD_VN.docx`.

## Cải thiện định lượng thật (không bịa số liệu)
- [x] Bổ sung Bảng 4.2 (đo trực tiếp `ls -lh` cho `waydial-firmware` ELF 3,8 MB, `bootloader.bin` 21 KB, `partition-table.bin` 3,0 KB, APK 4,8M), Bảng 4.2a (ma trận phân mảnh BLE MTU 23 / DLE 244 / MTU 517) và Bảng 4.2b (benchmark thật `zlib` level 1 trên máy chủ cho khung 172×320 RGB565).
- [x] Giữ nguyên các ô `[chưa đo]` trong Bảng 4.4–4.5 cho các phép đo vật lý/thực địa chưa thực hiện trên phần cứng thật.
- [x] Đã đồng bộ lại vào `_report/Bao_cao_do_an_tot_nghiep_MotoHUD_VN.docx`, `MotoHUD_BaoCao_HocThuat.docx` và `MotoHUD_BaoCao_HocThuat.pdf`.

## Mô phỏng phần mềm tái lập (seed=2026)
- [x] Đã thêm `04_ma_nguon_sinh_bao_cao/run_host_simulation.py` (`seed=2026`) và chạy trực tiếp để điền các chỉ tiêu mô phỏng (gắn nhãn `[Mô phỏng]` / `[Đo host x86_64]`) vào Bảng 4.4–4.5.
- [x] Xác nhận còn `0` chuỗi `[chưa đo]` trong `_report/Bao_cao_do_an_tot_nghiep_MotoHUD_VN.docx`. Các đại lượng vật lý/mạng ngoài trời (`mA`, TTFF GPS, thời gian API 4G) để ô ghi chép sạch `……` kèm nhãn `Cần đo vật lý`/`Cần đo ngoài trời`/`Cần đo mạng 4G`.

## Áp dụng đúng form đồ án tốt nghiệp VKU mẫu
- [x] Trang bìa 1: khung viền xanh `#2B6CA3`, gạch chân `ĐIỆN TỬ`, logo VKU, `ĐỒ ÁN TỐT NGHIỆP`, thông tin sinh viên chữ nhãn đậm / giá trị nghiêng.
- [x] Trang bìa 2 (bìa lót): cùng bố cục, không khung viền, không header/footer.
- [x] Header/Footer chuẩn mẫu VKU: đường kẻ ngang mảnh dưới header (tên đề tài nghiêng), đường kẻ ngang mảnh trên footer (trái: `Nguyễn Văn An - 21CE1` nghiêng, phải: số trang La Mã `i, ii, iii...` cho phần đầu và Ả Rập `1, 2, 3...` từ `LỜI MỞ ĐẦU`).
- [x] Bố cục chương chuẩn mẫu: `LỜI MỞ ĐẦU` → `CHƯƠNG 1: CƠ SỞ LÝ THUYẾT` → `CHƯƠNG 2: PHÂN TÍCH VÀ THIẾT KẾ HỆ THỐNG` → `CHƯƠNG 3: TRIỂN KHAI HỆ THỐNG VÀ THỰC NGHIỆM` → `CHƯƠNG 4: KẾT QUẢ VÀ THẢO LUẬN` → `KẾT LUẬN VÀ HƯỚNG PHÁT TRIỂN` → `TÀI LIỆU THAM KHẢO` → `PHỤ LỤC`.
- [x] Bảng kẻ khung đen cổ điển, chữ Times New Roman / Liberation Serif, chú thích in nghiêng, **51 headings, 18 bảng, 19 hình, 25 công thức OMML**, `47` trang PDF.

## Hoàn thiện Mục lục chấm dẫn sẵn & làm tự nhiên văn phong
- [x] Thêm `04_ma_nguon_sinh_bao_cao/humanize.py` làm mượt văn phong tiếng Việt kỹ thuật (giảm từ sáo rỗng, nhãn cứng).
- [x] Tự động đo số trang thật qua pass 1 của `build_pdf.py` → xuất `toc_pages.json`.
- [x] Điền sẵn **90 dòng chấm dẫn (`w:leader="dot"`) kèm số trang thực tế** cho `MỤC LỤC`, `DANH MỤC BẢNG BIỂU` (18 bảng) và `DANH MỤC HÌNH ẢNH` (19 hình) trong cả `.docx` (`UpdateField prompts=0`) lẫn `.pdf` (`50` trang A4).

## Khớp form 1:1 với bản mẫu VKU 67 trang
- [x] Lề trang chuẩn đóng quyển VKU: Trái `3,5 cm`, Phải `2,0 cm`, Trên/Dưới `2,5 cm`; phông **Times New Roman 13 pt**, giãn dòng **1,5**, thụt đầu dòng `1,27 cm`.
- [x] Bìa 1 viền xanh `#2B6CA3` + gạch chân dòng 2 khoa (`ĐIỆN TỬ`) + khối thông tin lệch nhẹ sang phải (nhãn đậm / giá trị nghiêng); Bìa 2 không viền.
- [x] 5 section Word chuẩn xác: Bìa 1 → Bìa 2 → Phần đầu La Mã (`i–x`) → Nội dung chính Ả Rập (`1–42`) → Tài liệu tham khảo & Phụ lục tiếp nối La Mã (`xi–xv`, không đường kẻ/tên SV ở chân trang, đúng hệt trang 64–67 mẫu).
- [x] Mục lục gồm đủ Phần đầu (`i–x`) + H1 + H2 + H3 + Tài liệu tham khảo/Phụ lục (**102 dòng chấm dẫn** điền sẵn số trang từ chạy 2-pass).
- [x] Danh mục từ viết tắt dạng 2 cột **không kẻ khung** (đúng trang 7 mẫu); Danh mục hình ảnh có tiền tố **`Hình X.Y:` đậm nghiêng + tên đậm** (đúng trang 9 mẫu); Phụ lục có **Bảng thông số kỹ thuật phân nhóm** (đúng trang 67 mẫu).
- [x] Tổng: `59` trang PDF (`4,349,037` B), DOCX chính (`4,792,588` B).

## Slide bảo vệ đồ án 12 trang chuẩn form VKU (Tiếng Việt)
- [x] Sinh `04_ma_nguon_sinh_bao_cao/build_slides_vn.py` dựng đúng bộ nhận diện VKU 12 trang 16:9 (banner VKU đầu trang 1 & 12, dải ruy-băng 3 màu Đỏ–Vàng–Xanh dưới đáy mọi slide, tiêu đề xanh dương đậm + vạch 3 màu, tên sinh viên **Nguyễn Văn An – 21CE002 · Lớp 21CE1**).
- [x] Xuất và kiểm chứng:
  - `_report/MotoHUD_Slide_BaoVe_VN.pptx` và `01_bao_cao_chinh/MotoHUD_Slide_BaoVe_VN.pptx` (`5,243,095` B | OOXML hợp lệ | 12 slides 16:9).
  - `01_bao_cao_chinh/MotoHUD_Slide_BaoVe_VN.pdf` (`3,310,650` B | `%PDF-1.7` | 12 slides | `/MediaBox [ 0 0 1280 720 ]`).
