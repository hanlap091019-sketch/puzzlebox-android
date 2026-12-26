# PuzzleBox (Android)

Bộ sưu tập 4 game trí tuệ offline trên Android, hỗ trợ **chụm 2 ngón phóng to/thu nhỏ (pinch-to-zoom)** mượt mà và nhiều kích thước bàn chơi:

1. **💣 Dò Mìn (Minesweeper)**
   - Kích thước: `9×9`, `12×12`, `16×16`, `20×20`, `24×16`, `24×24`
   - Lượt chạm đầu luôn an toàn, mở lan tự động, cắm cờ (chế độ hoặc nhấn giữ), mở nhanh ô kề (chording), lưu kỷ lục theo từng kích thước.
2. **✕○ Cờ Caro (Gomoku)**
   - Kích thước: `11×11`, `15×15`, `19×19`, `25×25`
   - Chế độ: Đấu máy AI (Dễ / Vừa / Khó) hoặc 2 người chơi trên cùng máy, đi lại (Undo), lưu điểm X/O, tô nổi nước đi cuối và đường thắng 5 quân.
3. **▦ Nonogram (Picross)**
   - Kích thước: `5×5`, `10×10`, `15×15`, `20×20`
   - Có hình vẽ mẫu (`5×5`, `10×10`) và sinh ngẫu nhiên vô hạn, **thanh gợi ý số ghim cố định (sticky clues)** khi phóng to, tự làm mờ dòng/cột hoàn thành, gợi ý, Undo.
4. **9 Sudoku**
   - Kích thước & độ khó: `4×4`, `6×6`, `9×9 Dễ / Trung bình / Khó / Chuyên gia`
   - Chế độ ghi chú nháp (Pencil/Notes), báo trùng số màu đỏ, làm nổi số giống nhau, bàn phím số hiện số lượng còn lại, Undo, gợi ý, lưu kỷ lục.

## Điều khiển chung
- **Chụm / tách 2 ngón tay**: phóng to / thu nhỏ tại đúng điểm giữa 2 ngón.
- **Kéo 1 ngón**: di chuyển bàn cờ khi đang phóng to.
- **Nút ⊡ (Thu gọn)**: đưa toàn bộ bàn cờ về vừa màn hình.

## Bảo mật Key ký ứng dụng & cập nhật APK

Ứng dụng được cấu hình ký bằng **Android Release Keystore** (`.jks`) thông qua biến môi trường hoặc GitHub Actions Secrets — **không bao giờ commit file `.jks` hoặc mật khẩu vào Git**.

Các GitHub Secrets cần cấu hình tại **Settings → Secrets and variables → Actions**:
- `KEYSTORE_BASE64`: nội dung file `.jks` đã mã hóa base64 (`base64 -w0 puzzlebox-release.jks`)
- `KEYSTORE_PASSWORD`: mật khẩu keystore
- `KEY_ALIAS`: alias của key (ví dụ: `puzzlebox`)
- `KEY_PASSWORD`: mật khẩu của key

> **Quan trọng:** Hãy sao lưu file `.jks` và mật khẩu ở nơi an toàn (Google Drive riêng tư / trình quản lý mật khẩu). Nếu mất key này, Android sẽ không cho cài đè bản cập nhật lên app cũ hoặc cập nhật lên Google Play.

## Build tự động trên GitHub & phát hành bản mới
- Mỗi lần push lên nhánh `main`, GitHub Actions sẽ tự động build và tải lên artifact **`PuzzleBox-APK`** trong tab **Actions**.
- Khi muốn phát hành bản mới: tăng `versionCode` và `versionName` trong `app/build.gradle.kts`, sau đó tạo tag:
  ```bash
  git tag v1.0.0
  git push origin v1.0.0
  ```
  GitHub Actions sẽ tự tạo **GitHub Release** kèm file APK đã ký sẵn!
