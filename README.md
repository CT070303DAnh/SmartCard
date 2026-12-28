# ⚽ Football Member SmartCard

Phần mềm thẻ thành viên sân bóng chạy mô phỏng thẻ thông minh **Java Card 3.0.5 (`jCardSim 3.0.5.11`)**, đồng bộ trực tiếp Cloud Firestore với ứng dụng Android `D:\FootballBookingAndroid`.

## ✨ Chức năng đã triển khai
1. **Xác thực PIN & PUK (`OwnerPIN`)**:
   - PIN mặc định: `123456` (sai quá 3 lần tự động khóa thẻ).
   - PUK mặc định: `888888` (mở khóa & đặt lại PIN).
   - Khi cấp thẻ mới, **đăng nhập lần đầu bắt buộc đổi cả mã PIN và mã PUK** trước khi sử dụng thẻ.
   - Khóa thẻ khẩn cấp và kiểm tra trạng thái báo mất từ App Android.
2. **Lưu & Mã hóa thông tin cá nhân & ảnh đại diện bằng Master Key (AES-128-CBC) + Bọc khóa 3 khe (KDF)**:
   - Sinh **Master Key (MK)** AES-128 ngẫu nhiên ngay trong chip, **không bao giờ lưu MK bản rõ** trong EEPROM hay file `.eeprom` (`FBC4`).
   - Bảo vệ MK qua 3 khe bọc khóa độc lập dùng **KDF Iterated SHA-256 (1.000 vòng + Salt 16B)** + **KCV 16B kiểm chứng toàn vẹn**:
     - **Khe 1 (PIN Slot)**: Mở khóa MK nạp vào RAM tạm (`TYPE_AES_TRANSIENT_RESET`) khi xác thực PIN; tự xóa khi rút/khóa thẻ.
     - **Khe 2 (PUK Slot)**: Khi quên PIN và mở khóa bằng PUK, chip giải mã Khe 2 lấy lại đúng MK gốc và bọc lại Khe 1 theo PIN mới — bảo toàn 100% dữ liệu & ảnh trên thẻ.
     - **Khe 3 (Admin Recovery Slot)**: Cho phép Admin xem/sửa hồ sơ thẻ hoặc khôi phục khẩn cấp khi chủ thẻ quên cả PIN lẫn PUK.
3. **Nạp tiền, Thanh toán sân & dịch vụ, Tích điểm & Đổi quà**:
   - Tự động phân hạng thành viên (*Đồng → Bạc → Vàng → VIP*) theo tổng chi tiêu với hệ số nhân điểm (`x1.0`, `x1.2`, `x1.5`, `x2.0`).
   - Lưu vòng đệm (Ring Buffer) **5 giao dịch gần nhất** ngay trong EEPROM thẻ.
4. **Chữ ký số RSA-1024 chống giả mạo thẻ**:
   - Sinh cặp khóa RSA-1024 ngay trên thẻ, ký Challenge-Response và ký giao dịch thanh toán.
5. **Lưu trữ EEPROM bền vững (`data/virtual_card.eeprom`)**:
   - Tự động lưu trạng thái EEPROM thẻ ảo (PIN/PUK mới, khóa AES + bản mã, số dư, điểm, lịch sử 5 giao dịch, cặp khóa RSA) xuống ổ cứng và tự nạp lại khi rút thẻ hoặc khởi động lại ứng dụng.
6. **Đồng bộ Realtime với `FootballBookingAndroid` (Cloud Firestore)**:
   - Tìm user từ collection `users`, đồng bộ `cardId`, `cardBalance`, `loyaltyPoints`, `totalSpent`, `memberTier`, `cardStatus`, `cardPublicKey`.
   - Kéo danh sách đơn đặt sân (`bookings`) chưa thanh toán → Quẹt thẻ Check-in & cập nhật `paymentStatus = "paid"`, `matchStatus = "playing"`.
   - Đọc dịch vụ từ `services`, quà tặng từ `rewards` và ghi lịch sử giao dịch vào `card_transactions`.

---

## 🗄️ Cơ sở dữ liệu của dự án

Hệ thống sử dụng mô hình **2 tầng lưu trữ**: bộ nhớ **EEPROM nội bộ trên Thẻ thông minh** (lưu bền vững qua file `data/virtual_card.eeprom`) và **Cloud Firestore (Firebase)** dùng chung với ứng dụng Android.

### 1. Cơ sở dữ liệu trên Thẻ thông minh (EEPROM Java Card)
Lưu trữ trực tiếp trong `FootballMemberApplet` và đóng gói nhị phân (header `FBC4`, tương thích ngược `FBC1`/`FBC2`/`FBC3`) tại `data/cards/<cardId>.eeprom`:

| Nhóm dữ liệu | Trường trong Applet | Kiểu / Kích thước | Quyền truy cập & Ghi chú |
| :--- | :--- | :--- | :--- |
| **Xác thực & Khóa** | `pin` (`OwnerPIN`) | 4–8 bytes (mặc định `123456`) | Tối đa 3 lần sai, **không bao giờ đồng bộ lên Firebase** |
| | `puk` (`OwnerPIN`) | 4–8 bytes (mặc định `888888`) | Tối đa 5 lần sai, dùng mở khóa & đặt lại PIN |
| | `firstLoginFlags` | `byte` (1 byte) | Bắt buộc đổi PIN (`0x01`) & PUK (`0x02`) ở lần đăng nhập đầu tiên của thẻ mới cấp |
| | `cardLocked` | `boolean` (1 byte) | Tự động `true` khi sai PIN 3 lần hoặc khóa khẩn cấp |
| **Định danh & Master Key 3 khe** | `cardId`, `cardIdLen` | `byte[32]`, `short` | Công khai (`INS_GET_CARD_ID`) để POS tra cứu nhanh |
| | `sessionMasterKey` | `AESKey` (`TRANSIENT_RESET`, 16B) | Chỉ tồn tại tạm trong RAM sau khi mở Khe 1 bằng PIN, tự xóa khi rút/khóa thẻ |
| | `wrappedMkByPin` / `ByPuk` / `ByAdmin` | `3 × (16B salt + 16B IV + 32B cipher)` | 3 khe bọc cùng một Master Key bằng KDF Iterated SHA-256 (1.000 vòng) + KCV 16B; **không lưu MK bản rõ** |
| | `aesIv`, `encryptedPersonalInfo`, `encryptedAvatar` | `16B IV`, `224B`, `6144B` | Bản mã AES-128-CBC bằng Master Key cho hồ sơ cá nhân & ảnh đại diện (đọc/ghi cần PIN) |
| **Tài chính & Hạng** | `balance` | `int` (4 bytes, VND) | Số dư hiện tại trong thẻ |
| | `loyaltyPoints` | `int` (4 bytes) | Điểm tích lũy (1 điểm / 10.000 VND × hệ số hạng) |
| | `totalSpent` | `int` (4 bytes, VND) | Tổng chi tiêu để tự tính hạng: Đồng (`<2M`), Bạc (`>=2M`), Vàng (`>=5M`), VIP (`>=10M`) |
| **Lịch sử trên thẻ** | `txHistoryBuffer` | `byte[65]` (`5 × 13 bytes`) | Ring Buffer 5 giao dịch gần nhất (`txCount`, `txHeadIndex`). Mỗi bản ghi: `1B type` + `4B amount` + `4B pointsDelta` + `4B timestampSec` |
| **Chữ ký số RSA** | `rsaPublicKey` | RSA-1024 (Modulus 128B + Exponent) | Cho phép xuất (`INS_GET_PUBLIC_KEY`) & đồng bộ lên Firestore |
| | `rsaPrivateKey` | RSA-1024 (Private Exponent 128B) | **Bí mật tuyệt đối trong chip**, chỉ dùng ký nội bộ (`INS_SIGN_CHALLENGE`) |

---

### 2. Cơ sở dữ liệu Cloud Firestore (Firebase)

#### Collection `users/{uid}`
Lưu thông tin tài khoản người dùng (tạo từ App Android) và các trường trạng thái thẻ do POS đồng bộ:

| Trường | Kiểu dữ liệu | Nguồn ghi | Mô tả |
| :--- | :--- | :--- | :--- |
| `uid` | `string` | Android | Document ID / Firebase Auth UID |
| `email` | `string` | Android | Email đăng nhập (POS dùng để tìm user) |
| `displayName` | `string` | Android | Họ tên hiển thị |
| `phoneNumber` | `string` | Android | Số điện thoại (POS dùng để tìm user) |
| `role` | `string` | Android / Admin | `customer`, `owner`, `owner_pending`, `admin` |
| `status` | `string` | Android / Admin | `active`, `blocked` |
| `cardId` | `string` | **SmartCard POS** | Mã thẻ thành viên gắn với tài khoản (VD: `FC-2026-0001`) |
| `cardBalance` | `number` | **SmartCard POS** | Số dư thẻ (VND) |
| `loyaltyPoints` | `number` | **SmartCard POS** | Điểm tích lũy hiện tại |
| `totalSpent` | `number` | **SmartCard POS** | Tổng chi tiêu tích lũy (VND) |
| `memberTier` | `string` | **SmartCard POS** | Hạng thành viên: `bronze`, `silver`, `gold`, `vip` |
| `cardStatus` | `string` | **POS & Android** | `active`, `locked` (POS khóa), `lost` (user báo mất trên Android) |
| `cardPublicKey` | `string` | **SmartCard POS** | RSA-1024 Public Key dạng Base64 X.509 để xác minh chữ ký |
| `updatedAt` | `timestamp` | POS & Android | Thời điểm cập nhật gần nhất |

#### Collection `bookings/{bookingId}`
Đơn đặt sân do khách tạo trên App Android; POS đọc các đơn chưa thanh toán để quẹt thẻ Check-in:

| Trường | Kiểu dữ liệu | Mô tả |
| :--- | :--- | :--- |
| `bookingId` | `string` | Mã đơn đặt sân (Document ID) |
| `customerId` | `string` | UID khách hàng (`users/{uid}`) |
| `customerName` | `string` | Tên khách đặt sân |
| `pitchName` | `string` | Tên sân bóng |
| `bookingDate` | `string` | Ngày đặt (`YYYY-MM-DD`) |
| `startTime`, `endTime` | `string` | Khung giờ đá (`HH:mm`) |
| `totalAmount` | `number` | Tổng tiền thanh toán (VND) |
| `paymentStatus` | `string` | `unpaid` → POS cập nhật thành `paid` sau khi quẹt thẻ |
| `paymentMethod` | `string` | POS cập nhật thành `member_card` |
| `bookingStatus` | `string` | `pending` / `approved` / `cancelled` / `rejected` (POS cập nhật `approved`) |
| `matchStatus` | `string` | `upcoming` → POS cập nhật thành `playing` khi check-in |
| `cardId` | `string` | Mã thẻ đã thanh toán đơn |
| `cardSignature` | `string` | Chữ ký số RSA (Base64) của thẻ ký lên giao dịch |
| `updatedAt` | `timestamp` | Thời điểm cập nhật |

#### Collection `card_transactions/{txId}`
Lịch sử toàn bộ giao dịch thẻ thành viên được POS ghi nhận:

| Trường | Kiểu dữ liệu | Mô tả |
| :--- | :--- | :--- |
| `txId` | `string` | Mã giao dịch (Document ID tự sinh) |
| `userId` | `string` | UID chủ thẻ (`users/{uid}`) |
| `cardId` | `string` | Mã thẻ thực hiện giao dịch |
| `type` | `string` | `topup` (nạp tiền), `pay_service` (mua dịch vụ), `pay_booking` (trả tiền sân), `redeem_reward` (đổi quà) |
| `amount` | `number` | Số tiền giao dịch (VND, bằng `0` nếu đổi quà) |
| `pointsDelta` | `number` | Điểm cộng (`+`) hoặc trừ (`-`) |
| `description` | `string` | Mô tả chi tiết giao dịch |
| `bookingId` | `string` | Mã đơn đặt sân liên kết (nếu `type == pay_booking`) |
| `rsaSignature` | `string` | Chữ ký số RSA (Base64) cho các giao dịch thanh toán |
| `createdAt` | `timestamp` | Thời điểm phát sinh giao dịch |

#### Collection `services/{serviceId}`
Danh mục dịch vụ sân bóng (POS đọc để bán dịch vụ; nếu Offline sẽ dùng danh sách mặc định):

| Trường | Kiểu dữ liệu | Mô tả |
| :--- | :--- | :--- |
| `name` | `string` | Tên dịch vụ (VD: Nước uống, Thuê bóng, Thuê giày...) |
| `price` | `number` | Đơn giá (VND) |
| `unit` | `string` | Đơn vị tính (`bình`, `bộ`, `quả`, `đôi`, `trận`, `lượt`) |
| `isActive` | `boolean` | Trạng thái đang kinh doanh (`true` / `false`) |

#### Collection `rewards/{rewardId}`
Danh mục quà tặng đổi điểm thành viên (POS đọc ở Tab 4; nếu Offline sẽ dùng danh sách mặc định):

| Trường | Kiểu dữ liệu | Mô tả |
| :--- | :--- | :--- |
| `name` | `string` | Tên phần quà |
| `pointsCost` | `number` | Số điểm cần để đổi |
| `description` | `string` | Mô tả điều kiện nhận quà |

> **Ghi chú:** Cùng Firebase project với App Android còn có các collection phục vụ ứng dụng đặt sân như `pitches` (cùng subcollection `timeSlots`, `availability`), `reviews`, `employees`, `fcm_queue`. Phía **SmartCard POS** chỉ tương tác trực tiếp với 5 collection ở trên (`users`, `bookings`, `card_transactions`, `services`, `rewards`).

---

## 🚀 Cách mở và chạy trên NetBeans
1. Mở **Apache NetBeans** → `File` → `Open Project...` → chọn thư mục **`SmartCard`**.
2. Chờ NetBeans tải dependency Maven (`jcardsim 3.0.5.11` và `firebase-admin 9.4.1`).
3. **Cấu hình file môi trường `.env`** (file `.env` đã nằm trong `.gitignore`, không đẩy lên Git):
   - Sao chép [`.env.example`](.env.example) thành `.env` tại thư mục gốc dự án `SmartCard/.env`.
   - Cấu hình mật khẩu Admin (`ADMIN_PASSCODE`) và 3 khóa PayOS (`PAYOS_CLIENT_ID`, `PAYOS_API_KEY`, `PAYOS_CHECKSUM_KEY` — để trống nếu chỉ dùng VietQR Admin).
4. *(Tùy chọn – để kết nối Firebase thật với app Android)*:
   - Vào **Firebase Console** → **Project Settings** → **Service accounts** → **Generate new private key**.
   - Đổi tên file tải về thành `serviceAccountKey.json` và đặt vào **`SmartCard/serviceAccountKey.json`**.
   - *(Nếu chưa có file này, phần mềm vẫn chạy đầy đủ mọi chức năng thẻ ở chế độ Offline Demo).*
5. Nhấn **Run Project (F6)** để khởi chạy giao diện POS `MainFrame`.
