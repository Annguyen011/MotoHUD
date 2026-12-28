# Cấu trúc thư mục `_report/academic_review/`

Thư mục được sắp xếp theo 5 nhóm rõ ràng để dễ tra cứu và bảo trì:

- `01_bao_cao_chinh/`: Bản báo cáo học thuật hoàn chỉnh (`MotoHUD_BaoCao_HocThuat.docx` và `MotoHUD_BaoCao_HocThuat.pdf`).
- `02_phan_bien_va_tai_lieu/`: Các tài liệu Markdown bàn giao (`DANH_SACH_CHINH_SUA.md`, `PHAN_BIEN_HOI_DONG.md`, `CAU_HOI_BAO_VE.md`, `KE_HOACH_THUC_NGHIEM.md`, `TAI_LIEU_THAM_KHAO.md`).
- `03_so_do_va_hinh_anh/`:
  - `svg/`: 15 mã nguồn sơ đồ vector SVG (chỉnh sửa được, gồm 3 sơ đồ chi tiết mới: `fig3_15_detailed_block_diagram.svg`, `fig3_16_firmware_main_flowchart.svg`, `fig3_17_sd_worker_flowchart.svg`).
  - `png/`: 19 ảnh PNG độ phân giải cao (15 sơ đồ mới + 4 ảnh gốc trích xuất từ báo cáo cũ).
- `04_ma_nguon_sinh_bao_cao/`: Script Python sinh sơ đồ và dựng báo cáo (`report_data.py`, `ch1.py`–`ch4.py`, `generate_diagrams.py`, `generate_extra_diagrams.py`, `build_docx.py`, `build_pdf.py`).
- `05_du_lieu_tham_chieu/`: Văn bản trích xuất từ báo cáo gốc (`original_report_text.txt`).
- `PROGRESS.md`: Nhật ký tiến độ thực hiện.

## Lệnh dựng lại báo cáo
```bash
python3 _report/academic_review/04_ma_nguon_sinh_bao_cao/generate_extra_diagrams.py
python3 _report/academic_review/04_ma_nguon_sinh_bao_cao/build_docx.py
python3 _report/academic_review/04_ma_nguon_sinh_bao_cao/build_pdf.py
```
