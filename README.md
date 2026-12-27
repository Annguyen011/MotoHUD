# WayDial LCD147 — MotoHUD rebuild

Port thực sự từ [WayDial](https://github.com/trungtranchplay/waydial-source),
commit **d9211cacb11d8e0f59bf99541e8723a627fef786**. Giữ giấy phép MIT và ghi công
tác giả trungtranchplay. Nhánh này thay mã MotoHUD cũ bằng kiến trúc WayDial;
nhánh `feature/duallink-dense-map` và `main` vẫn giữ nguyên để quay lui.

## Phần cứng mục tiêu

ESP32-S3-Touch-LCD-1.47, JD9853 giao tiếp ST7789 SPI, 172×320 dọc,
AXS5106L I2C 0x63, flash 16 MB, PSRAM octal 8 MB. Chân lấy từ cấu hình LCD147
đã chạy trong MotoHUD (xem `docs/BOARD_LCD147.md`). Không bật Wi-Fi AP.
Rust + ESP-IDF + NimBLE thay cho Arduino Bluedroid; Java Android gốc WayDial
thay cho app Kotlin cũ. Giao thức WayDial/HLP và BLE pairing 6 số giữ logic gốc.
Khung gốc 240×240 được lấy mẫu vào 172×172 không méo; vùng trên/dưới dành
cho hướng đi, khoảng cách, tốc độ, trạng thái. Các mặt gốc (bản đồ, chỉ đường,
xe 3D, đồng hồ, thời tiết, nhạc) vẫn dùng engine gốc.

**Đây là port ứng viên, chưa biên dịch target/chạy trên LCD147.** Không nạp
firmware của màn tròn WayDial lên board này. Xem `docs/KNOWN_ISSUES.md`.

## VS Code / Fedora

Mở `MotoHUD.code-workspace`. Các task build không tự flash.
Nếu chưa có Rust ESP toolchain:

```bash
bash scripts/setup-fedora.sh
```

Build và test:

```bash
bash scripts/dev.sh host-tests
bash scripts/dev.sh android-build
bash scripts/dev.sh esp-build
```

Android: `~/Downloads/MotoHUD-debug.apk`. Có thể dùng JDK tại
`~/esp/jdk21` và SDK tại `~/Android/Sdk` như dự án cũ. App dùng SDK
34 nếu có, hoặc platform tương thích 35/36; Java 21.
Build lấy các phụ thuộc/asset upstream theo commit cố định và kiểm Git blob hash.
Font mở DejaVu Sans Bold được sinh tại máy build (không dùng Arial).
Không đưa khóa OTA, ảnh, APK, firmware nhị phân hay dữ liệu bản đồ vào Git.

Chỉ khi build thành công, trên bàn thử, đóng serial monitor cũ rồi:

```bash
bash scripts/dev.sh esp-upload /dev/ttyACM0
bash scripts/dev.sh esp-monitor /dev/ttyACM0
```

Lệnh upload chủ động nạp ngay, không yêu cầu nhập FLASH. Build riêng không tự nạp. Bootloader và bảng phân vùng mới cần
được nạp cùng app (không dùng PlatformIO cho nhánh Rust). Giữ vùng NVS/PHY
theo offset cũ và không ra lệnh erase-flash; dữ liệu trong các phân vùng app/OTA
cũ có thể bị thay. microSD không bị ghi/format.

## Sử dụng

1. Cài APK mới (ID `vn.waydial.app`, khác MotoHUD). Dừng MotoHUD cũ và các app
   scanner khác trước khi ghép nối.
2. Tìm đồng hồ trong WayDial LCD147, nhập mã 6 số trên màn.
3. Cấp quyền GPS chính xác/BLE/thông báo; bật chạy nền nếu cần.
4. Để có hướng rẽ/giới hạn/cảnh báo theo WayDial gốc, dùng bản Waze Mod
   tương thích có Data API/HLP, ghép HUD Link và cấp quyền cho WayDial.
   Repository không phân phối APK Waze Mod. Tải APK V14+ tương thích từ
   https://wazemod.io.vn/ (ưu tiên DUAL để giữ nguyên Waze gốc). Có thể
   dùng USB debugging và ADB để cài file đã tải rồi kiểm tra Data API:

   ```bash
   bash scripts/dev.sh waze-install "$HOME/Downloads/WazeMod.apk"
   bash scripts/dev.sh waze-check
   ```

   Không tự gỡ app khác hoặc bỏ qua kiểm tra chữ ký nếu Android từ chối.
5. Bản đồ OpenFreeMap tải theo GPS. Chế độ Waze cũ tự dò đường của upstream chỉ có dữ liệu
   Hà Nội: với Hội An/Đà Nẵng hiện tại có bản đồ nhưng **không có đường xanh
   dò tuyến đáng tin cậy** từ dữ liệu Hà Nội. Không giả tuyến hoặc giới hạn.

Tùy chọn tải dữ liệu offline Hà Nội đúng commit và ghi công ODbL trước khi build APK:
```bash
python3 scripts/prepare_local.py --android --hanoi
```

App gốc là app đồng hành/cấu hình, không phải app tìm kiếm/tính đường như
MotoHUD Kotlin. Chụp màn hình ESP32 từ điện thoại chưa được chuyển sang
giao thức mới; cũng chưa hỗ trợ bản đồ SD của firmware cũ. Đây là khác biệt có
chủ đích của lần port. Không sử dụng khi đang lái xe cho tới khi kiểm định.

## Mã nguồn và ghi công

- [Upstream README](https://github.com/trungtranchplay/waydial-source/tree/d9211cacb11d8e0f59bf99541e8723a627fef786).
- [MIT](LICENSE) và [GHI-CONG.md](GHI-CONG.md); [điều kiện dữ liệu gốc](https://github.com/trungtranchplay/waydial-source/blob/d9211cacb11d8e0f59bf99541e8723a627fef786/GHI-CONG.md).
- Chi tiết kỹ thuật giao thức ở `firmware/README.md` và `android/README.md`
  của WayDial gốc; các chân màn tròn và lệnh nạp merged image trong tài liệu
  gốc **không sử dụng cho LCD147**.

### APK Android Gradle tùy chọn

Nếu Android không cài được APK đóng gói bằng SDK script, thử bản build độc lập
bằng Android Gradle Plugin 9.1.1, Gradle 9.3.1, SDK 36, JDK 21:

```bash
bash scripts/dev.sh android-build-gradle
```

APK: `~/Downloads/WayDial-LCD147-Gradle-debug.apk`. Package riêng
`vn.motohud.waydial`, giữ nguyên mã Java, BLE và quyền ứng dụng; không cần
nạp firmware lại. Tên hiển thị WayDial LCD147 Gradle. Mỗi bản có dữ liệu
và cài đặt riêng; chỉ mở một app BLE mỗi lần. Script kiểm CRC, DEX,
manifest, chữ ký và in SHA-256. Không thêm dữ liệu thừa chỉ để tăng kích cỡ.
Mặc định lấy wrapper Gradle có sẵn của NavBridge; nếu cần chọn wrapper khác
qua `WAYDIAL_GRADLE_WRAPPER`. Bản Gradle chưa được build target trong
môi trường trợ lý; cần kiểm tra trên Fedora và điện thoại. Nếu không cài được,
lấy mã lỗi bằng `adb install -r ~/Downloads/WayDial-LCD147-Gradle-debug.apk`;
không tắt Play Protect hoặc bỏ qua cảnh báo an toàn.

## MotoHUD 0.8 — Bản đồ & Demo

Tên hiển thị mới: MotoHUD (giữ ghi công WayDial / MIT và giữ nguyên package
ID của từng bản để cập nhật; thiết bị BLE vẫn có thể mang tên WayDial S3).
Trên app, chọn Bản đồ → Chạy demo để xem tuyến hư cấu; kết nối HUD để gửi
bản đồ, tốc độ và hướng rẽ mẫu. Demo dừng khi thoát app hoặc hết tuyến.
Cập nhật firmware là tùy chọn trong Thiết bị → Bảo trì; không có tự tải OTA.

Bản SDK: `bash scripts/dev.sh android-build` → `~/Downloads/MotoHUD-debug.apk`.
Bản Gradle: `bash scripts/dev.sh android-build-gradle` → `~/Downloads/MotoHUD-Gradle-debug.apk`.
Dùng bản trùng gói đang cài để nâng cấp (SDK: vn.waydial.app; Gradle:
vn.motohud.waydial). Hai package không điều khiển BLE đồng thời.
Nạp firmware mới bằng quy trình xác nhận USB hiện có để HUD được đổi tên
và ưu tiên màn hình bản đồ trong phiên demo; chữ ký OTA vẫn được giữ.

## 0.9.0 · Dẫn đường độc lập trên Android 9

Mở **Bản đồ → Tìm địa điểm hoặc tọa độ**, nhập tên và tỉnh/thành hoặc
`vĩ độ, kinh độ`. Chọn một kết quả để xem ghim. Cho phép GPS chính xác,
đợi sai số ≤35 m rồi nhấn **Bắt đầu · Ô tô**. Bật Bluetooth và kết nối
HUD nếu cần. Tắt BLE cơ bản để truyền đường và nền bản đồ. Không dùng
đồng thời HUD Link trực tiếp của Waze vì firmware ưu tiên các lệnh HLP.
Chạy `bash scripts/install-oppo.sh` từ thư mục dự án để kiểm thử, build và cài qua USB. Bản này giữ gói vn.waydial.app của SDK build, không cần cài Waze Mod.

Photon nhận nội dung tìm kiếm khi bấm Tìm (tọa độ được phân tích cục bộ).
OpenFreeMap nhận yêu cầu ô bản đồ quanh vị trí và điểm đã chọn. OSRM nhận
tọa độ khởi hành và đích khi bắt đầu, tính lại hoặc tự định tuyến lại.
Máy chủ công cộng chỉ dành cho thử nghiệm cá nhân có mạng. Phương tiện hiển
thị trên HUD không đổi cấu hình định tuyến ô tô. Kiểm tra đường thực tế, đặc
biệt đường cấm xe máy. Không có dữ liệu camera/giới hạn mới cho miền Trung.
Tên đường hiển thị trên điện thoại nếu có. ESP32 nhận hướng, khoảng cách,
tốc độ và tối đa 16 điểm của đoạn tuyến phía trước qua giao thức hiện tại.
