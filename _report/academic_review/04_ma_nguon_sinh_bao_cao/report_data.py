# -*- coding: utf-8 -*-
"""Structured academic content model for MotoHUD graduation thesis report.
All technical claims, UUIDs, constants, byte layouts, and test outputs are
verified directly against the repository at commit 9566854 (2026-12-28).
"""

META = {
    "university": "TRƯỜNG ĐẠI HỌC CÔNG NGHỆ THÔNG TIN VÀ TRUYỀN THÔNG VIỆT - HÀN",
    "faculty": "KHOA KỸ THUẬT MÁY TÍNH VÀ ĐIỆN TỬ",
    "doc_type": "ĐỒ ÁN TỐT NGHIỆP",
    "title": "NGHIÊN CỨU VÀ PHÁT TRIỂN HỆ THỐNG HIỂN THỊ DẪN ĐƯỜNG XE MÁY THÔNG MINH MOTOHUD TRÊN NỀN TẢNG ESP32-S3 VÀ ANDROID QUA BLUETOOTH LOW ENERGY",
    "student": "Nguyễn Văn An",
    "student_id": "21CE002",
    "class_name": "21CE1",
    "major": "Công nghệ Kỹ thuật Máy tính",
    "specialty": "Công nghệ Kỹ thuật Máy tính",
    "advisor": "",
    "location_date": "Đà Nẵng – 06/2026",
    "commit": "9566854",
    "upstream_commit": "d9211cacb11d8e0f59bf99541e8723a627fef786",
}

DECLARATION_PARAS = [
    'Tôi xin cam đoan báo cáo đồ án tốt nghiệp với đề tài "Nghiên cứu và phát triển hệ thống hiển thị dẫn đường xe máy thông minh MotoHUD trên nền tảng ESP32-S3 và Android qua Bluetooth Low Energy" là công trình nghiên cứu và triển khai nghiêm túc do chính tôi thực hiện tại Khoa Kỹ thuật Máy tính và Điện tử – Trường Đại học Công nghệ Thông tin và Truyền thông Việt - Hàn (VKU).',
    'Các thành phần kế thừa từ dự án mã nguồn mở WayDial (giấy phép MIT) cùng các thư viện, bộ dữ liệu bản đồ mở (ESP-IDF, Rust crates, Conscrypt, OpenStreetMap, OpenFreeMap, Valhalla, OSRM, Photon) đều được trích dẫn minh bạch nguồn gốc và tuân thủ đầy đủ điều khoản bản quyền. Toàn bộ số liệu biên dịch, kết quả kiểm thử tự động trên máy chủ, ảnh kết xuất trực tiếp từ firmware và phân định phạm vi kiểm định phần cứng trong báo cáo đều trung thực, chính xác và không sao chép trái phép từ bất kỳ công trình nào khác.',
    'Tôi xin chịu hoàn toàn trách nhiệm trước Hội đồng chấm đồ án tốt nghiệp và Nhà trường về tính trung thực của nội dung trình bày trong báo cáo này.',
]

ACK_PARAS = [
    'Để hoàn thành đồ án tốt nghiệp này, em xin bày tỏ lòng biết ơn chân thành tới Ban Giám hiệu cùng toàn thể quý Thầy, Cô Khoa Kỹ thuật Máy tính và Điện tử – Trường Đại học Công nghệ Thông tin và Truyền thông Việt - Hàn (VKU), Đại học Đà Nẵng, những người đã tận tâm giảng dạy, trang bị nền tảng kiến thức chuyên môn vững chắc về hệ thống nhúng, kỹ thuật máy tính và phát triển phần mềm trong suốt quá trình học tập tại trường.',
    'Em cũng xin gửi lời cảm ơn sâu sắc tới quý Thầy, Cô đã trực tiếp đóng góp nhiều ý kiến chuyên môn quý báu trong quá trình định hướng, phản biện và hoàn thiện đồ án, cũng như cảm ơn gia đình và bạn bè đã luôn động viên, hỗ trợ kỹ thuật và tạo mọi điều kiện thuận lợi để em triển khai thực nghiệm hệ thống.',
    'Do thời gian thực hiện và kinh nghiệm thực tế còn hạn chế, đồ án chắc chắn không tránh khỏi những thiếu sót nhất định. Em rất mong nhận được những ý kiến đóng góp, nhận xét từ quý Thầy, Cô hội đồng để tiếp tục hoàn thiện và phát triển đề tài tốt hơn nữa. Em xin chân thành cảm ơn!',
]

ABBREVIATIONS = [
    ("AAR", "Android Archive – Gói thư viện Android đóng gói mã Java và thư viện bản địa"),
    ("AIDL", "Android Interface Definition Language – Ngôn ngữ định nghĩa giao diện liên tiến trình"),
    ("API", "Application Programming Interface – Giao diện lập trình ứng dụng"),
    ("APK", "Android Package Kit – Gói cài đặt ứng dụng Android"),
    ("ATT", "Attribute Protocol – Giao thức thuộc tính tầng dữ liệu của BLE"),
    ("BLE", "Bluetooth Low Energy – Công nghệ Bluetooth năng lượng thấp"),
    ("BMP", "Bitmap Image File – Định dạng ảnh điểm không nén"),
    ("CA", "Certificate Authority – Tổ chức cấp phát chứng chỉ số tin cậy"),
    ("CCCD", "Client Characteristic Configuration Descriptor – Bộ mô tả bật/tắt thông báo GATT"),
    ("CH", "Contraction Hierarchies – Kỹ thuật phân cấp co đồ thị tìm đường"),
    ("CPU", "Central Processing Unit – Bộ xử lý trung tâm"),
    ("CRP", "Customizable Route Planning – Phương pháp hoạch định tuyến đường tùy biến"),
    ("CSV", "Comma-Separated Values – Định dạng tệp bảng phân cách bằng dấu phẩy"),
    ("DCS", "Display Command Set – Bộ lệnh điều khiển màn hình chuẩn MIPI"),
    ("DEX", "Dalvik Executable – Định dạng mã byte thực thi trên máy ảo ART"),
    ("DLE", "Data Length Extension – Mở rộng độ dài khung dữ liệu tầng liên kết BLE 4.2+"),
    ("DMA", "Direct Memory Access – Truy cập bộ nhớ trực tiếp không chiếm dụng CPU"),
    ("ECDSA", "Elliptic Curve Digital Signature Algorithm – Chữ ký số đường cong Elliptic"),
    ("EMA", "Exponential Moving Average – Trung bình trượt hàm mũ"),
    ("ESP-IDF", "Espressif IoT Development Framework – Khung phát triển nhúng chính thức của Espressif"),
    ("ETA", "Estimated Time of Arrival – Thời gian dự kiến đến đích"),
    ("FAT32", "File Allocation Table 32-bit – Hệ thống tệp FAT 32-bit"),
    ("FGS", "Foreground Service – Dịch vụ chạy nền ưu tiên cao trên Android"),
    ("FPS", "Frames Per Second – Số khung hình trên giây"),
    ("GAP", "Generic Access Profile – Hồ sơ truy cập chung quảng bá và kết nối BLE"),
    ("GATT", "Generic Attribute Profile – Hồ sơ thuộc tính chung tổ chức dịch vụ BLE"),
    ("GIS", "Geographic Information System – Hệ thống thông tin địa lý"),
    ("GNSS", "Global Navigation Satellite System – Hệ thống vệ tinh dẫn đường toàn cầu"),
    ("GPIO", "General Purpose Input/Output – Chân vào/ra đa năng"),
    ("GPS", "Global Positioning System – Hệ thống định vị toàn cầu của Hoa Kỳ"),
    ("GRAM", "Graphics Random Access Memory – Bộ nhớ đệm đồ họa trong IC màn hình"),
    ("HCI", "Host Controller Interface – Giao diện giữa Host và Controller BLE"),
    ("HLP", "HUD Link Protocol – Giao thức liên kết hiển thị dẫn đường phụ"),
    ("HMM", "Hidden Markov Model – Mô hình Markov ẩn ứng dụng trong khớp bản đồ"),
    ("HUD", "Head-Up Display – Màn hình hiển thị thông tin trên tầm nhìn người lái"),
    ("I2C", "Inter-Integrated Circuit – Chuẩn giao tiếp nối tiếp đồng bộ hai dây"),
    ("IPS", "In-Plane Switching – Công nghệ tấm nền LCD góc nhìn rộng"),
    ("JSON", "JavaScript Object Notation – Định dạng trao đổi dữ liệu văn bản"),
    ("L2CAP", "Logical Link Control and Adaptation Protocol – Giao thức thích ứng liên kết logic"),
    ("LCD", "Liquid Crystal Display – Màn hình tinh thể lỏng"),
    ("LEDC", "LED Control – Ngoại vi điều chế PWM trên ESP32-S3"),
    ("LFN", "Long File Name – Hỗ trợ tên tệp dài trên hệ thống tệp FAT"),
    ("LOC", "Lines of Code – Số dòng mã nguồn"),
    ("LRU", "Least Recently Used – Thuật toán thay thế bộ nhớ đệm ít dùng gần nhất"),
    ("LTO", "Link-Time Optimization – Tối ưu hóa mã máy ở bước liên kết"),
    ("MAE", "Mean Absolute Error – Sai số tuyệt đối trung bình"),
    ("MITM", "Man-In-The-Middle – Tấn công xen giữa trong truyền thông"),
    ("MLD", "Multi-Level Dijkstra – Thuật toán Dijkstra đa mức"),
    ("MTU", "Maximum Transmission Unit – Đơn vị truyền dẫn tối đa tầng ATT"),
    ("MVT", "Mapbox Vector Tile – Định dạng mảnh bản đồ vector nén Protobuf"),
    ("NVS", "Non-Volatile Storage – Phân vùng lưu trữ không bay hơi trong Flash ESP32"),
    ("ODO", "Odometer – Đồng hồ đo tổng quãng đường tích lũy"),
    ("OSRM", "Open Source Routing Machine – Động cơ tìm đường mã nguồn mở"),
    ("OTA", "Over-The-Air – Cập nhật phần mềm từ xa qua kết nối không dây"),
    ("PDU", "Protocol Data Unit – Đơn vị dữ liệu giao thức"),
    ("PSRAM", "Pseudo Static Random Access Memory – Bộ nhớ RAM mở rộng gắn ngoài"),
    ("PTW", "Powered Two-Wheeler – Phương tiện hai bánh gắn động cơ"),
    ("PWM", "Pulse Width Modulation – Điều chế độ rộng xung"),
    ("RGB565", "Định dạng màu 16-bit (5 bit Đỏ, 6 bit Lục, 5 bit Lam)"),
    ("RMSE", "Root Mean Square Error – Căn bậc hai sai số bình phương trung bình"),
    ("SDMMC", "Secure Digital MultiMediaCard – Giao tiếp thẻ nhớ tốc độ cao 1-bit/4-bit"),
    ("SHA-256", "Secure Hash Algorithm 256-bit – Thuật toán băm mật mã 256-bit"),
    ("SI", "Système International d'Unités – Hệ đơn vị đo lường quốc tế"),
    ("SPI", "Serial Peripheral Interface – Giao tiếp ngoại vi nối tiếp tốc độ cao"),
    ("SRAM", "Static Random Access Memory – Bộ nhớ RAM tĩnh tốc độ cao nội chip"),
    ("TLS", "Transport Layer Security – Giao thức bảo mật tầng truyền tải"),
    ("TTS", "Text-To-Speech – Tổng hợp giọng nói từ văn bản"),
    ("UML", "Unified Modeling Language – Ngôn ngữ mô hình hóa thống nhất"),
    ("UUID", "Universally Unique Identifier – Mã định danh duy nhất 128-bit"),
    ("VFS", "Virtual File System – Hệ thống tệp ảo chuẩn POSIX trên ESP-IDF"),
    ("WGS84", "World Geodetic System 1984 – Hệ trắc địa chuẩn dùng cho GPS"),
]

# References verified from official specs and DOIs retrieved during this session
REFERENCES = [
    '[1] World Health Organization (WHO), "Global status report on road safety 2023," Geneva: WHO, Dec. 2023. [Online]. Available: https://www.who.int/publications/i/item/9789240086517',
    '[2] Espressif Systems, "ESP32-S3 Series Datasheet," v1.7, 2024. [Online]. Available: https://www.espressif.com/sites/default/files/documentation/esp32-s3_datasheet_en.pdf',
    '[3] Espressif Systems, "ESP32-S3 Technical Reference Manual," v1.3, 2024. [Online]. Available: https://www.espressif.com/sites/default/files/documentation/esp32-s3_technical_reference_manual_en.pdf',
    '[4] Espressif Systems, "ESP-IDF Programming Guide v5.5.3 – ESP32-S3 (NimBLE Host, SDMMC Host Driver, VFS FAT, OTA)," 2025. [Online]. Available: https://docs.espressif.com/projects/esp-idf/en/v5.5.3/esp32s3/',
    '[5] Waveshare Electronics, "ESP32-S3-Touch-LCD-1.47 Product Wiki & Schematic," 2025. [Online]. Available: https://www.waveshare.com/wiki/ESP32-S3-Touch-LCD-1.47',
    '[6] Bluetooth Special Interest Group (SIG), "Bluetooth Core Specification Version 5.3," Jul. 2021. [Online]. Available: https://www.bluetooth.com/specifications/specs/core-specification-5-3/',
    '[7] trungtranchplay, "WayDial: Embedded Navigation Display Protocol & Reference Implementation (MIT License)," GitHub commit d9211cacb11d8e0f59bf99541e8723a627fef786. [Online]. Available: https://github.com/trungtranchplay/waydial-source',
    '[8] Rust on ESP Community, "The Rust on ESP Book," 2025. [Online]. Available: https://docs.esp-rs.org/book/',
    '[9] Rust Embedded Working Group, "The Embedded Rust Book," 2025. [Online]. Available: https://docs.rust-embedded.org/book/',
    '[10] E. W. Dijkstra, "A note on two problems in connexion with graphs," Numerische Mathematik, vol. 1, pp. 269–271, 1959, doi: 10.1007/BF01386390.',
    '[11] P. E. Hart, N. J. Nilsson, and B. Raphael, "A Formal Basis for the Heuristic Determination of Minimum Cost Paths," IEEE Trans. Systems Science and Cybernetics, vol. SSC-4, no. 2, pp. 100–107, Jul. 1968, doi: 10.1109/TSSC.1968.300136.',
    '[12] R. E. Kálmán, "A New Approach to Linear Filtering and Prediction Problems," Journal of Basic Engineering, vol. 82, no. 1, pp. 35–45, Mar. 1960, doi: 10.1115/1.3662552.',
    '[13] P. Newson and J. Krumm, "Hidden Markov map matching through noise and sparseness," in Proc. 17th ACM SIGSPATIAL Int. Conf. Advances in Geographic Information Systems (GIS \'09), 2009, pp. 336–343, doi: 10.1145/1653771.1653818.',
    '[14] R. Geisberger, P. Sanders, D. Schultes, and D. Delling, "Contraction Hierarchies: Faster and Simpler Hierarchical Routing in Road Networks," in Experimental Algorithms (WEA 2008), LNCS vol. 5038, Springer, pp. 319–333, 2008, doi: 10.1007/978-3-540-68552-4_24.',
    '[15] D. Luxen and C. Vetter, "Real-time routing with OpenStreetMap data," in Proc. 19th ACM SIGSPATIAL Int. Conf. Advances in Geographic Information Systems (GIS \'11), 2011, pp. 513–516, doi: 10.1145/2093973.2094062.',
    '[16] D. Delling, A. V. Goldberg, T. Pajor, and R. F. Werneck, "Customizable Route Planning in Road Networks," Transportation Science, vol. 51, no. 2, pp. 566–591, 2017, doi: 10.1287/trsc.2014.0579.',
    '[17] P. Deutsch and J.-L. Gailly, "ZLIB Compressed Data Format Specification version 3.3," IETF RFC 1950, May 1996. [Online]. Available: https://datatracker.ietf.org/doc/html/rfc1950',
    '[18] P. Deutsch, "DEFLATE Compressed Data Format Specification version 1.3," IETF RFC 1951, May 1996. [Online]. Available: https://datatracker.ietf.org/doc/html/rfc1951',
    '[19] Google LLC, "Android Developers – Bluetooth Low Energy Overview, Foreground Services, Location APIs, and Network Security Configuration," 2025. [Online]. Available: https://developer.android.com/develop/connectivity/bluetooth/ble/ble-overview',
    '[20] Google LLC, "Conscrypt – A Java Security Provider Powered by BoringSSL (Apache 2.0)," v2.10.0. [Online]. Available: https://github.com/google/conscrypt',
    '[21] OpenStreetMap Contributors, "OpenStreetMap Wiki – Slippy map tilenames (Web Mercator) & ODbL 1.0," 2025. [Online]. Available: https://wiki.openstreetmap.org/wiki/Slippy_map_tilenames',
    '[22] Mapbox Inc., "Mapbox Vector Tile Specification 2.1," 2020. [Online]. Available: https://github.com/mapbox/vector-tile-spec',
    '[23] Valhalla Contributors, "Valhalla Open-Source Routing Engine Documentation – Motorcycle Costing Model," FOSSGIS, 2025. [Online]. Available: https://valhalla.github.io/valhalla/',
    '[24] Project OSRM, "Open Source Routing Machine HTTP API Documentation," 2025. [Online]. Available: https://project-osrm.org/docs/v5.24.0/api/',
    '[25] MIPI Alliance, "MIPI Display Command Set (MIPI DCS) Specification," and "mipidsi Rust crate documentation," 2024. [Online]. Available: https://docs.rs/mipidsi/',
    '[26] Object Management Group (OMG), "Unified Modeling Language (UML) Specification," v2.5.1, Dec. 2017. [Online]. Available: https://www.omg.org/spec/UML/',
    '[27] National Institute of Standards and Technology (NIST), "FIPS PUB 186-5: Digital Signature Standard (DSS) – ECDSA P-256," Feb. 2023. [Online]. Available: https://csrc.nist.gov/pubs/fips/186-5/final',
    '[28] National Institute of Standards and Technology (NIST), "FIPS PUB 180-4: Secure Hash Standard (SHS) – SHA-256," Aug. 2015. [Online]. Available: https://csrc.nist.gov/pubs/fips/180-4/upd1/final',
]

# Helper builders for structured document blocks
def h1(text): return {"type": "h1", "text": text}
def h2(text): return {"type": "h2", "text": text}
def h3(text): return {"type": "h3", "text": text}
def p(text): return {"type": "p", "text": text}
def bullet(text): return {"type": "bullet", "text": text}
def eq(label, omml_id, display_text, desc):
    return {"type": "eq", "label": label, "id": omml_id, "text": display_text, "desc": desc}
def table(caption, headers, rows):
    return {"type": "table", "caption": caption, "headers": headers, "rows": rows}
def fig(caption, filename):
    return {"type": "fig", "caption": caption, "file": filename}
def code(text):
    return {"type": "code", "text": text}
def note(text):
    return {"type": "note", "text": text}
