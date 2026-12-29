# Tài Liệu Kỹ Thuật & Đặc Tả Hệ Thống — Football Member SmartCard

> **Dự án:** Football Member SmartCard — Hệ thống Quản lý Thẻ Thành Viên Sân Bóng Thông Minh  
> **Nền tảng thẻ:** Java Card 3.0.5 (`jCardSim 3.0.5.11`)  
> **Ứng dụng POS & Quản trị:** Java 17 Swing + `FlatLaf 3.5.4` + `MigLayout 11.4.2`  
> **Cổng thanh toán QR & Cấu hình:** PayOS API v2 (`HMAC-SHA256`, đối soát ngân hàng tự động) + file môi trường `.env` (`EnvConfig`)  
> **Đồng bộ đám mây:** Firebase Cloud Firestore (`firebase-admin 9.4.1`) dùng chung với ứng dụng Android đặt sân  
> **Kiểm thử tự động:** JUnit 5 (`5.10.2`) — 17/17 bài test vượt qua

---

## 1. Giới thiệu tổng quan dự án

### 1.1. Mục tiêu & Bài toán
**Football Member SmartCard** mô phỏng hoàn chỉnh một hệ thống **thẻ thành viên thông minh (Smart Card)** dành cho chuỗi sân bóng đá mini, kết hợp giữa **lưu trữ an toàn ngoại tuyến ngay trên chip thẻ (EEPROM)** và **đồng bộ thời gian thực lên Cloud Firestore** với ứng dụng đặt sân Android.

Hệ thống giải quyết đồng thời 5 bài toán thực tế:
1. **Bảo mật dữ liệu chủ thẻ trên chip:** Thông tin cá nhân và ảnh đại diện được mã hóa bằng **AES-128-CBC** với **Master Key (MK)** sinh ngẫu nhiên trong chip; `MK` không bao giờ lưu dạng rõ mà được bảo vệ bằng cơ chế **bọc khóa 3 khe (Key Wrapping Slots)** dùng **KDF Iterated SHA-256** (khe PIN, khe PUK, khe Admin Recovery).
2. **Chống giả mạo & nhân bản thẻ:** Mỗi thẻ tự sinh cặp khóa **RSA-1024** riêng bên trong chip (khóa bí mật không bao giờ rời chip). Hệ thống **tự động xác thực ký số RSA** ngay khi cắm thẻ và **trước mọi thao tác** trên thẻ, đối chiếu với `cardPublicKey` đã đăng ký trên máy chủ.
3. **Vận hành liền mạch cho Chủ thẻ & Nhân viên POS:** Quy trình `Quẹt thẻ → Xác thực ký số RSA → Nhập PIN → Đổi PIN/PUK lần đầu (nếu thẻ mới)` bảo vệ quyền riêng tư tuyệt đối (chưa nhập PIN sẽ ẩn toàn bộ thông tin; chủ thẻ chỉ xem được thẻ của chính mình sau khi bấm *Đọc thông tin từ thẻ*).
4. **Nạp tiền 2 phương thức an toàn, chống nạp khống:**
   - **Cách 1 (Chủ thẻ quét mã QR PayOS):** Tạo phiên thanh toán PayOS API v2 (ký `HMAC-SHA256`, hiệu lực 15 phút), kết xuất đúng chuỗi EMVCo `qrCode` của PayOS và tự động đối soát máy chủ ngân hàng mỗi 3 giây. **Không có nút tự bấm xác nhận phía người dùng** — tiền chỉ tự động cộng vào thẻ sau khi PayOS xác nhận `status == "PAID"` và đã nhận đủ `amountPaid >= amount`.
   - **Cách 2 (Admin nạp tiền trực tiếp tại quầy):** Admin chọn hoặc nhấp đúp vào thành viên trên Tab Quản trị để cộng tiền trực tiếp xuống chip thẻ (xác thực chữ ký số RSA-1024 + Khóa Quản trị Khe 3, không cần PIN của chủ thẻ) và đồng bộ Firestore.
5. **Quản trị tập trung & Quản lý bí mật bằng `.env`:** Chế độ Quản trị (mật khẩu `ADMIN_PASSCODE` và 3 khóa PayOS tách ra file môi trường `.env` được Git bỏ qua, không hardcode trong mã nguồn) cho phép cấp thẻ hàng loạt, xem/sửa hồ sơ & nạp tiền trực tiếp qua Khe 3, cấu hình QR/PayOS, khóa/mở/khôi phục khẩn cấp khi quên cả PIN lẫn PUK, cấp lại thẻ mất bảo toàn số dư/điểm/hạng và xuất CSV tiếng Việt (UTF-8 BOM).

### 1.2. Kiến trúc 3 tầng & Cấu trúc mã nguồn

```text
SmartCard/
├── pom.xml                                        # Cấu hình Maven, JDK 17 & dependencies
├── .env.example                                   # File mẫu biến môi trường (đẩy lên Git)
├── .env                                           # File môi trường cục bộ: ADMIN_PASSCODE & khóa PayOS (bị .gitignore bỏ qua)
├── data/
│   ├── admin_payment.properties                   # Thông tin ngân hàng công khai của Admin (không lưu khóa bí mật)
│   └── cards/<cardId>.eeprom                      # File snapshot EEPROM bền vững (định dạng FBC4)
├── docs/
│   ├── PROJECT_DOCUMENTATION.md                   # Tài liệu kỹ thuật & đặc tả luồng (file này)
│   ├── SYSTEM_FLOW_DIAGRAM.md                     # Tập sơ đồ Mermaid tổng quát & chuyên sâu
│   └── SYSTEM_FLOW_DIAGRAM.drawio                 # Sơ đồ luồng tổng quát mở trực tiếp bằng draw.io
└── src/
    ├── main/java/com/footballcard/
    │   ├── applet/
    │   │   ├── CardConstants.java                 # Hằng số AID, CLA, INS, SW, PIN/PUK, kích thước bộ đệm
    │   │   ├── FootballMemberApplet.java          # APDU Gateway / Router (điều phối 19 INS sang 6 module con)
    │   │   ├── AppletKeyVault.java                # Master Key AES-128, KDF SHA-256 (1.000 vòng) & 3 khe bọc khóa
    │   │   ├── PinAuthManager.java                # Xác thực PIN/PUK, cờ đổi lần đầu, khóa thẻ & khôi phục Khe 3
    │   │   ├── EncryptedProfileStore.java         # Card ID, hồ sơ cá nhân & ảnh đại diện AES (Chunking 200B)
    │   │   ├── WalletLedgerManager.java           # Ví thẻ, thanh toán, phân hạng, Ring Buffer 5 GD & adminTopUp
    │   │   ├── RsaSignatureModule.java            # Cặp khóa RSA-1024 & ký số challenge trên chip
    │   │   └── AppletSnapshotCodec.java           # Đóng gói & khôi phục snapshot nhị phân FBC1..FBC4
    │   ├── config/
    │   │   └── EnvConfig.java                     # Bộ đọc/ghi file .env thuần JDK 17, reload trực tiếp, verifyAdminPasscode hằng số thời gian
    │   ├── card/
    │   │   ├── CardModels.java                    # DTO: MemberInfo, CardSummary, PayResult, CardTxRecord, AdminUserCardRow...
    │   │   ├── SmartCardService.java              # Facade / Orchestrator tương thích ngược 100% nối 8 service con
    │   │   ├── CardTransportSession.java          # Hạ tầng APDU & vòng đời đầu đọc thẻ jCardSim
    │   │   ├── CardEepromStorage.java             # Lưu trữ atomic *.tmp -> .eeprom (FBC4) & đọc nhanh từ đĩa
    │   │   ├── CardRsaSecurityService.java        # Xác thực ký số RSA-1024 khi cắm thẻ & trước mọi thao tác
    │   │   ├── CardAuthService.java               # Nghiệp vụ PIN/PUK, bắt buộc đổi lần đầu & khóa khẩn cấp
    │   │   ├── CardProfileService.java            # Đọc/ghi hồ sơ cá nhân & validate SĐT VN / Ngày sinh STRICT
    │   │   ├── CardAvatarService.java             # Pipeline nén ảnh JPEG <= 6KB & APDU Chunking 200B
    │   │   ├── CardWalletService.java             # Nạp tiền, thanh toán, tích điểm, đổi quà & lịch sử 5 GD
    │   │   ├── CardAdminService.java              # Cấp thẻ, cấp lại thẻ mất, Khe 3 Admin & nạp tiền trực tiếp
    │   │   └── TopUpQrService.java                # Tích hợp PayOS API v2 (POST/GET/cancel), HMAC-SHA256, đối soát PAID/amountPaid
    │   ├── firebase/
    │   │   └── FirebaseSyncService.java           # Kết nối Cloud Firestore (users, bookings, services, rewards, card_transactions, app_config)
    │   └── ui/
    │       ├── UiTheme.java                       # Design System: FlatLaf, bảng màu, icon vector Graphics2D, AvatarView, StatusPill
    │       ├── PosContext.java                    # Ngữ cảnh dùng chung giữa MainFrame, các Tab & Dialog
    │       ├── MainFrame.java                     # App Shell & điều phối vòng đời thẻ (Quẹt/PIN/RSA/Rút/Admin Mode)
    │       ├── components/
    │       │   ├── TopBarPanel.java               # Thanh công cụ trên cùng & 3 StatusPill trạng thái
    │       │   └── CardVisualPanel.java           # Thẻ trực quan bên trái, tiến trình hạng & thẻ Ký số RSA-1024
    │       ├── tabs/
    │       │   ├── MemberProfileTab.java          # Tab 1 Chủ thẻ (LOCKED / VIEW / EDIT + ảnh + tra cứu Admin)
    │       │   ├── FinanceTab.java                # Tab 2 Nạp & Dịch vụ (QR PayOS, bán dịch vụ, 5 GD)
    │       │   ├── BookingsTab.java               # Tab 3 Đặt sân (Đơn đặt trước App + Thu tiền vãng lai)
    │       │   ├── RewardsTab.java                # Tab 4 Đổi quà bằng điểm tích lũy
    │       │   ├── SecurityTab.java               # Tab 5 Bảo mật (PIN / PUK / Mở khóa / Khóa khẩn cấp)
    │       │   └── AdminTab.java                  # Tab 6 Quản trị Admin (KPI, cấp hàng loạt, khóa/mở, cấp lại, CSV)
    │       └── dialogs/
    │           ├── FirstLoginPinPukDialog.java    # Hộp thoại bắt buộc đổi PIN/PUK lần đầu đăng nhập
    │           ├── TopUpQrPayOsDialog.java        # Cách 1: Hộp thoại QR PayOS tự động đối soát 3 giây/lần
    │           ├── AdminMemberDetailDialog.java   # Cách 2: Hộp thoại 3 chế độ VIEW / EDIT / TOPUP (Khe 3)
    │           └── AdminQrConfigDialog.java       # Hộp thoại cấu hình STK Admin & 3 khóa PayOS vào .env
    └── test/java/com/footballcard/
        └── FootballMemberAppletTest.java          # 17 Unit Test JUnit 5 phủ toàn bộ nghiệp vụ, mật mã, PayOS & .env
```

---

## 2. Giao thức APDU & Mã trạng thái (`CardConstants`)

- **Applet AID:** `F0 46 42 43 41 52 44 01` (`"FBCARD"` + version `0x01`)
- **CLA riêng (`CLA_PROPRIETARY`):** `0x80`

### 2.1. Danh mục 19 lệnh APDU (`INS`)

| Nhóm | Hằng số `INS` | Mã Hex | Yêu cầu PIN | Dữ liệu vào (`CDATA` / `P1`, `P2`) | Dữ liệu ra (`Response`) | Ghi xuống `.eeprom` |
| :--- | :--- | :---: | :---: | :--- | :--- | :---: |
| **Xác thực** | `INS_VERIFY_PIN` | `0x10` | Không | `pinBytes` (4–8B ASCII) | Rỗng (`9000` + mở MK vào RAM) | Có |
| | `INS_CHANGE_PIN` | `0x11` | **Có** | `newPinBytes` (4–8B ASCII) | Rỗng (bọc lại Slot 1) | Có |
| | `INS_UNBLOCK_PIN` | `0x12` | Không | `[1B pukLen][puk][1B pinLen][newPin]` | Rỗng (mở Slot 2 → bọc lại Slot 1) | Có |
| | `INS_LOCK_CARD` | `0x13` | Không | Rỗng | Rỗng (khóa thẻ & xóa MK RAM) | Có |
| | `INS_CHANGE_PUK` | `0x14` | Không | `[1B oldLen][oldPuk][1B newLen][newPuk]` | Rỗng (mở & bọc lại Slot 2) | Có |
| **Hồ sơ & Ảnh** | `INS_SET_PERSONAL_INFO` | `0x20` | **Có** | Chuỗi UTF-8 `MemberInfo` (`<= 208B`) | Rỗng (mã hóa AES lưu EEPROM) | Có |
| | `INS_GET_PERSONAL_INFO` | `0x21` | **Có** | Rỗng | Chuỗi giải mã UTF-8 (`plainInfoLen`) | Không |
| | `INS_GET_ENCRYPTED_DUMP` | `0x22` | Không | Rỗng | Bản mã AES trong EEPROM (`<= 224B`) | Không |
| | `INS_SET_CARD_ID` | `0x23` | **Có** | `cardId` UTF-8 (`<= 32B`) | Rỗng | Có |
| | `INS_GET_CARD_ID` | `0x24` | Không | Rỗng | `cardId` UTF-8 công khai | Không |
| | `INS_SET_AVATAR_CHUNK` | `0x25` | **Có** | `P1=chunkIdx`, `P2=0x00/0x01`, `<= 200B` | Rỗng (gói cuối tự mã hóa AES) | Khi `P2=0x01` |
| | `INS_GET_AVATAR_CHUNK` | `0x26` | **Có** | `P1=chunkIdx`, `P2=0x00` | Mảnh JPEG giải mã (`<= 200B`) | Không |
| **Tài chính** | `INS_TOP_UP` | `0x30` | **Có** | `[4B amountVnd][4B timestampSec]` | Rỗng | Có |
| | `INS_PAY` | `0x31` | **Có** | `P1=txType`, `[4B amount][4B time]` | `[4B earnedPoints][4B newBalance]` | Có |
| | `INS_REDEEM_REWARD` | `0x32` | **Có** | `[4B pointsCost][4B timestampSec]` | `[4B remainingPoints]` | Có |
| | `INS_GET_SUMMARY` | `0x33` | Không | Rỗng | 17 bytes trạng thái tổng hợp | Không |
| | `INS_GET_TX_HISTORY` | `0x34` | Không | Rỗng | `[1B count][count × 13B records]` | Không |
| **Chữ ký RSA** | `INS_GET_PUBLIC_KEY` | `0x40` | Không | `P1=0x00` (Modulus) / `P1=0x01` (Exp) | Modulus (128B) hoặc Exponent | Không |
| | `INS_SIGN_CHALLENGE` | `0x41` | Không* | `challenge` (`1..128B`) | Chữ ký `SHA1withRSA` (128B) | Không |

*\*`INS_SIGN_CHALLENGE` yêu cầu thẻ chưa bị khóa (`checkNotLocked()`), cho phép xác thực thẻ thật ngay lúc cắm thẻ trước khi nhập PIN.*

### 2.2. Mã trạng thái phản hồi (`Status Words — SW`)

| Hằng số | Mã Hex | Ý nghĩa |
| :--- | :---: | :--- |
| `ISO7816.SW_NO_ERROR` | `0x9000` | Thành công |
| `0x63C<n>` | `0x63C1..0x63C2` | Sai mã PIN, còn lại `<n>` lần thử |
| `SW_PIN_VERIFICATION_REQUIRED` | `0x6982` | Chưa xác thực PIN hoặc Master Key chưa mở trong RAM |
| `SW_CARD_LOCKED` | `0x6983` | Thẻ đang bị khóa (sai PIN 3 lần hoặc khóa khẩn cấp) |
| `SW_WRONG_PUK` | `0x6984` | Nhập sai mã PUK |
| `SW_PUK_LOCKED` | `0x6985` | Mã PUK bị khóa (sai quá 5 lần) |
| `SW_RSA_AUTH_FAILED` (`SmartCardService`) | `0x6988` | Xác thực chữ ký số RSA thất bại / khóa không khớp máy chủ |
| `SW_KEY_UNWRAP_FAILED` | `0x6989` | Giải mã Master Key từ khe khóa thất bại (sai khóa hoặc hỏng KCV) |
| `SW_INSUFFICIENT_BALANCE` | `0x6A01` | Số dư ví thẻ không đủ |
| `SW_INSUFFICIENT_POINTS` | `0x6A02` | Điểm tích lũy không đủ đổi quà |
| `SW_INVALID_AMOUNT` | `0x6A03` | Số tiền hoặc số điểm `<= 0` |
| `SW_DATA_TOO_LARGE` | `0x6A84` | Dữ liệu vượt giới hạn EEPROM (hồ sơ > 208B hoặc ảnh > 6.128B) |

---

## 3. Tổng hợp các chức năng của hệ thống

| STT | Phân hệ | Chức năng | Đối tượng sử dụng | Lớp chính tham gia |
| :---: | :--- | :--- | :--- | :--- |
| 1 | **Phiên thẻ & Bảo mật** | Quẹt thẻ (chọn thẻ ảo có sẵn / tạo thẻ mới), Rút thẻ, Lưu/Nạp EEPROM `FBC4` | Chủ thẻ / POS | `MainFrame`, `SmartCardService`, `FootballMemberApplet` |
| 2 | **Ký số RSA-1024** | Tự động xác thực ký số khi cắm thẻ & trước mọi thao tác, đối chiếu khóa Cloud | Tự động toàn hệ thống | `SmartCardService`, `FirebaseSyncService`, `FootballMemberApplet` |
| 3 | **PIN / PUK & Kích hoạt** | Xác thực PIN, Bắt buộc đổi PIN (`123456`) & PUK (`888888`) lần đầu, Đổi PIN/PUK, Mở khóa PUK, Khóa khẩn cấp | Chủ thẻ / POS | `MainFrame`, `SmartCardService`, `FootballMemberApplet` |
| 4 | **Hồ sơ & Ảnh chủ thẻ** | Xem bảng thông tin (chỉ hiện sau khi bấm *Đọc từ thẻ*), Sửa hồ sơ + validate SĐT/Ngày sinh, Upload/Xóa ảnh đại diện nén JPEG lưu chip | Chủ thẻ (chỉ xem thẻ mình) | `MainFrame`, `SmartCardService`, `FootballMemberApplet`, `UiTheme` |
| 5 | **Tài chính & Nạp tiền 2 cách** | **Cách 1:** Nạp tiền bằng mã QR PayOS tự động đối soát ngân hàng (không nút tự xác nhận); **Cách 2:** Admin nạp trực tiếp (Slot 3 + RSA); Bán dịch vụ sân bóng; Tự tính điểm theo 4 hạng (*Đồng/Bạc/Vàng/VIP*); Ring Buffer 5 giao dịch | Chủ thẻ / POS / Admin | `MainFrame`, `TopUpQrService`, `SmartCardService`, `FootballMemberApplet`, `FirebaseSyncService` |
| 6 | **Đặt sân & Check-in** | Tải đơn đặt sân chưa thanh toán từ App Android, Thanh toán & Check-in đơn đặt trước; tách biệt luồng thu tiền sân vãng lai tại quầy | Chủ thẻ / POS | `MainFrame`, `SmartCardService`, `FirebaseSyncService` |
| 7 | **Đổi quà** | Xem danh sách quà tặng, đổi quà bằng điểm tích lũy, ghi lịch sử & chữ ký RSA | Chủ thẻ / POS | `MainFrame`, `SmartCardService`, `FirebaseSyncService` |
| 8 | **Quản trị Admin** | Đăng nhập Admin bằng `ADMIN_PASSCODE` từ `.env`, Tra cứu thành viên, Cấp thẻ hàng loạt, Nhấp đúp xem/sửa hồ sơ & **Nạp tiền thành viên** qua Khe 3, **Cấu hình QR / PayOS**, Khóa/Mở/Khôi phục khẩn cấp Khe 3, Cấp lại thẻ mất giữ số dư/điểm/hạng, Xuất CSV | Quản trị viên (Admin) | `MainFrame`, `SmartCardService`, `TopUpQrService`, `FirebaseSyncService`, `FootballMemberApplet` |
| 9 | **Cấu hình môi trường `.env`** | Đọc/ghi `ADMIN_PASSCODE`, 3 khóa PayOS (`PAYOS_CLIENT_ID`, `PAYOS_API_KEY`, `PAYOS_CHECKSUM_KEY`), `PAYOS_RETURN_URL`, `PAYOS_CANCEL_URL` và ngân hàng mặc định từ `.env` (tự động reload, bị `.gitignore` bỏ qua) | Hệ thống / Admin | `EnvConfig`, `TopUpQrService`, `MainFrame` |

---

## 4. Chi tiết chuyên sâu 4 luồng kỹ thuật cốt lõi

### 4.1. Luồng xử lý ảnh đại diện để lưu vào thẻ và đọc ra

Do bộ nhớ EEPROM của thẻ thông minh Java Card rất hạn chế và mỗi gói APDU ngắn (Short APDU) chỉ truyền tối đa 255 bytes, hệ thống thiết kế một pipeline **4 giai đoạn** thuần JDK (không cần thư viện xử lý ảnh ngoài) kết hợp **APDU Chunking** và **mã hóa AES-128-CBC**.

#### A. Tham số kỹ thuật (`CardConstants`)
- `AVATAR_CHUNK_SIZE = 200` bytes/gói APDU.
- `MAX_AVATAR_PLAIN_LEN = 6.128` bytes (nhỏ hơn `6.144` để luôn đủ chỗ pad bội số 16 bytes cho AES-128-CBC).
- `MAX_AVATAR_CIPHER_LEN = 6.144` bytes (bội số của 16: $384 \times 16 = 6.144$).

#### B. Luồng nén ảnh & ghi xuống thẻ (Upload → Compress → Chunk → AES → EEPROM)

| Bước | Thành phần / Hàm thực thi | Mô tả chi tiết xử lý |
| :---: | :--- | :--- |
| 1 | `MainFrame.onChooseAvatarImage()` | Mở `JFileChooser` lọc định dạng `JPG / JPEG / PNG`. *(Hoặc tải từ `avatarUrl` trên Firestore qua `SwingWorker` trong `onFindFirebaseUser()`).* |
| 2 | `SmartCardService.compressAvatarFromFile(File)` / `compressAvatarFromUrl(String)` | Đọc ảnh nguồn vào `BufferedImage` bằng `ImageIO.read(...)` (có timeout 4 giây nếu tải qua URL). |
| 3 | `SmartCardService.compressAvatar(BufferedImage)` | **Bước 3a — Crop vuông trung tâm:** Tính $s = \min(W, H)$, cắt ảnh con tại tọa độ $((W-s)/2, (H-s)/2)$ kích thước $s \times s$.<br>**Bước 3b — Resize chuẩn hóa:** Tạo ảnh `100 × 100` kiểu `BufferedImage.TYPE_INT_RGB`, tô nền trắng (`Color.WHITE`, xử lý sạch ảnh PNG trong suốt) và vẽ bằng `KEY_INTERPOLATION_BICUBIC` + `KEY_ANTIALIASING_ON`.<br>**Bước 3c — Nén JPEG thích ứng (`encodeJpeg`):** Thử lần lượt 5 mức chất lượng `0.80 → 0.65 → 0.50 → 0.35 → 0.22`; dừng ngay ở mức đầu tiên đạt `length <= 6.128 bytes`.<br>**Bước 3d — Fallback:** Nếu ảnh quá nhiều chi tiết vẫn vượt 6.128B, tự động hạ kích thước xuống `72 × 72` và nén ở mức `0.50f`. Nếu vẫn vượt → ném `IOException`. |
| 4 | `MainFrame.onChooseAvatarImage()` | Lưu tạm mảng byte đã nén vào `pendingAvatarBytes`, đặt cờ `avatarDirty = true`, hiển thị xem trước ngay lên `profileAvatarView` (`UiTheme.AvatarView`) kèm dung lượng KB. |
| 5 | `MainFrame.onSavePersonalInfo()` → `SmartCardService.saveAvatar(byte[] jpegBytes)` | Kiểm tra `jpegBytes.length <= 6128`. Nếu đã xác thực PIN, gọi `verifyOperationSignature("SAVE_AVATAR", ...)` để xác thực chữ ký số RSA trước khi ghi. |
| 6 | **Vòng lặp APDU Chunking** trong `SmartCardService.saveAvatar(...)` | Tính số gói $N = \lceil \text{len} / 200 \rceil$. Lặp $i = 0 \dots N-1$:<br>- Cắt mảnh 200 bytes (gói cuối có thể ngắn hơn).<br>- Đặt `P1 = i` (chỉ số gói), `P2 = (i == N-1) ? 0x01 : 0x00` (cờ gói cuối).<br>- Gửi lệnh `INS_SET_AVATAR_CHUNK (0x25)`.<br>*(Trường hợp xóa ảnh: gửi 1 gói duy nhất `P1=0x00, P2=0x01, data=null`).* |
| 7 | `FootballMemberApplet.setAvatarChunk(APDU)` | - Gọi `checkPinValidated()` (yêu cầu PIN hợp lệ & `sessionMasterKey` đã mở trong RAM).<br>- Khi `chunkIdx == 0`: reset `stagingAvatarLen = 0` và xóa trắng `avatarWorkBuffer`. Nếu `len == 0 && P2 == 0x01` → xóa trắng `encryptedAvatar` và kết thúc.<br>- Nối dữ liệu từng gói vào `avatarWorkBuffer`.<br>- Khi nhận gói cuối (`P2 == 0x01`): tính `paddedLen` là bội số 16 gần nhất, đệm `0x00` phần dư, gọi `aesCipher.init(sessionMasterKey, MODE_ENCRYPT, aesIv)` mã hóa toàn khối vào `encryptedAvatar[6144]`, lưu `plainAvatarLen` và `encryptedAvatarLen`, sau đó **xóa trắng `avatarWorkBuffer`**. |
| 8 | `SmartCardService.send(...)` → `persistEepromIfConfigured()` | Khi nhận `P2 == 0x01` (gói cuối thành công `9000`), tự động xuất snapshot `FBC4` và ghi atomic xuống file `data/cards/<cardId>.eeprom`. |

#### C. Luồng đọc ảnh từ thẻ & hiển thị lên giao diện
1. `MainFrame.onReadPersonalInfo()` gọi `SmartCardService.readAvatar()`.
2. `SmartCardService.readAvatar()` xác thực ký số RSA (`READ_AVATAR`), sau đó lặp `i = 0, 1, 2...` gửi `INS_GET_AVATAR_CHUNK (0x26)` với `P1 = i`.
3. Trên chip, `FootballMemberApplet.getAvatarChunk(APDU)` kiểm tra `checkPinValidated()`, giải mã `encryptedAvatar` vào `avatarWorkBuffer` bằng `sessionMasterKey + aesIv`, trích 200 bytes từ `offset = i * 200` trả về, và xóa trắng `avatarWorkBuffer` ngay sau khi trích.
4. `SmartCardService.readAvatar()` ghép tất cả các mảnh vào `ByteArrayOutputStream`, dừng khi mảnh trả về rỗng hoặc `< 200 bytes`.
5. `MainFrame.applyLoadedAvatarToViews(byte[])` truyền mảng byte JPEG vào `UiTheme.AvatarView.setAvatarBytes(...)` (`ImageIO.read` + vẽ bo tròn/bo góc bằng `Graphics2D` khử răng cưa) trên thẻ trực quan bên trái (`48×48`), chế độ xem bảng (`108×108`) và form chỉnh sửa (`108×108`).

---

### 4.2. Luồng xác thực chữ ký số RSA-1024 (Chống giả mạo & Toàn vẹn thao tác)

#### A. Sinh khóa & Bảo vệ khóa bí mật trên chip
- Ngay trong constructor `FootballMemberApplet()`, thẻ tự sinh cặp khóa **RSA-1024** (`KeyPair.ALG_RSA`, `KeyBuilder.LENGTH_RSA_1024`) và đối tượng ký `Signature.ALG_RSA_SHA_PKCS1` (`SHA1withRSA`).
- **Khóa công khai (`rsaPublicKey`)** được phép xuất qua `INS_GET_PUBLIC_KEY (0x40)` (`P1=0x00`: Modulus 128B, `P1=0x01`: Exponent) và đồng bộ lên trường `cardPublicKey` (Base64 X.509) trong Firestore `users/{uid}` khi cấp thẻ hoặc lưu hồ sơ.
- **Khóa bí mật (`rsaPrivateKey`)** chỉ dùng nội bộ trong `signChallenge(APDU)` (`INS_SIGN_CHALLENGE = 0x41`), không có bất kỳ lệnh APDU nào cho phép đọc ra ngoài.

#### B. Luồng xác thực khi cắm thẻ (`authenticateInsertedCardWithRsa`)

| Bước | Hàm thực thi | Xử lý cụ thể |
| :---: | :--- | :--- |
| 1 | `MainFrame.onInsertCard()` / `onAdminLoadSelectedCardToPos()` / `onUnblockWithPuk()` | Sau khi nạp thẻ vào đầu đọc, gọi `authenticateInsertedCardWithRsa()` **trước khi mở hộp thoại nhập PIN**. |
| 2 | `MainFrame.authenticateInsertedCardWithRsa()` | Kiểm tra nếu thẻ đang khóa (`summary.locked`) thì báo trạng thái khóa để dùng PUK. Nếu không khóa, đọc `cardId` công khai (`INS_GET_CARD_ID`) và nếu đang trực tuyến gọi `FirebaseSyncService.fetchRegisteredPublicKeyByCardId(cardId)` để lấy `cardPublicKey` đã đăng ký trên máy chủ. |
| 3 | `SmartCardService.authenticateCardOnInsert(serverPubKey)` | - Đọc `cardPubKey = getCardRsaPublicKey()` từ chip.<br>- Nếu có `serverPubKey`: giải mã Base64 X.509 (`decodePublicKeyBase64`), so sánh từng byte `Arrays.equals(cardPubKey.getEncoded(), serverPubKey.getEncoded())`. **Nếu lệch → ném ngay `CardException(SW_RSA_AUTH_FAILED = 0x6988)` cảnh báo thẻ giả mạo!** |
| 4 | `SmartCardService.executeSignedChallenge(...)` | - Sinh 16 bytes nonce ngẫu nhiên bằng `SecureRandom`.<br>- Tạo chuỗi challenge `OP|CARD_INSERT|<cardId>|<epochSec>|<hexNonce>` (`<= 120 bytes`).<br>- Gửi `INS_SIGN_CHALLENGE (0x41)` xuống `FootballMemberApplet.signChallenge(APDU)` → chip ký bằng `rsaPrivateKey` trả về 128 bytes chữ ký.<br>- POS dùng `java.security.Signature.getInstance("SHA1withRSA")` xác minh bằng khóa tin cậy (`verifyKey`). |
| 5 | Ghim phiên & Phản hồi UI | - **Nếu hợp lệ:** Ghim `trustedSessionPublicKey = verifyKey`, `rsaAuthenticatedSession = true`, tăng `verifiedOperationCount`, bắn sự kiện `signatureAuditListener` → `MainFrame.updateRsaSecurityBadge(rec)` cập nhật thẻ **`Ký số RSA-1024`** màu xanh (`Hợp lệ` / `Hợp lệ (Cloud)`) kèm dấu vân tay chữ ký.<br>- **Nếu thất bại:** Tự động gọi `cardService.ejectCard()`, xóa màn hình, đổi badge sang **`Giả mạo!`** màu đỏ và hiển thị hộp thoại cảnh báo từ chối thẻ. |
| 6 | Đối chiếu bổ sung theo `UID` trong `MainFrame.doVerifyPin(pin)` | Sau khi nhập PIN và đọc được `firebaseUid`, nếu phiên chưa đối chiếu Cloud (ví dụ lúc cắm chưa có `cardId`), gọi `fetchRegisteredPublicKeyByUid(uid)` → `cardService.pinTrustedServerPublicKey(uidPubKey)`. Nếu không khớp → hủy PIN & rút thẻ ngay lập tức. |

#### C. Luồng xác thực ký số trước **mọi thao tác** trên thẻ
Mọi hàm thao tác trong `SmartCardService` đều gọi **`verifyOperationSignature(actionCode, actionLabel, payloadDetail)`** trước khi phát lệnh APDU thực thi:
1. Kiểm tra lại `cardPubKey` trên thẻ hiện tại có khớp tuyệt đối với `trustedSessionPublicKey` đã ghim đầu phiên không (phát hiện trường hợp tráo thẻ giữa chừng).
2. Sinh challenge mới gắn `actionCode` + tóm tắt dữ liệu + timestamp + 16B `SecureRandom` nonce → chip ký bằng `rsaPrivateKey` → POS xác minh bằng `SHA1withRSA`.
3. Nếu chữ ký lỗi → **chặn hoàn toàn thao tác trước khi bất kỳ APDU ghi/trừ tiền nào được gửi xuống chip**.
4. Danh sách đầy đủ các `actionCode` được bảo vệ:
   - `CARD_INSERT` (Cắm thẻ), `REFRESH_CARD` (Làm mới thẻ)
   - `TOP_UP` (Chủ thẻ nạp tiền qua QR PayOS đã được ngân hàng xác nhận — đính kèm chữ ký & mã giao dịch ngân hàng lưu lên `card_transactions`)
   - `ADMIN_TOP_UP` (Admin nạp tiền trực tiếp vào thẻ qua Khe 3 — xác thực RSA-1024 trước khi cộng tiền)
   - `PAY_SERVICE` (Thanh toán dịch vụ — trả về `PayResult.rsaSignatureBase64` lưu lên `card_transactions`)
   - `PAY_BOOKING` (Check-in đặt sân / Thu tiền sân vãng lai — lưu chữ ký lên cả `bookings` và `card_transactions`)
   - `REDEEM_REWARD` (Đổi quà — đính kèm chữ ký lưu lên `card_transactions`)
   - `SAVE_INFO`, `READ_INFO`, `SAVE_AVATAR`, `READ_AVATAR`
   - `CHANGE_PIN`, `CHANGE_PUK`

---

### 4.3. Luồng mã hóa Master Key & Bọc khóa 3 khe bằng KDF (Key Hierarchy)

#### A. Nguyên lý bảo vệ Master Key (Không lưu khóa bản rõ)
Thay vì lưu trực tiếp khóa AES dùng để mã hóa dữ liệu trong EEPROM, `FootballMemberApplet` triển khai mô hình **phân cấp khóa 2 tầng (Master Key + Key Encryption Keys)** với **3 khe bọc độc lập (3 Key Slots)**:
- **Master Key (`MK` — 16 bytes AES-128):** Sinh ngẫu nhiên 1 lần duy nhất lúc khởi tạo thẻ (`RandomData.ALG_SECURE_RANDOM`). `MK` là khóa duy nhất mã hóa `encryptedPersonalInfo` và `encryptedAvatar` (kết hợp `aesIv` 16 bytes).
- **Trong RAM (`sessionMasterKey`):** Khai báo kiểu `KeyBuilder.TYPE_AES_TRANSIENT_RESET`. Chỉ được nạp `MK` sau khi giải mã thành công Khe 1 bằng PIN; tự động xóa trắng (`clearKey()`) khi rút thẻ (`deselect`), khóa thẻ (`lockCard`), hủy phiên (`resetPinValidation`), đổi/mở khóa PIN hoặc nạp lại snapshot (`importEepromSnapshot`).
- **Trong EEPROM & file `.eeprom` (`FBC4`):** **Tuyệt đối không tồn tại `MK` bản rõ.** Chỉ lưu 3 khe bọc mã hóa (mỗi khe 64 bytes).

#### B. Hàm dẫn xuất khóa (KDF) & Kiểm chứng toàn vẹn (KCV)
1. **Dẫn xuất `KEK` (`FootballMemberApplet.deriveKek`):**
   - Dùng `MessageDigest.ALG_SHA_256` lặp **`KDF_ITERATIONS = 1000`** vòng với `salt` 16 bytes ngẫu nhiên riêng của từng khe:
     - Vòng 0: $H_0 = \text{SHA256}(\text{secret} \parallel \text{salt}_{16} \parallel \text{"FBC-KDF-V1"})$
     - Vòng $i \in [1..999]$: $H_i = \text{SHA256}(H_{i-1} \parallel \text{secret} \parallel \text{salt}_{16})$
   - Lấy 16 bytes đầu của $H_{999}$ làm khóa bọc `KEK` (AES-128).
2. **Tính `KCV` (`computeMasterKeyKcv`):**
   - $\text{KCV}_{16} = \text{SHA256}(\text{MK}_{16} \parallel \text{"FBC-MK-KCV"})[0..15]$.
3. **Bọc khe (`wrapMasterKeyIntoSlot`):**
   - Sinh ngẫu nhiên `slotSalt[16]` và `slotWrapIv[16]` mới.
   - Ghép 32 bytes bản rõ `[MK(16B) || KCV(16B)]`, mã hóa bằng `AES-128-CBC-NOPAD(KEK, slotWrapIv)` lưu vào `slotWrapped[32]`.
   - Xóa trắng toàn bộ biến tạm `kek16`, `plain32`, `tempKekKey.clearKey()` trong khối `finally`.
4. **Mở khe (`unwrapMasterKeyFromSlot`):**
   - Dẫn xuất lại `KEK` từ `secret + slotSalt`, giải mã `slotWrapped[32]` ra `plain32`.
   - Tính lại `expectedKcv` từ `plain32[0..15]` và đối chiếu với `plain32[16..31]` bằng `Util.arrayCompare(...)`.
   - Nếu lệch (sai khóa hoặc khe bị sửa đổi) → xóa trắng bộ đệm và ném `SW_KEY_UNWRAP_FAILED (0x6989)`.

#### C. Vòng đời của 3 Khe khóa trong từng nghiệp vụ

| Nghiệp vụ | Hàm xử lý trên Applet | Thao tác trên 3 Khe khóa | Có phải mã hóa lại dữ liệu không? |
| :--- | :--- | :--- | :---: |
| **Khởi tạo thẻ mới** | `FootballMemberApplet()` → `wrapMasterKeyIntoAllSlots(...)` | Sinh `MK` ngẫu nhiên → bọc vào **Khe 1** (`123456`), **Khe 2** (`888888`), **Khe 3** (`ADMIN_RECOVERY_SECRET`) → xóa trắng `MK` bản rõ. | Chưa có dữ liệu |
| **Đăng nhập (PIN)** | `verifyPin(APDU)` | Kiểm tra `OwnerPIN` đúng → mở **Khe 1** bằng `KEK_PIN` → nạp `MK` vào `sessionMasterKey` (RAM). | Không |
| **Đổi mã PIN** | `changePin(APDU)` | Lấy `MK` từ `sessionMasterKey` → cập nhật `OwnerPIN` → sinh `pinSalt/pinWrapIv` mới bọc lại **Khe 1** → xóa `sessionMasterKey` (bắt xác thực lại bằng PIN mới). | **Không** (giữ nguyên bản mã) |
| **Đổi mã PUK** | `changePuk(APDU)` | Kiểm tra `PUK cũ` → mở **Khe 2** lấy tạm `MK` → cập nhật `OwnerPIN` PUK → sinh `pukSalt/pukWrapIv` mới bọc lại **Khe 2** → xóa `MK` tạm. | **Không** |
| **Quên PIN (dùng PUK)** | `unblockPin(APDU)` | Kiểm tra `PUK` đúng → mở **Khe 2** bằng `KEK_PUK` lấy lại **đúng `MK` gốc** → đặt `PIN mới` & bọc lại **Khe 1** bằng `KEK_PIN_mới` → mở khóa thẻ & xóa `MK` khỏi RAM. | **Không** (bảo toàn 100% dữ liệu & ảnh) |
| **Admin xem/sửa hồ sơ** | `adminDecryptPersonalInfo`, `adminDecryptAvatar`, `adminUpdateProfile` | Mở **Khe 3** bằng `ADMIN_RECOVERY_SECRET` vào `tempKekKey` → giải mã/mã hóa hồ sơ & ảnh → xóa trắng `MK` và `tempKekKey` ngay (không chạm `sessionMasterKey`). | Chỉ mã hóa lại phần vừa sửa |
| **Admin nạp tiền trực tiếp** | `adminTopUp(adminSecret, amount, nowSec)` | Mở & kiểm chứng KCV **Khe 3** bằng `ADMIN_RECOVERY_SECRET` (chặn nếu sai khóa `0x6989` hoặc thẻ bị khóa `0x6983`) → cộng `balance`, ghi `TX_TOP_UP` vào Ring Buffer, xóa trắng `MK` tạm. | **Không** (không cần PIN chủ thẻ) |
| **Quên cả PIN lẫn PUK** | `adminRecoverPinAndPuk(...)` | Mở **Khe 3** lấy lại `MK` gốc → đặt lại `PIN` & `PUK` mới → bọc lại cả **Khe 1** & **Khe 2**, bật `firstLoginFlags` bắt đổi lại ở lần đăng nhập kế tiếp. | **Không** (bảo toàn 100% dữ liệu & ảnh) |

---

### 4.4. Luồng lưu dữ liệu xuống thẻ và đọc dữ liệu từ thẻ (End-to-End)

#### A. Chiều lưu dữ liệu cá nhân & ảnh xuống thẻ
```text
[Tab Chủ thẻ: Sửa thông tin -> bấm "Lưu"]
  1. MainFrame.onSavePersonalInfo()
     ├── Thu thập 6 trường vào CardModels.MemberInfo (cardId, firebaseUid, fullName, phone, dob, teamName)
     ├── Gọi SmartCardService.savePersonalInfo(info)
     │     ├── SmartCardService.validatePersonalInfo(info)
     │     │     ├── validatePhoneNumber(): Regex ^(0|\+84)[35789]\d{8}$
     │     │     └── validateDateOfBirth(): dd/MM/uuuu (ResolverStyle.STRICT, không vượt ngày hiện tại, <= 120 tuổi)
     │     ├── SmartCardService.verifyOperationSignature("SAVE_INFO", ...)  [Ký số RSA-1024]
     │     └── SmartCardService.writePersonalInfoPayload(info)
     │           ├── Nếu có cardId -> setCardId() -> INS_SET_CARD_ID (0x23) -> FootballMemberApplet.setCardId()
     │           ├── Serialize chuỗi: "cardId|firebaseUid|fullName|phone|dob|teamName" (UTF-8, <= 208B)
     │           └── Gửi INS_SET_PERSONAL_INFO (0x20) -> FootballMemberApplet.setPersonalInfo()
     │                 ├── checkPinValidated() (PIN hợp lệ & sessionMasterKey đang mở trong RAM)
     │                 ├── Zero-padding lên bội số 16 bytes (tối đa 224 bytes)
     │                 ├── AES-128-CBC Encrypt bằng sessionMasterKey + aesIv -> lưu encryptedPersonalInfo
     │                 └── Xóa trắng mảng plaintext tạm trong RAM
     ├── Nếu avatarDirty == true -> SmartCardService.saveAvatar(pendingAvatarBytes) [Ký RSA + Chunking 200B + AES]
     ├── SmartCardService.send() tự gọi persistEepromIfConfigured()
     │     └── FootballMemberApplet.exportEepromSnapshot() [đóng gói nhị phân FBC4]
     │     └── Ghi ra file tạm *.tmp rồi Files.move(..., ATOMIC_MOVE) thay thế data/cards/<cardId>.eeprom
     ├── SmartCardService.migrateStoragePath() (nếu là thẻ mới từ virtual_card.eeprom -> gom về data/cards/<cardId>.eeprom)
     ├── MainFrame.syncCardStateToFirebase(true) -> đồng bộ cardId, số dư, điểm, hạng, cardPublicKey lên Firestore
     └── Cập nhật thẻ trực quan bên trái, refresh bảng VIEW (refreshMemberInfoTable) và chuyển về trạng thái VIEW
```

#### B. Chiều đọc dữ liệu cá nhân & ảnh từ thẻ
```text
[Tab Chủ thẻ: Quẹt thẻ -> Nhập PIN -> (Bảng vẫn trống) -> bấm "Đọc thông tin từ thẻ"]
  1. MainFrame.onReadPersonalInfo()
     ├── Gọi SmartCardService.readPersonalInfo()
     │     ├── SmartCardService.verifyOperationSignature("READ_INFO", ...)  [Ký số RSA-1024]
     │     └── Gửi INS_GET_PERSONAL_INFO (0x21) -> FootballMemberApplet.getPersonalInfo()
     │           ├── checkPinValidated() (bắt buộc PIN hợp lệ & sessionMasterKey đã mở trong RAM)
     │           ├── AES-128-CBC Decrypt encryptedPersonalInfo bằng sessionMasterKey + aesIv
     │           └── Trả đúng plainInfoLen bytes UTF-8 (loại bỏ padding)
     │     └── CardModels.MemberInfo.deserialize(raw) tách chuỗi theo ký tự '|' -> trả về MemberInfo
     ├── Gọi SmartCardService.readAvatar() [Ký RSA -> vòng lặp INS_GET_AVATAR_CHUNK 200B -> ghép JPEG]
     ├── Đặt memberTableLoaded = true
     ├── applyLoadedAvatarToViews(avatar) -> hiển thị ảnh lên thẻ trái, VIEW & EDIT
     ├── syncEditFieldsFromCurrentMember() -> điền sẵn vào form EDIT
     ├── refreshMemberInfoTable() -> đổ 8 dòng (Mã thẻ, Họ tên, SĐT, Ngày sinh, Đội bóng, Hạng, Số dư, Điểm) vào bảng 2 cột
     └── updateViewTableStatus() -> đổi trạng thái xanh lục & mở khóa nút "Sửa thông tin"
```

---

### 4.5. Luồng nạp tiền 2 phương thức an toàn & Cấu hình môi trường (`.env`)

#### A. Quản lý bí mật bằng file môi trường `.env` (`EnvConfig`)
Mật khẩu Quản trị (`ADMIN_PASSCODE`) và 3 khóa kết nối cổng thanh toán PayOS **không bao giờ hardcode trong mã nguồn**, **không lưu trong `data/admin_payment.properties`** và **không đẩy lên Firestore / Git** (`.env`, `.env.local` đã nằm trong `.gitignore`, chỉ đẩy file mẫu `.env.example`):

| Biến môi trường trong `.env` | Bắt buộc | Vai trò & Nơi sử dụng |
| :--- | :---: | :--- |
| `ADMIN_PASSCODE` | **Có** | Mật khẩu mở chế độ Quản trị Admin (`MainFrame.onToggleAdminMode` → `EnvConfig.verifyAdminPasscode` dùng so sánh hằng số thời gian `MessageDigest.isEqual`). |
| `PAYOS_CLIENT_ID` | Có (cho QR) | Header `x-client-id` gọi PayOS API v2 (`TopUpQrService`). |
| `PAYOS_API_KEY` | Có (cho QR) | Header `x-api-key` gọi PayOS API v2 (`TopUpQrService`). |
| `PAYOS_CHECKSUM_KEY` | Có (cho QR) | Khóa bí mật ký `HMAC-SHA256` yêu cầu tạo link thanh toán PayOS (`hmacSha256Hex`). |
| `PAYOS_RETURN_URL` / `PAYOS_CANCEL_URL` | Tùy chọn | URL chuyển hướng mặc định khi thanh toán qua trang web PayOS. |
| `ADMIN_BANK_ID`, `ADMIN_BANK_NAME`, `ADMIN_BANK_ACCOUNT_NUMBER`, `ADMIN_BANK_ACCOUNT_NAME` | Tùy chọn | Thông tin ngân hàng công khai mặc định của Admin (đồng bộ với `data/admin_payment.properties` và Firestore `app_config/admin_payment`). |

- **Thứ tự ưu tiên đọc (`EnvConfig.get`):** File `.env` (tự động phát hiện theo `mtime` & hỗ trợ `EnvConfig.reload()` ngay khi đang chạy) → Biến môi trường hệ điều hành (`System.getenv`) → Java System Property (`-DKEY=VALUE`) → Giá trị mặc định.
- **Cập nhật an toàn (`EnvConfig.updateKeys`):** Khi Admin lưu cấu hình từ nút **`Cấu hình QR / PayOS`**, `TopUpQrService.saveLocalConfig` chỉ ghi thông tin ngân hàng công khai vào `data/admin_payment.properties`, còn 3 khóa PayOS được ghi trực tiếp vào `.env` (giữ nguyên toàn bộ comment và các biến khác).

#### B. Cách 1 — Chủ thẻ nạp tiền qua mã QR PayOS (Tự động đối soát ngân hàng — Chống gian lận)

> **Nguyên tắc chống lỗ hổng nạp khống:** Giao diện QR **tuyệt đối không có nút để người dùng tự bấm xác nhận đã chuyển khoản** và **không fallback sang VietQR chưa kiểm chứng**. Tiền chỉ được tự động cộng vào chip thẻ sau khi máy chủ PayOS xác nhận tiền thật đã vào tài khoản ngân hàng của Admin.

| Bước | Hàm thực thi | Xử lý cụ thể |
| :---: | :--- | :--- |
| 1 | `MainFrame.onTopUp()` | Kiểm tra đã quẹt thẻ, đã nhập PIN, số tiền `>= 2.000 VND` (`MIN_PAYOS_AMOUNT_VND`), kiểm tra mất thẻ trên Cloud (`ensureCardNotReportedLostOnCloud`). Đọc cấu hình qua `TopUpQrService.loadConfig(...)`; nếu thiếu 1 trong 3 khóa PayOS trong `.env` → báo lỗi hướng dẫn cấu hình `.env` (hoặc nhờ Admin nạp ở Cách 2) và **dừng ngay**. |
| 2 | `TopUpQrService.createVerifiedPayOsSession(...)` (chạy nền `SwingWorker`) | - Sinh `orderCode` duy nhất, `description` ≤ 25 ký tự (`NAP <CardID> <6 ký tự>`), thời hạn `QR_EXPIRE_MINUTES = 15` phút.<br>- Ký `HMAC-SHA256` bằng `PAYOS_CHECKSUM_KEY` theo chuẩn PayOS (`amount&cancelUrl&description&orderCode&returnUrl`).<br>- Gửi `POST https://api-merchant.payos.vn/v2/payment-requests`.<br>- Kiểm tra nghiêm ngặt `code == "00"`, `respOrderCode == orderCode`, `respAmount == amountVnd` và `qrCode` không rỗng. Nếu lỗi → ném `TopUpQrException`. |
| 3 | `MainFrame.createTopUpQrDialog(...)` + `TopUpQrService.fetchScannablePayOsQrImage(...)` | - Kết xuất mã QR thật trực tiếp từ chuỗi EMVCo `session.qrRawData` (`data.qrCode` của PayOS, tuyệt đối không vẽ QR giả mô phỏng).<br>- Hiển thị số tiền, ngân hàng (tra theo mã `bin` từ `BIN_TO_BANK_NAME`), STK + nội dung CK kèm nút `Sao chép`, mã đơn `#orderCode` và đếm ngược `15:00`.<br>- Chỉ hiển thị 3 nút an toàn: **`Kiểm tra giao dịch`**, **`Mở trang PayOS`** (`checkoutUrl`), **`Hủy giao dịch`**. |
| 4 | **Tự động đối soát mỗi 3 giây** → `TopUpQrService.verifyPayOsPayment(...)` | - Gọi `GET https://api-merchant.payos.vn/v2/payment-requests/{orderCode}` bằng `x-client-id` & `x-api-key` của Admin.<br>- `parsePayOsStatusResponse()` phân tích `code`, `status`, `orderCode`, `amount`, `amountPaid`, `amountRemaining`, `transactions[0].reference`.<br>- `isBankConfirmedPaid(orderCode, amount)` **chỉ trả về `true`** khi thỏa mãn đồng thời: `code == "00"`, `status == "PAID"`, khớp `orderCode`, `amountPaid >= amount`, `amountRemaining <= 0`.<br>- Nếu người dùng chuyển thiếu tiền (`0 < amountPaid < amount`) → chỉ hiện cảnh báo số tiền còn thiếu, **không cộng vào thẻ**. |
| 5 | `MainFrame.completeUserQrTopUp(...)` | - Kiểm tra kép `isBankConfirmedPaid` và khóa chống nạp lặp (`completed` + `creditedPayOsOrders.add(orderCode)`).<br>- Gọi `cardService.topUp(amount)` (tự động **ký số RSA-1024 `TOP_UP`**, cộng `balance`, ghi `TX_TOP_UP` vào Ring Buffer, lưu atomic `FBC4`).<br>- Đồng bộ Firestore (`syncCardToUser` và `recordCardTransaction` kèm mã đơn PayOS + mã giao dịch ngân hàng `reference` + chữ ký RSA), làm mới số dư và báo thành công. |
| 6 | Hủy / Đóng / Hết hạn 15 phút | Dừng toàn bộ timer và gọi nền `TopUpQrService.cancelPayOsOrder(...)` (`POST /v2/payment-requests/{orderCode}/cancel`) để vô hiệu hóa mã QR trên PayOS, tránh chuyển nhầm sau khi hủy. |

#### C. Cách 2 — Admin nạp tiền trực tiếp cho thành viên (Tab Quản trị)

| Bước | Hàm thực thi | Xử lý cụ thể |
| :---: | :--- | :--- |
| 1 | `MainFrame.onAdminTopUpSelectedUser()` hoặc nhấp đúp dòng → `createAdminMemberDetailDialog(row, "TOPUP")` | Admin chọn 1 thành viên đã có thẻ bấm **`Nạp tiền thành viên`**, hoặc nhấp đúp mở hồ sơ rồi bấm **`Nạp tiền vào thẻ`**. Hệ thống định vị file thẻ qua `resolveLocalCardFile(cardId)` (kiểm tra `data/cards/<cardId>.eeprom`, `data/virtual_card.eeprom` và thẻ đang cắm trên POS `isCardCurrentlyInserted`). |
| 2 | Nhập số tiền & Xác nhận | Admin nhập số tiền (hoặc chọn chip `+100.000`, `+200.000`, `+500.000`, `+1.000.000`), nhập ghi chú giao dịch rồi bấm **`Cộng tiền vào thẻ`** → hộp thoại xác nhận hiển thị rõ *Số dư hiện tại → Số tiền cộng → Số dư mới dự kiến*. |
| 3 | `SmartCardService.adminTopUpInsertedCard(amount)` hoặc `adminTopUpOnDisk(cardFile, amount)` | - Từ chối nếu thẻ đang khóa (`SW_CARD_LOCKED`) hoặc `amount <= 0`.<br>- Tự động gọi `verifyOperationSignature("ADMIN_TOP_UP", ...)` xác thực **chữ ký số RSA-1024** của chip.<br>- Gọi `FootballMemberApplet.adminTopUp(ADMIN_RECOVERY_SECRET, amount, nowSec)`: xác thực **Khe 3 Admin KCV** (không cần PIN chủ thẻ; sai khóa ném `0x6989`), cộng `balance`, ghi Ring Buffer `TX_TOP_UP`, lưu atomic `FBC4`. |
| 4 | Đồng bộ Cloud & Làm mới giao diện | Gọi `firebaseService.syncCardToUser(...)` và `recordCardTransaction(..., "topup", amount, 0, note, "", rsaSignatureBase64)`. Cập nhật ngay số dư trên bảng Quản trị (`tblAdminUsers`), bảng chi tiết `VIEW` và giao diện POS (nếu thẻ đó đang cắm trên đầu đọc). |

---

## 5. Chi tiết các luồng nghiệp vụ khác & hàm thực thi

### 5.1. Luồng Quẹt thẻ, Kiểm tra mất thẻ, PIN & Đổi PIN/PUK lần đầu
1. **Chọn & nạp thẻ (`MainFrame.onInsertCard`):**
   - Quét thư mục `data/cards/*.eeprom` và `data/virtual_card.eeprom` qua `collectAvailableVirtualCards()` + `buildCardOption()` (đọc `cardId` công khai & trạng thái khóa qua `SmartCardService.readCardIdFromDisk` / `readSummaryFromDisk`).
   - Nạp thẻ vào `jCardSim` qua `insertNewSimulatedCard()` / `insertOrReinsertCard()` / `switchCardFile()`.
   - Gọi `authenticateInsertedCardWithRsa()` xác thực chữ ký số RSA trước khi cho nhập PIN.
2. **Xác thực PIN & Kiểm tra báo mất (`MainFrame.onQuickVerifyPin` → `doVerifyPin`):**
   - Gọi `cardService.verifyPin(pin)`: kiểm tra `OwnerPIN` (sai quá 3 lần tự khóa thẻ `SW_CARD_LOCKED`) và giải mã Khe 1 nạp `MK` vào RAM.
   - Kiểm tra trạng thái báo mất/khóa trên Cloud qua `ensureCardNotReportedLostOnCloud()` → `FirebaseSyncService.checkCardStatusOnCloud(uid)`: nếu trên App Android khách đã báo `lost` hoặc Admin đã `locked` → tự động gọi `cardService.lockCardEmergency()` khóa ngay chip thẻ.
   - Đối chiếu khóa công khai theo `UID` (`pinTrustedServerPublicKey`).
3. **Bắt buộc đổi PIN & PUK lần đầu (`createFirstLoginPinPukDialog` → `SmartCardService.completeFirstLoginChange`):**
   - Mọi thẻ mới cấp đều có `PIN = 123456`, `PUK = 888888` và `firstLoginFlags = FLAG_MUST_CHANGE_PIN | FLAG_MUST_CHANGE_PUK`.
   - Khi `sumCheck.requiresFirstLoginChange() == true`, giao diện **giữ nguyên trạng thái khóa** và mở hộp thoại modal bắt buộc đổi cả PIN mới (khác `123456`) lẫn PUK mới (khác `888888` và khác PIN mới).
   - `completeFirstLoginChange(...)` đổi **PUK trước, PIN sau** (để nếu nhập sai PUK mặc định thì PIN không bị đổi sớm).
   - Nếu người dùng bấm **Hủy** hoặc đóng cửa sổ: gọi `cardService.resetPinSession()` xóa xác thực PIN & `sessionMasterKey` trên chip → không thể truy cập bất kỳ chức năng nào.
4. **Mở khóa Tab Chủ thẻ (`VIEW`):**
   - Đặt `memberTableLoaded = false` → bảng thông tin ở Tab Chủ thẻ để trống kèm thông báo *"Hãy bấm 'Đọc thông tin từ thẻ'"*, đảm bảo chỉ hiển thị khi chủ thẻ chủ động đọc.

### 5.2. Luồng Tài chính, Đặt sân, Tích điểm & Đổi quà
- **Nạp tiền (2 phương thức — chi tiết tại Mục 4.5):**
  - *Cách 1 (Chủ thẻ quét mã QR PayOS):* `MainFrame.onTopUp` → `TopUpQrService.createVerifiedPayOsSession` → tự động đối soát `verifyPayOsPayment` mỗi 3 giây → chỉ tự cộng tiền (`cardService.topUp`) sau khi ngân hàng Admin xác nhận `PAID` đủ tiền.
  - *Cách 2 (Admin nạp trực tiếp):* `MainFrame.onAdminTopUpSelectedUser` / màn `TOPUP` trong hồ sơ thành viên → `SmartCardService.adminTopUpInsertedCard` / `adminTopUpOnDisk` (ký RSA + xác thực Khe 3, không cần PIN chủ thẻ).
- **Thanh toán dịch vụ & Đặt sân (`onPayService`, `onPaySelectedBooking`, `onPayManualPitch` → `SmartCardService.pay` → `FootballMemberApplet.pay`):**
  - Tab **Đặt sân** tách rõ 2 khối độc lập:
    1. *Đơn đặt sân trước từ ứng dụng:* Tải từ `fetchUnpaidBookingsForUser(uid)`, chọn đơn → `onPaySelectedBooking()` trừ đúng `b.totalAmount`, đánh dấu đơn trên Firestore qua `markBookingPaidAndCheckedIn(bookingId, cardId, rsaSignature)`.
    2. *Thu tiền sân vãng lai tại quầy:* Ô nhập tiền để trống (không gán mặc định), có cảnh báo nếu khách đang có đơn đặt trước ở bảng trên.
  - **Cơ chế tự động phân hạng & nhân điểm trên chip (`FootballMemberApplet.computeTier` & `pay`):**
    - Khi thanh toán, `balance -= amount`, `totalSpent += amount`, tính điểm gốc $\text{basePoints} = \lfloor \text{amount} / 10.000 \rfloor$:
      - **Đồng** (`totalSpent < 2.000.000`): $\times 1.0$ điểm
      - **Bạc** (`>= 2.000.000`): $\times 1.2$ điểm (`(base * 6) / 5`)
      - **Vàng** (`>= 5.000.000`): $\times 1.5$ điểm (`(base * 3) / 2`)
      - **VIP** (`>= 10.000.000`): $\times 2.0$ điểm (`base * 2`)
- **Đổi quà (`onRedeemReward` → `SmartCardService.redeemReward` → `FootballMemberApplet.redeemReward`):**
  - Ký số RSA (`REDEEM_REWARD`) → trừ `loyaltyPoints` trên chip → ghi Ring Buffer (`TX_REDEEM_GIFT`, `pointsDelta = -pointsCost`) → đồng bộ Firestore kèm chữ ký RSA.
- **Ring Buffer 5 giao dịch gần nhất (`txHistoryBuffer`):**
  - Mảng vòng `65 bytes` (`5 × 13 bytes`, mỗi bản ghi `[1B type][4B amount][4B pointsDelta][4B timestampSec]`). Đọc ra theo thứ tự mới nhất → cũ nhất qua `INS_GET_TX_HISTORY (0x34)`.

### 5.3. Luồng Quản trị Admin
- **Phân quyền (`onToggleAdminMode` → `setAdminMode`):** Xác thực mật khẩu Admin đọc từ biến `ADMIN_PASSCODE` trong file môi trường `.env` (`EnvConfig.verifyAdminPasscode`, không hardcode). Khi đăng nhập thành công sẽ mở Tab **Quản trị**, hiện khung **Tra cứu thành viên** ở Tab Chủ thẻ và cho phép sửa `Mã thẻ thành viên`; thoát Admin sẽ tự động ẩn khung tra cứu và khóa quyền sửa `cardId`.
- **Cấp thẻ hàng loạt (`onAdminBatchIssueCards` → `SmartCardService.issueCardForUser`):** Chạy nền bằng `SwingWorker` với thanh tiến trình; sinh mã thẻ tuần tự (`FC-2026-0001...`), mỗi thẻ có cặp khóa AES/RSA riêng, PIN mặc định `123456`, PUK `888888`, gắn cờ `firstLoginFlags`, lưu xuống `data/cards/<cardId>.eeprom` và đồng bộ Firestore.
- **Nhấp đúp xem, sửa & nạp tiền trực tiếp (`openAdminMemberDetailDialog` → `createAdminMemberDetailDialog`):**
  - Gắn `MouseAdapter` trên `tblAdminUsers` (bỏ qua cột checkbox `0`); kết hợp nút **`Nạp tiền thành viên`** trên thanh điều khiển để mở thẳng màn `TOPUP`.
  - Đọc hồ sơ + ảnh + ví thẻ qua Khe 3 (`SmartCardService.adminReadProfileFromDisk` → `adminDecryptPersonalInfo` / `adminDecryptAvatar`), hiển thị hộp thoại 3 chế độ **VIEW** (bảng 11 trường + ảnh) ↔ **EDIT** (sửa hồ sơ + ảnh, validate SĐT/Ngày sinh) ↔ **TOPUP** (Admin cộng tiền trực tiếp vào thẻ qua RSA + Khe 3).
  - Khi bấm **Lưu**: mã hóa lưu lại chip (`adminSaveProfileToDisk` hoặc `adminUpdateInsertedCardProfile` nếu thẻ đang cắm trên POS) và cập nhật Firestore (`FirebaseSyncService.updateUserProfile`).
- **Cấu hình QR / PayOS (`onAdminConfigurePaymentQr`):** Hộp thoại cho phép Admin chọn ngân hàng, STK, tên chủ tài khoản và nhập 3 khóa PayOS (`PAYOS_CLIENT_ID`, `PAYOS_API_KEY`, `PAYOS_CHECKSUM_KEY`). Khóa PayOS chỉ lưu cục bộ vào `.env`, còn thông tin ngân hàng công khai được đồng bộ lên Firestore `app_config/admin_payment`.
- **Khóa / Mở khóa & Khôi phục khẩn cấp Slot 3 (`onAdminSetCardsLocked`):**
  - Hỗ trợ khóa/mở khóa nhiều thẻ cùng lúc; khi mở khóa có tùy chọn mở bằng **PUK** (`unlockCardFileOnDisk`) hoặc **Khôi phục khẩn cấp Khe 3** (`adminRecoverPinPukOnDisk` / `adminRecoverInsertedCardPinPuk`) giữ nguyên 100% dữ liệu mã hóa khi khách quên cả PIN lẫn PUK.
- **Cấp lại thẻ bị mất (`onAdminReplaceLostCard` → `SmartCardService.replaceLostCardForUser`):** Khóa vĩnh viễn thẻ cũ, tạo thẻ mới với cặp khóa AES & RSA mới hoàn toàn, chuyển nguyên vẹn `balance`, `loyaltyPoints`, `totalSpent` (`seedFinancialState`), đặt cờ bắt buộc đổi PIN/PUK lần đầu và đồng bộ Firestore.
- **Xuất báo cáo CSV (`onAdminExportCsv`):** Ghi file `.csv` có tiền tố **UTF-8 BOM (`\uFEFF`)** để mở bằng Microsoft Excel không bị lỗi font tiếng Việt.

---

## 6. Cấu trúc dữ liệu 2 tầng (EEPROM `FBC4` & Cloud Firestore)

### 6.1. Cấu trúc nhị phân file EEPROM (Header `FBC4`)
Xuất bởi `FootballMemberApplet.exportEepromSnapshot()` và nạp bởi `importEepromSnapshot()` (tự động nâng cấp thẻ cũ `FBC1`/`FBC2`/`FBC3` lên 3 khe bọc khóa):

| Thứ tự | Trường dữ liệu | Kích thước | Ghi chú |
| :---: | :--- | :---: | :--- |
| 1 | Magic Header | 4 bytes | `'F' 'B' 'C' '4'` |
| 2 | PIN Metadata | `1 + pinLen + 1` bytes | `pinLen`, `pinValue`, `pinTriesRemaining` |
| 3 | PUK Metadata | `1 + pukLen + 1` bytes | `pukLen`, `pukValue`, `pukTriesRemaining` |
| 4 | `cardLocked` | 1 byte | `0` = mở, `1` = khóa |
| 5 | `cardId` | `2 + cardIdLen` bytes | Mã thẻ định danh công khai |
| 6 | **Khe 1 (PIN Slot)** | **64 bytes** | `pinSalt(16) + pinWrapIv(16) + wrappedMkByPin(32)` |
| 7 | **Khe 2 (PUK Slot)** | **64 bytes** | `pukSalt(16) + pukWrapIv(16) + wrappedMkByPuk(32)` |
| 8 | **Khe 3 (Admin Slot)** | **64 bytes** | `adminSalt(16) + adminWrapIv(16) + wrappedMkByAdmin(32)` |
| 9 | `aesIv` | 16 bytes | IV mã hóa dữ liệu cá nhân & ảnh đại diện |
| 10 | Thông tin cá nhân mã hóa | `2 + 2 + encryptedInfoLen` | `plainInfoLen`, `encryptedInfoLen`, `encryptedPersonalInfo` (`<= 224B`) |
| 11 | Tài chính & Tích điểm | 12 bytes | `balance(4B)`, `loyaltyPoints(4B)`, `totalSpent(4B)` (Big-Endian) |
| 12 | Lịch sử Ring Buffer | 67 bytes | `txCount(1B)`, `txHeadIndex(1B)`, `txHistoryBuffer(65B)` |
| 13 | Cặp khóa RSA-1024 | Biến thiên | `modulus`, `publicExponent`, `privateExponent` (kèm tiền tố độ dài 2B) |
| 14 | Ảnh đại diện mã hóa | `2 + 2 + encryptedAvatarLen` | `plainAvatarLen`, `encryptedAvatarLen`, `encryptedAvatar` (`<= 6.144B`) |
| 15 | `firstLoginFlags` | 1 byte | Bit `0x01`: phải đổi PIN, Bit `0x02`: phải đổi PUK |

### 6.2. Các Collection trên Cloud Firestore (`FirebaseSyncService`)
1. **`users/{uid}`:** `displayName`, `fullName`, `email`, `phoneNumber`, `dateOfBirth`, `teamName`, `avatarUrl`, `cardId`, `cardBalance`, `loyaltyPoints`, `totalSpent`, `memberTier`, `cardStatus` (`active`/`locked`/`lost`), `cardPublicKey` (Base64 X.509 RSA-1024), `updatedAt`.
2. **`bookings/{bookingId}`:** `customerId`, `customerName`, `pitchName`, `bookingDate`, `startTime`, `endTime`, `totalAmount`, `bookingStatus`, `paymentStatus`, `matchStatus`, `paidByCardId`, `cardRsaSignature`, `checkedInAt`.
3. **`services/{serviceId}`:** `name`, `price`, `unit`, `active` (có dữ liệu mặc định khi ngoại tuyến).
4. **`rewards/{rewardId}`:** `name`, `pointsCost`, `description`, `active` (có dữ liệu mặc định khi ngoại tuyến).
5. **`card_transactions/{autoId}`:** `uid`, `cardId`, `type` (`topup`, `pay_service`, `pay_booking`, `redeem_reward`, `replace_card`), `amount`, `pointsDelta`, `description` (ghi kèm `#orderCode` PayOS & mã giao dịch ngân hàng `reference` khi nạp QR), `bookingId`, `rsaSignature`, `createdAt`.
6. **`app_config/admin_payment`:** `bankId`, `bankName`, `accountNumber`, `accountName`, `updatedAt` (chỉ lưu thông tin ngân hàng công khai của Admin; **tuyệt đối không lưu khóa PayOS hay mật khẩu Admin**).

---

## 7. Danh mục kiểm thử tự động (`FootballMemberAppletTest`)

Bộ kiểm thử JUnit 5 gồm **17 unit test** chạy trực tiếp trên `jCardSim`:
1. `testPinAuthLockAndPukUnblock` — Sai PIN 3 lần tự khóa thẻ, mở khóa bằng PUK mặc định `888888`.
2. `testChangePinWithOldPinVerification` — Xác thực PIN cũ trước khi đổi, giữ PIN mới sau khi rút & cắm lại thẻ.
3. `testChangePukAndUnblockWithNewPuk` — Đổi PUK, từ chối PUK cũ và mở khóa thành công bằng PUK mới.
4. `testAesEncryptedPersonalInfo` — Mã hóa AES-128-CBC hồ sơ cá nhân, bản mã không chứa plaintext, đọc giải mã khớp 100%.
5. `testValidatePhoneAndDateOfBirth` — Kiểm tra chặt SĐT Việt Nam và ngày sinh thực (`dd/MM/yyyy` `STRICT`, chặn ngày 29/02 năm không nhuận, ngày tương lai).
6. `testTopUpPayLoyaltyRedeemAndHistory` — Nạp tiền, thanh toán tự nâng hạng & nhân hệ số điểm, đổi quà, kiểm tra Ring Buffer 5 giao dịch.
7. `testRsaCardAuthenticity` — Kiểm tra cặp khóa RSA-1024 & chữ ký Challenge-Response.
8. `testEepromPersistenceAcrossAppRestarts` — Lưu/nạp bền vững toàn bộ trạng thái EEPROM qua các phiên khởi động lại.
9. `testAdminBatchIssueLockUnlockAndSwitchCard` — Cấp thẻ hàng loạt, khóa/mở khóa trên file đĩa, chuyển đổi thẻ POS.
10. `testReplaceLostCardPreservesBalancePointsTierAndLocksOld` — Cấp lại thẻ mất: khóa thẻ cũ, sinh RSA mới, giữ nguyên số dư/điểm/tổng chi tiêu/hạng, kiểm tra `migrateStoragePath`.
11. `testAvatarCompressionChunkingEncryptionAndPersistence` — Nén ảnh `<= 6.128B`, chặn đọc/ghi khi chưa PIN, truyền APDU Chunking 200B, lưu/nạp EEPROM bền vững & xóa ảnh.
12. `testAdminReadAndEditMemberProfilePreservesPinAndBalance` — Admin đọc/sửa hồ sơ + ảnh qua Khe 3, chủ thẻ vẫn dùng PIN cũ đọc được dữ liệu mới và giữ nguyên số dư + khóa RSA.
13. `testNewCardDefaultPinPukAndFirstLoginMandatoryChange` — Thẻ mới mặc định `123456`/`888888`, giữ cờ bắt buộc đổi qua `FBC4`, hủy phiên khóa ngay chip, hoàn tất đổi PUK-rồi-PIN và không hỏi lại ở lần đăng nhập thứ 2.
14. `testRsaSignatureVerificationOnInsertAndEveryOperationAndRejectsFakeCard` — Kiểm chứng đủ 11 thao tác tự động ký số RSA liên tiếp và chặn thẻ giả mạo khác khóa công khai (`0x6988`).
15. `testMasterKeyThreeSlotWrappingForgotPinAndAdminRecovery` — Kiểm chứng `sessionMasterKey` chỉ tồn tại trong RAM khi đã nhập PIN, định dạng `FBC4`, đổi PIN/PUK và quên PIN mở bằng PUK không làm đổi bản mã dữ liệu, chặn sai Admin secret (`0x6989`), và khôi phục khẩn cấp Slot 3 bảo toàn 100% hồ sơ & ảnh.
16. `testAdminDirectTopUpViaSlot3AndQrSessionGeneration` — Kiểm chứng Admin nạp tiền trực tiếp bằng Khe 3 + RSA (cả trên ổ đĩa lẫn khi thẻ đang cắm POS), chặn sai Admin key (`0x6989`), chặn thẻ khóa (`0x6983`), giữ nguyên hồ sơ/ảnh/PIN qua khởi động lại; đồng thời kiểm chứng bảo mật PayOS QR (từ chối thiếu khóa PayOS, chặn dưới `2.000 VND`, từ chối `PENDING` / chuyển thiếu / `CANCELLED` / sai `orderCode` và chỉ xác nhận khi `PAID` đủ tiền kèm `transactionRef`).
17. `testEnvConfigLoadsAdminPasscodeAndPayOsKeysFromEnvFile` — Kiểm chứng `EnvConfig` đọc `ADMIN_PASSCODE` và các khóa PayOS từ file `.env` (hỗ trợ ngoặc kép/đơn, inline comment), xác minh mật khẩu hằng số thời gian, `TopUpQrService.loadConfig` nạp đúng khóa PayOS từ `.env`, cập nhật khóa bằng `updateKeys` giữ nguyên comment và từ chối đăng nhập khi `ADMIN_PASSCODE` để trống.
