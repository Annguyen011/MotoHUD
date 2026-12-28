# -*- coding: utf-8 -*-
"""Natural Vietnamese engineering prose refiner.
Removes stiff AI-sounding filler words and robotic meta-labels while preserving
all technical facts, citations, numbers, UUIDs, file names, and honesty markers.
"""
import re

REPLACEMENTS = [
    ("hoàn toàn độc lập", "tự vận hành được"),
    ("toàn diện và sâu sắc", "khá kỹ"),
    ("toàn diện", "đầy đủ"),
    ("đóng vai trò trung tâm", "giữ vai trò chính"),
    ("đóng vai trò quan trọng", "khá quan trọng"),
    ("mang lại hiệu quả vượt trội", "cho kết quả tốt hơn rõ rệt"),
    ("vượt trội", "tốt hơn"),
    ("liêm chính học thuật", "tính trung thực trong báo cáo"),
    ("minh bạch hóa", "nêu rõ"),
    ("khẳng định trung thực khoa học:", "Trong phạm vi đồ án,"),
    ("Khẳng định trung thực:", "Cần nói rõ:"),
    ("Lưu ý phương pháp luận:", "Lưu ý khi so sánh:"),
    ("Ghi chú minh bạch:", "Ghi chú thêm:"),
    ("Đính chính lỗi học thuật từ báo cáo gốc:", "Hiệu chỉnh so với bản nháp trước:"),
    ("tuyệt đối không", "không"),
    ("hết sức khắt khe", "khá chặt"),
    ("nhằm đảm bảo", "để"),
    ("nhằm bảo đảm", "để"),
    ("nhằm giúp", "để"),
    ("nhằm tránh", "để tránh"),
    ("nhằm giảm", "để giảm"),
    ("nhằm tăng", "để tăng"),
    ("nhằm làm rõ", "để làm rõ"),
    ("một cách rõ ràng", "rõ ràng"),
    ("một cách chính xác", "chính xác"),
    ("một cách khách quan", "khách quan"),
    ("một cách hiệu quả", "hiệu quả"),
    ("trong bối cảnh đó,", "thực tế cho thấy"),
    ("bên cạnh đó,", "ngoài ra,"),
    ("Bên cạnh đó,", "Ngoài ra,"),
    ("không chỉ là ... mà còn", "vừa ... vừa"),
    ("đặc biệt quan trọng", "rất cần thiết"),
    ("là nền tảng vững chắc cho", "làm cơ sở cho"),
    ("mở ra hướng giải quyết tối ưu", "là một hướng phù hợp"),
    ("tối ưu sâu", "tối ưu"),
    ("tối đa hóa", "tăng tối đa"),
    ("đảm bảo độ tin cậy cao", "giữ hoạt động ổn định"),
    ("giải quyết triệt để", "xử lý dứt điểm"),
    ("xử lý triệt để", "xử lý dứt điểm"),
    ("khắc phục triệt để", "khắc phục dứt điểm"),
    ("mẫu số liệu thực tế thật", "mẫu đo thật"),
]


def naturalize(text: str) -> str:
    if not text:
        return text
    out = text
    for old, new in REPLACEMENTS:
        out = out.replace(old, new)
    # Clean occasional double spaces
    out = re.sub(r"  +", " ", out).strip()
    return out
