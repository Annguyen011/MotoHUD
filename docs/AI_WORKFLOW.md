# One repo, several AI tools
1. Pull latest main in VS Code. Create feature branch (e.g. fix/ble-gatt-busy).
2. Ask analysis AI to read the CURRENT commit and user logs; produce scoped implementation prompt.
3. Give that prompt to coding AI in VS Code with repository open. Ask it to edit the existing files, not create ZIP/duplicate project.
4. Review git diff; run tests/builds. Install/flash only when user decides; collect logs.
5. Commit/push branch, open PR. Ask review AI to inspect PR diff and any regressions.
6. Merge when verified. Repeat; no extra folders per version.

## Initial prompt for coding AI (Vietnamese)
Bạn đang làm việc trong repo MotoHUD. Đọc AGENTS.md và docs/KNOWN_ISSUES.md, kiểm tra source và git status trước khi sửa. Ưu tiên lỗi Android GATT writeStart=201 dù CONNECTED, services OK, MTU 247. Phân biệt lỗi khởi tạo write đồng bộ và callback lỗi sau khi gửi, kiểm tra toàn bộ vòng đời GATT, generation/token, hàng đợi ATT, timeout, MTU callback và disconnect. Đối chiếu với firmware BLE thật. Không reset điện thoại, đổi MAC, thay UUID, xóa NVS hoặc format SD. Kiểm tra startup Wi-Fi thật trước khi đề xuất DualLink; bản vá v4 trước đã fail vì không tìm thấy disabled-WiFi configuration. Nếu chưa đủ bằng chứng, thêm log có giới hạn trước khi đổi kiến trúc. Tạo nhánh fix/ble-gatt-busy, thay đổi nhỏ, thêm tests, chạy build Android và ESP32 nếu môi trường cho phép. Tóm tắt nguyên nhân dựa trên code, diff, test và các bước xác minh bằng thiết bị. Không upload/flash tự động. Không commit/push secrets. Không tạo dự án mới hoặc ZIP.

## Handoff template
- Repository / branch / commit:
- Reproduction steps:
- Expected / actual:
- Android status log (redacted):
- ESP32 serial log (redacted):
- Changes / diff:
- Build and test output:
- Hardware tests remaining:
