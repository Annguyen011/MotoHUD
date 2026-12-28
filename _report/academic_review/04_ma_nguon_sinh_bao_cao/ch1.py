# -*- coding: utf-8 -*-
"""Chương 1: Tổng quan đề tài (mục 1.1 → 1.7 + kết luận chương)."""
from report_data import h1, h2, h3, p, bullet, table, fig, note

BLOCKS = [
    h1("CHƯƠNG 1: TỔNG QUAN ĐỀ TÀI"),
    p("Chương này xác lập cơ sở thực tiễn và khoa học cho đề tài MotoHUD. Nội dung bao gồm phân tích tính cấp thiết gắn với an toàn giao thông xe máy, khảo sát và so sánh công bằng các nhóm giải pháp hiện hữu, xác định khoảng trống nghiên cứu, đề xuất mục tiêu có thể đo lường, giới hạn phạm vi, phương pháp nghiên cứu và phân định rành mạch đóng góp thực tế của sinh viên so với mã nguồn kế thừa từ WayDial [7]."),

    h2("1.1. Tính cấp thiết của đề tài"),
    p("Tại Việt Nam và khu vực Đông Nam Á, phương tiện hai bánh gắn động cơ (Powered Two-Wheeler – PTW, chủ yếu là xe máy) giữ vai trò trung tâm trong giao thông đô thị và liên tỉnh. Theo Báo cáo Tình trạng An toàn Giao thông Toàn cầu năm 2023 của Tổ chức Y tế Thế giới (WHO) [1], người điều khiển xe hai và ba bánh gắn động cơ chiếm khoảng 21% tổng số ca tử vong giao thông đường bộ trên toàn cầu; số lượng PTW đã tăng gần gấp ba lần trong giai đoạn 2010–2021. Trong bối cảnh mật độ phương tiện cao và mạng lưới đường hẻm dày đặc tại các đô thị Việt Nam, việc cung cấp thông tin dẫn đường kịp thời, rõ ràng mà không làm tăng tải nhận thức (cognitive load) của người lái là bài toán kỹ thuật có ý nghĩa thực tiễn trực tiếp."),
    p("Trong thực tế, nhiều người điều khiển xe máy vẫn sử dụng điện thoại thông minh gắn trực tiếp trên ghi-đông. Cách triển khai này bộc lộ đồng thời năm nhóm hạn chế:"),
    bullet("Khả năng quan sát và an toàn giao thông: Người lái phải rời mắt khỏi mặt đường để đọc màn hình chứa mật độ thông tin cao (nút bấm, quảng cáo, chữ nhỏ), đồng thời dễ bị chói dưới ánh nắng trực tiếp. Theo WHO [1], nhóm người tham gia giao thông dễ bị tổn thương (bao gồm người đi xe máy) chiếm 53% tổng số ca tử vong đường bộ toàn cầu."),
    bullet("Điều kiện môi trường và độ bền cơ học: Điện thoại không được thiết kế để phơi nắng lâu dài ở nhiệt độ cao khi bật sáng màn hình tối đa, dẫn đến hiện tượng giảm sáng tự động hoặc quá nhiệt. Rung động mặt đường liên tục có nguy cơ gây hư hại cụm ổn định hình ảnh quang học (OIS) trên camera, trong khi mưa bất chợt làm tăng rủi ro chập mạch và hỏng cảm ứng."),
    bullet("Năng lượng và tính liên tục: Bật đồng thời màn hình sáng cao, bộ thu GPS/GNSS và mạng dữ liệu di động làm pin điện thoại suy giảm nhanh trên các hành trình dài, đặc biệt khi điện thoại phổ thông đã qua thời gian sử dụng."),
    bullet("Khả năng tương tác: Thao tác trên màn hình cảm ứng lớn khi đeo găng tay hoặc khi có giọt nước mưa đọng trên kính dễ phát sinh thao tác nhầm (false touch) và không phù hợp với yêu cầu điều khiển nhanh một ngón tay."),
    bullet("Chi phí và an toàn tài sản: Gắn điện thoại giá trị cao ngoài trời làm gia tăng nguy cơ mất mát khi dừng đèn đỏ. Trong khi đó, các màn hình phụ chuyên dụng cho xe máy (CarPlay/Android Auto gắn rời) thường yêu cầu nguồn 12 V đấu nối trực tiếp vào hệ thống điện xe và có chi phí cao hơn đáng kể."),
    p("Từ góc độ kỹ thuật máy tính, bài toán trên có thể được giải quyết hiệu quả thông qua mô hình hệ thống nhúng phân tán bất đối xứng: giữ điện thoại an toàn trong túi áo hoặc cốp xe để đảm nhiệm các tác vụ tốn tài nguyên (định vị GNSS, kết nối mạng, định tuyến, tải bản đồ vector), đồng thời chuyển phần hiển thị thời gian thực và tương tác nhanh sang một nút nhúng nhỏ gọn đặt trên ghi-đông giao tiếp qua Bluetooth Low Energy (BLE) [6]."),

    h2("1.2. Tổng quan tình hình nghiên cứu"),
    p("Các giải pháp dẫn đường phục vụ người đi xe máy hiện nay có thể được phân thành hai nhóm bản chất khác nhau: (i) nhóm ứng dụng chạy trực tiếp trên điện thoại thông minh và (ii) nhóm thiết bị phần cứng gắn rời chuyên dụng (hoặc nguyên mẫu nhúng mã nguồn mở). Để bảo đảm tính công bằng khoa học, báo cáo tách biệt hai nhóm này khi đánh giá ưu/nhược điểm và không đồng nhất phạm vi tính năng của một ứng dụng di động với một bo mạch vi điều khiển nhúng."),
    h3("1.2.1. Nhóm ứng dụng dẫn đường trên điện thoại thông minh"),
    bullet("Google Maps: Nền tảng dẫn đường phổ biến toàn cầu với cơ sở dữ liệu địa điểm phong phú, hỗ trợ tìm đường xe máy tại Việt Nam và cập nhật mật độ giao thông. Hạn chế chính là giao diện tối ưu cho màn hình lớn cầm tay, không cung cấp giao thức mở trực tiếp để đẩy dữ liệu dẫn đường/bản đồ sang thiết bị nhúng tự thiết kế và đòi hỏi điện thoại phải hiển thị hoặc gắn ngoài."),
    bullet("Waze: Mạnh về cảnh báo giao thông cộng đồng (camera, nguy hiểm, ùn tắc). Tuy nhiên, Waze đóng mã nguồn và không hỗ trợ cấu hình dẫn đường chuyên biệt đầy đủ cho xe máy tại mọi khu vực hạ tầng phức tạp ở Việt Nam. Một số cộng đồng (như Waze Mod) cung cấp giao diện HLP/Data API [7] nhưng đòi hỏi cài thêm ứng dụng bên thứ ba."),
    h3("1.2.2. Nhóm thiết bị phần cứng chuyên dụng và nền tảng mã nguồn mở"),
    bullet("Garmin zūmo (dòng chuyên dụng cho mô-tô): Hoạt động độc lập với bộ thu GNSS tích hợp, chuẩn chống nước/bụi cao và màn hình đọc tốt ngoài trời. Hạn chế lớn là chi phí rất cao (hàng trăm USD tùy mẫu) và hệ sinh thái phần mềm đóng, khó tùy biến cho nghiên cứu học thuật."),
    bullet("Beeline Moto: Thiết bị nhỏ gọn gắn ghi-đông kết nối điện thoại qua BLE, hướng dẫn tối giản bằng mũi tên/la bàn, thời lượng pin dài. Hạn chế là khả năng hiển thị bản đồ đường phố chi tiết bị giới hạn so với màn hình LCD màu và mã nguồn đóng."),
    bullet("WayDial (dự án mã nguồn mở, giấy phép MIT [7]): Cung cấp kiến trúc chuẩn gồm ứng dụng Android Java và firmware Rust/ESP-IDF dùng NimBLE để hiển thị bản đồ, mũi tên rẽ và biển báo trên màn hình tròn 240×240 px. Phiên bản gốc phụ thuộc vào ứng dụng Waze Mod/HLP bên ngoài để có đầy đủ dữ liệu dẫn đường và chưa hỗ trợ màn hình chữ nhật đứng 172×320, thẻ nhớ MicroSD hay chế độ ngủ đánh thức chạm 2 lần."),
    bullet("Các nguyên mẫu dẫn đường ESP32 trên cộng đồng: Phần lớn sử dụng Arduino/Bluedroid với giao diện chỉ gồm chữ hoặc mũi tên đơn giản, hoặc bật Wi-Fi SoftAP trên ESP32 để truyền ảnh màn hình. Cách làm Wi-Fi AP làm tăng đáng kể tiêu thụ năng lượng, giảm SRAM nội khả dụng và gây tranh chấp tài nguyên với BLE trên băng tần 2,4 GHz."),
    bullet("Nghiên cứu về giao diện dẫn đường (HMI) cho xe máy: Các công trình về an toàn giao thông và hiển thị thông tin thứ cấp nhấn mạnh nguyên tắc giảm thiểu thời gian liếc nhìn (glance duration), sử dụng ký hiệu trực quan tương phản cao, kết hợp âm thanh chỉ dẫn (TTS) để giảm tải thị giác và tách biệt thông tin cốt lõi (hướng rẽ, khoảng cách, tốc độ) khỏi chi tiết nền gây nhiễu."),
    table(
        "Bảng 1.1: So sánh các giải pháp dẫn đường xe máy theo nhóm sản phẩm",
        ["Hệ thống", "Nhóm / Kiến trúc", "Dẫn đường & Truyền thông", "Hiển thị bản đồ", "Tùy biến / Độc lập", "Chi phí tham khảo & Ưu / Hạn chế"],
        [
            ["Google Maps", "Ứng dụng ĐT (đóng)", "Tự định tuyến online qua 4G/Wi-Fi", "Bản đồ vector đầy đủ trên ĐT", "Thấp / Cần mạng & ĐT", "Miễn phí (chưa tính ĐT). Mạnh dữ liệu; hạn chế khi gắn ĐT ngoài trời nắng/mưa."],
            ["Waze", "Ứng dụng ĐT (đóng)", "Cộng đồng, cần 4G/Wi-Fi", "Bản đồ đầy đủ trên ĐT", "Thấp / Cần mạng & ĐT", "Miễn phí (chưa tính ĐT). Mạnh cảnh báo; không có API mở chuẩn cho HUD DIY."],
            ["Garmin zūmo", "Phần cứng chuyên dụng", "GNSS nội, không cần ĐT", "Bản đồ màu đầy đủ, chống chói", "Thấp / Độc lập cao", "Phân khúc cao cấp (không nêu giá cố định vì tùy mẫu). Bền bỉ; đắt và đóng."],
            ["Beeline Moto", "Phần cứng chuyên dụng", "BLE từ ĐT (chạy nền)", "Tối giản (mũi tên/la bàn)", "Trung bình / Phụ thuộc ĐT", "Phân khúc trung–cao. Gọn, pin tốt; không hiển thị nền bản đồ phố chi tiết."],
            ["WayDial (gốc) [7]", "Mã nguồn mở (MIT)", "BLE NimBLE, cần Waze Mod/HLP", "Khung tròn 240×240 px", "Cao / Phụ thuộc HLP", "Linh kiện mở. Giao thức tốt, OTA ký số; chưa độc lập định tuyến, không SD."],
            ["ESP32 Wi-Fi AP", "Nguyên mẫu DIY", "Wi-Fi SoftAP / Bluedroid", "Tùy dự án (thường chữ/JPEG)", "Cao / Phụ thuộc ĐT", "Thấp. Dễ làm; tốn pin, hẹp SRAM nội, xung đột băng tần 2,4 GHz."],
            ["MotoHUD (đồ án)", "Mã nguồn mở (kế thừa MIT)", "BLE 5.0 NimBLE thuần + API mở", "Bản đồ 3D + Mũi tên 172×320", "Rất cao / Độc lập ĐT với Waze Mod", "Chi phí linh kiện thấp (bo LCD147 + SD). Gọn, an toàn; cần mạng ĐT khi tính tuyến mới."],
        ]
    ),
    note("Lưu ý phương pháp luận: Không so sánh tuyệt đối giữa chi phí của một ứng dụng miễn phí (vốn đòi hỏi người dùng sở hữu sẵn smartphone) với chi phí bo mạch nhúng chuyên dụng. Tương tự, các mức giá thị trường biến động theo thời điểm nên báo cáo chỉ phân nhóm phân khúc thay vì trích dẫn con số thương mại thiếu nguồn cố định."),

    h2("1.3. Khoảng trống nghiên cứu"),
    p("Từ khảo sát trên, khoảng trống kỹ thuật cụ thể mà đồ án MotoHUD hướng tới giải quyết gồm bốn điểm:"),
    bullet("Thiếu một giải pháp nhúng mã nguồn mở chi phí thấp có thể dẫn đường xe máy độc lập trên Android (không bắt buộc cài Waze Mod/HLP) nhưng vẫn bảo toàn giao thức BLE bảo mật và cơ chế OTA ký số đã kiểm chứng."),
    bullet("Hầu hết các bản port trên màn hình chữ nhật đứng 172×320 px chỉ thu nhỏ khung hình vuông 240×240, gây lãng phí diện tích hiển thị và làm nhỏ chữ tiếng Việt khi quan sát ở khoảng cách gắn ghi-đông."),
    bullet("Còn thiếu tích hợp đồng bộ giữa hộp đen hành trình trên thẻ nhớ MicroSD (ODO, nhật ký CSV, chụp và xem ảnh trực tiếp qua BLE) với giao diện điều khiển thân thiện chống chạm mưa trên một thiết bị dùng NimBLE thuần không bật Wi-Fi."),
    bullet("Còn thiếu quy trình thiết kế hướng kiểm thử máy chủ (host-testable) cho phép xác minh chặt chẽ giao thức, đồ họa 172×320, nén dữ liệu stack thấp và bảo mật trước khi nạp lên phần cứng."),
    p("Đề tài không tuyên bố tính mới mang tính phát minh thuật toán định tuyến hay chuẩn truyền thông vô tuyến; giá trị của đồ án nằm ở kỹ thuật đồng thiết kế, tái cấu trúc kiến trúc phần mềm/phần cứng, giải quyết các lỗi tầng thấp thực tế và tích hợp hoàn chỉnh thành một nguyên mẫu có thể kiểm chứng."),

    h2("1.4. Mục tiêu nghiên cứu"),
    p("Mục tiêu tổng quát: Nghiên cứu, thiết kế và triển khai nguyên mẫu hệ thống hiển thị dẫn đường xe máy thông minh MotoHUD gồm ứng dụng Android chạy nền độc lập và thiết bị nhúng Waveshare ESP32-S3-Touch-LCD-1.47 kết nối qua Bluetooth Low Energy 5.0 bảo mật, đạt độ ổn định và tính trung thực cao về dữ liệu."),
    p("Các mục tiêu cụ thể có thể đo lường và kiểm chứng:"),
    bullet("M1 (Dẫn đường độc lập): Xây dựng ứng dụng Android Java (API 26–34) hỗ trợ tìm kiếm địa điểm tiếng Việt, định tuyến xe máy qua Valhalla (dự phòng OSRM/OSM DE), bám tuyến theo hướng và tự tái định tuyến sau 3 mẫu GPS hợp lệ (≤ 35 m, tuổi ≤ 5 s) liên tiếp lệch hành lang."),
    bullet("M2 (Đồ họa gốc 172×320): Phát triển bộ dựng hình Rust gốc 172×320 RGB565 trên SPI2 DMA 40 MHz với bộ đệm DMA tĩnh 16 KB, hỗ trợ 3 chế độ lái, 3 tiện ích chờ, đồng hồ độc lập lưu NVS và phông tiếng Việt khử răng cưa."),
    bullet("M3 (Giao thức BLE bảo mật): Bảo toàn danh tính UUID WayDial, mã hóa MITM + Passkey 6 số + Bonding NVS (≤ 8 thiết bị), thương lượng ATT MTU ưu tiên 517 byte và giới hạn gói tải ảnh SD ở 244 byte/PDU (DLE)."),
    bullet("M4 (Lưu trữ & Năng lượng): Triển khai SDMMC 4-bit dùng POSIX VFS + bộ đệm DMA nội 4 KB (tuyệt đối không tự định dạng thẻ), bộ nén zlib RFC 1950/1951 tiêu thụ < 1 KB stack, và chế độ ngủ phần cứng (BL=0 + DISPOFF/SLPIN) kèm đánh thức chạm 2 lần (40–650 ms, ≤ 76 px)."),
    bullet("M5 (Kiểm chứng phần mềm & Tài liệu hóa): Duy trì tỷ lệ đạt 100% ở các bộ kiểm thử đơn vị Rust/Java/Python không phụ thuộc phần cứng, xác minh chữ ký OTA ECDSA P-256 + SHA-256, và xây dựng kế hoạch đo thực nghiệm khách quan cho phần cứng thực địa."),

    h2("1.5. Đối tượng và phạm vi nghiên cứu"),
    bullet("Đối tượng nghiên cứu: Kiến trúc hai nút gồm bo mạch Waveshare ESP32-S3-Touch-LCD-1.47 (ESP32-S3R8, 16 MB Flash, 8 MB Octal PSRAM, màn hình JD9853 172×320, cảm ứng AXS5106L I2C 0x63, khe MicroSD SDMMC) và ứng dụng Android MotoHUD (gói vn.waydial.app, Java 8, minSdk 26, targetSdk 34)."),
    bullet("Phạm vi giới hạn: Hệ thống không bật Wi-Fi AP trên ESP32; không tự xây dựng máy chủ định tuyến hay cơ sở dữ liệu bản đồ toàn cầu mà sử dụng các API mở; không bao gồm thiết kế cơ khí chống nước IP65 hoàn chỉnh hay đo đạc thử nghiệm đường dài ngoài trời bằng thiết bị chuyên dụng trong phiên bản báo cáo này (các bảng đo thực địa được để trống kèm quy trình hướng dẫn chi tiết ở Chương 4)."),

    h2("1.6. Phương pháp nghiên cứu"),
    bullet("Nghiên cứu tài liệu: Tham khảo đặc tả chính thức Bluetooth Core 5.3 [6], ESP32-S3 Datasheet/TRM [2], [3], ESP-IDF v5.5.3 [4], RFC 1950/1951 [17], [18], tài liệu Android Developers [19] và các bài báo gốc về Dijkstra [10], A* [11], Kalman [12], HMM map matching [13], CH [14], OSRM [15], CRP/MLD [16]."),
    bullet("Phân tích và thiết kế hệ thống: Sử dụng các biểu đồ chuẩn UML 2.5.1 [26] (Use-Case, Activity, Sequence, State Machine, Component) và ánh xạ trực tiếp từ mã nguồn thực tế."),
    bullet("Mô hình hóa toán học: Thiết lập các phương trình giải tích cho thông lượng BLE, băng thông SPI, phép biến đổi 2D, nội suy góc quay cung ngắn nhất, khoảng cách Haversine trên hệ WGS84, phép chiếu Web Mercator, hàm chi phí tìm đường và lọc EMA."),
    bullet("Thiết kế nguyên mẫu: Phát triển mô-đun song song trên nhánh firmware Rust (ESP-IDF) và ứng dụng Android Java theo hướng tách lớp HAL để dễ bảo trì."),
    bullet("Kiểm thử phần mềm: Chạy tự động trên máy chủ x86_64 bằng Cargo Test, Java unit tests và Python unittest; xuất trực tiếp bộ đệm khung hình RGB565 ra tệp ảnh PPM để kiểm chứng bố cục."),
    bullet("Đánh giá định lượng minh bạch: Ghi nhận chính xác thông số cấu hình, kết quả tính toán lý thuyết, kích thước nhị phân thực đo và xây dựng biểu mẫu thu thập số liệu thực nghiệm chưa đo."),

    h2("1.7. Đóng góp của đề tài"),
    p("Căn cứ vào lịch sử Git (63 commit trên nhánh main, gốc kế thừa từ WayDial commit d9211cacb11d8e0f59bf99541e8723a627fef786) và nội dung LICENSE/GHI-CONG.md, các đóng góp của đồ án được phân loại minh bạch như sau:"),
    table(
        "Bảng 1.2: Phân định phạm vi kế thừa, cải tiến và thiết kế mới trong đồ án MotoHUD",
        ["Phân loại", "Thành phần cụ thể", "Căn cứ mã nguồn / Ghi chú giấy phép"],
        [
            ["Kế thừa từ WayDial (MIT) [7]", "Định danh BLE UUID (9e4d0001, 8a7e0001), cấu trúc khung dẫn đường cơ sở 20 B, giao thức HLP/1, mô hình bảo mật OTA ECDSA P-256 + SHA-256, khung máy trạng thái NimBLE cơ bản.", "LICENSE (MIT), GHI-CONG.md, navigation.rs, hlp.rs, package.rs, ota.rs."],
            ["Kế thừa thư viện & dữ liệu mở", "ESP-IDF v5.5.3, esp-idf-svc, esp32-nimble, mipidsi, embedded-graphics, Conscrypt 2.10.0, DejaVu Sans Bold, dữ liệu OpenStreetMap/OpenFreeMap/Valhalla/OSRM/Photon/Open-Meteo.", "Cargo.toml, routing_roots.pem, font_asset.py, GHI-CONG.md (không đổi giấy phép gốc)."],
            ["Cải tiến từ nền tảng gốc", "Chuyển từ màn tròn 240×240 sang màn dọc 172×320 gốc; sửa lỗi Service Changed timeout 25–35 s trên NimBLE; tối ưu đường dẫn DMA SPI 40 MHz 2 nhân; cải tiến đua tuyến Valhalla/OSRM/OSM DE và TLS Keep-Alive.", "portrait.rs, bluetooth.rs, main.rs, DriveApi.java, RouteTls.java."],
            ["Thiết kế & triển khai mới", "Hộp đen MicroSD SDMMC 4-bit dùng POSIX VFS + DMA nội 4 KB (vượt lỗi esp-idf-svc 0.54.2); bộ nén zlib stack thấp < 1 KB; thư viện ảnh SD qua BLE; chế độ Ngủ SLPIN + DoubleTapWake; tùy biến Pro 6 chủ đề OLED; DragTimer 0–60 km/h; Phòng Demo/SimDrive; Hub Cài đặt 4 trang.", "sdcard.rs, trip.rs, touch.rs, custom.rs, SimDrive.java, HudPreviewCard.java."],
            ["Đóng góp tích hợp hệ thống", "Tự động hóa pipeline build/kiểm thử host/kiểm định APK/nạp USB an toàn (không xóa NVS, không format SD), cơ chế ghi log ble-trace có ẩn dữ liệu nhạy cảm.", "scripts/dev.sh, flash-menu.sh, verify_apk.py, ble-trace.sh, tests/."],
        ]
    ),

    h2("1.8. Kết luận Chương 1"),
    p("Chương 1 đã làm rõ bối cảnh an toàn giao thông xe máy dựa trên báo cáo WHO 2023 [1], phân tích công bằng hai nhóm giải pháp dẫn đường hiện có, định vị khoảng trống kỹ thuật của MotoHUD, đặt ra năm mục tiêu cụ thể kiểm chứng được và minh bạch hóa toàn bộ ranh giới kế thừa từ dự án WayDial [7]. Những cơ sở lý thuyết và mô hình toán học chi tiết làm nền tảng cho các quyết định thiết kế sẽ được trình bày trong Chương 2."),
]
