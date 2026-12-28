# Cấu trúc thư mục `_report/academic_review/`

Thư mục được chia thành **6 ngăn rõ ràng** để tra cứu nhanh khi in ấn và bảo vệ:

- `01_bao_cao_chinh/`: Bản báo cáo đồ án tốt nghiệp hoàn chỉnh theo form VKU (`MotoHUD_BaoCao_HocThuat.docx` — đồng bộ sang `_report/Bao_cao_do_an_tot_nghiep_MotoHUD_VN.docx` — và `MotoHUD_BaoCao_HocThuat.pdf`, 59 trang A4).
- `02_phan_bien_va_tai_lieu/`: 5 tài liệu phản biện & chuẩn bị bảo vệ (`DANH_SACH_CHINH_SUA.md`, `PHAN_BIEN_HOI_DONG.md`, `CAU_HOI_BAO_VE.md` 52 câu, `KE_HOACH_THUC_NGHIEM.md`, `TAI_LIEU_THAM_KHAO.md` 28 nguồn IEEE).
- `03_so_do_va_hinh_anh/`:
  - `svg/`: 15 mã nguồn sơ đồ vector SVG.
  - `png/`: 19 ảnh PNG độ phân giải cao (15 sơ đồ mới + 4 ảnh trích xuất từ bản gốc).
- `04_ma_nguon_sinh_bao_cao/`: Toàn bộ script Python dựng báo cáo Word/PDF, sinh sơ đồ, mô phỏng `seed=2026` và dựng slide (`build_docx.py`, `build_pdf.py`, `build_slides_vn.py`, `run_host_simulation.py`, `humanize.py`, ...).
- `05_du_lieu_tham_chieu/`: Bản sao lưu báo cáo gốc (`Bao_cao_do_an_tot_nghiep_MotoHUD_VN.orig.docx`) và văn bản trích xuất (`original_report_text.txt`).
- `06_slide_va_kich_ban_bao_ve/`:
  - `MotoHUD_Slide_BaoVe_VN.pptx` (PowerPoint 12 slide 16:9 form VKU, đồng bộ sang `_report/MotoHUD_Slide_BaoVe_VN.pptx`).
  - `MotoHUD_Slide_BaoVe_VN.pdf` (Bản trình chiếu PDF 12 slide 16:9).
  - `KICH_BAN_TRINH_BAY_12_SLIDE.md` (Lời thoại & phân bổ thời gian 10–12 phút cho từng slide).
- `PROGRESS.md`: Nhật ký tiến độ thực hiện.
