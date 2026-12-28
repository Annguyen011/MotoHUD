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
