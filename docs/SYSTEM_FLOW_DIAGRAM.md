# Sơ Đồ Luồng Tổng Quát & Chuyên Sâu — Football Member SmartCard

> Tài liệu sơ đồ trực quan bằng **Mermaid** (hiển thị trực tiếp trên GitHub, VS Code Markdown Preview, Antigravity).  
> Nếu muốn chỉnh sửa kéo-thả trên **diagrams.net / draw.io**, mở file đi kèm: [SYSTEM_FLOW_DIAGRAM.drawio](./SYSTEM_FLOW_DIAGRAM.drawio).

---

## 1. Sơ đồ kiến trúc tổng quan 3 tầng

```mermaid
flowchart TD
    subgraph UI["Tầng Giao Diện POS & Quản Trị (Java Swing + FlatLaf + MigLayout)"]
        POS["Chế độ Chủ thẻ / Quầy POS\n5 Tab: Chủ thẻ | Nạp & Dịch vụ (QR PayOS) | Đặt sân | Đổi quà | Bảo mật"]
        ADMIN["Chế độ Quản trị Admin (xác thực .env)\nTab Quản trị | Hộp thoại VIEW/EDIT/TOPUP | Cấu hình QR/PayOS"]
        CARD_UI["Thẻ trực quan & Trạng thái Live\nAvatar 48x48 | Số dư & Hạng | Ký số RSA-1024"]
    end

    subgraph SVC["Tầng Dịch Vụ, Thanh Toán & Cấu Hình (Java 17)"]
        SCS["SmartCardService\n- Giao tiếp APDU (19 INS) & Admin Slot 3 Top-Up\n- Xác thực ký số RSA mọi thao tác\n- Nén ảnh ImageIO & Chunking 200B\n- Validate SĐT / Ngày sinh & Atomic FBC4"]
        PAYOS_SVC["TopUpQrService & EnvConfig\n- Đọc/ghi .env (ADMIN_PASSCODE, 3 khóa PayOS)\n- PayOS API v2 (POST/GET/cancel, HMAC-SHA256)\n- Đối soát PAID + amountPaid >= amount (chống tự XN)"]
        FBS["FirebaseSyncService\n- Kiểm tra thẻ báo mất/khóa & cardPublicKey Cloud\n- Đồng bộ users, bookings, services, rewards,\n  card_transactions, app_config/admin_payment"]
    end

    subgraph CHIP["Tầng Chip Thẻ Thông Minh (jCardSim 3.0.5 — FootballMemberApplet)"]
        PIN_PUK["OwnerPIN: PIN (3 lần) & PUK (5 lần)\nCờ firstLoginFlags (123456 / 888888)"]
        KDF["KDF Iterated SHA-256 (1.000 vòng)\n+ 3 Khe bọc Master Key (PIN / PUK / Admin)\n+ sessionMasterKey (TRANSIENT_RESET RAM)"]
        AES["Mã hóa AES-128-CBC\n- Hồ sơ cá nhân (<= 224B)\n- Ảnh đại diện JPEG (<= 6.144B)"]
        RSA["RSA-1024 nội bộ chip\n- Private Key bí mật tuyệt đối\n- INS_SIGN_CHALLENGE (SHA1withRSA)"]
        FIN["Ví thẻ & Tích điểm\n- Balance, Points, TotalSpent, Tier\n- Ring Buffer 5 giao dịch (65B) & adminTopUp"]
    end

    subgraph STORAGE["Tầng Lưu Trữ & Cổng Thanh Toán Ngoài"]
        ENV_FILE[("File môi trường (.env)\nADMIN_PASSCODE & 3 khóa PayOS\n(Bị .gitignore bỏ qua)")]
        EEPROM[("EEPROM cục bộ (FBC4)\ndata/cards/<cardId>.eeprom\n(KHÔNG chứa Master Key bản rõ)")]
        PAYOS_API[("PayOS API v2 & Ngân hàng Admin\nXác nhận tiền thật đã vào tài khoản")]
        CLOUD[("Firebase Cloud Firestore\nĐồng bộ Realtime với App Android")]
    end

    POS --> SCS
    POS --> PAYOS_SVC
    ADMIN --> SCS
    ADMIN --> PAYOS_SVC
    POS --> FBS
    ADMIN --> FBS
    CARD_UI <--> SCS

    SCS <-->|"APDU CLA=0x80"| PIN_PUK
    SCS <-->|"APDU CLA=0x80"| RSA
    SCS <-->|"APDU CLA=0x80"| AES
    SCS <-->|"APDU CLA=0x80"| FIN
    PIN_PUK -->|"Mở / Bọc lại khe khóa"| KDF
    KDF -->|"Nạp MK vào RAM"| AES

    PAYOS_SVC <-->|"Reload / Update"| ENV_FILE
    PAYOS_SVC <-->|"HTTPS JSON + HMAC"| PAYOS_API
    SCS <-->|"Export / Import FBC4"| EEPROM
    FBS <-->|"HTTPS / gRPC"| CLOUD
```

---

## 2. Sơ đồ luồng tổng quát toàn dự án (Chủ thẻ & Quản trị Admin)

```mermaid
flowchart TD
    START(["Khởi động ứng dụng POS\n(MainFrame + kết nối Firebase)"]) --> MODE{"Chọn vai trò thao tác"}

    %% NHÁNH CHỦ THẺ / POS
    MODE -->|"Chủ thẻ / Quầy POS"| SWIPE["Bấm Quẹt thẻ\n(Chọn thẻ từ data/cards/*.eeprom\nhoặc tạo thẻ mới)"]
    SWIPE --> CHECK_LOCK{"Thẻ đang bị khóa?"}
    CHECK_LOCK -->|"Có"| GO_UNBLOCK["Sang Tab Bảo mật\nDùng PUK mở khóa & đặt PIN mới\n(Mở Khe 2 -> Bọc lại Khe 1)"]
    GO_UNBLOCK --> RSA_INSERT
    CHECK_LOCK -->|"Không"| RSA_INSERT["Xác thực Ký số RSA khi cắm thẻ\n(Challenge SecureRandom + đối chiếu\ncardPublicKey trên Cloud nếu Online)"]
    RSA_INSERT --> RSA_OK{"Chữ ký RSA hợp lệ?"}
    RSA_OK -->|"Sai / Giả mạo (0x6988)"| REJECT["Cảnh báo GIẢ MẠO THẺ\nTự động ngắt kết nối & rút thẻ"]
    RSA_OK -->|"Hợp lệ"| ENTER_PIN["Nhập mã PIN\n(Sai 3 lần -> Tự khóa thẻ)"]
    ENTER_PIN --> PIN_OK{"PIN đúng?"}
    PIN_OK -->|"Sai"| ENTER_PIN
    PIN_OK -->|"Đúng\n(Mở Khe 1 -> MK vào RAM)"| CHECK_CLOUD["Kiểm tra Cloud Firestore\n- Trạng thái lost/locked?\n- Khớp cardPublicKey theo UID?"]
    CHECK_CLOUD -->|"Bị báo mất / Giả mạo"| LOCK_REJECT["Khóa chip khẩn cấp / Rút thẻ\nChặn toàn bộ giao dịch"]
    CHECK_CLOUD -->|"Hợp lệ"| FIRST_LOGIN{"Thẻ mới cấp?\n(firstLoginFlags != 0)"}
    FIRST_LOGIN -->|"Có"| FORCE_CHANGE["Hộp thoại BẮT BUỘC đổi PIN & PUK\n(Đổi PUK trước -> Đổi PIN sau)"]
    FORCE_CHANGE --> CHANGE_DONE{"Hoàn tất đổi?"}
    CHANGE_DONE -->|"Bấm Hủy / Đóng"| RESET_SESSION["resetPinSession()\nXóa PIN & MK trong RAM\nGiữ nguyên trạng thái khóa"]
    CHANGE_DONE -->|"Thành công"| UNLOCKED
    FIRST_LOGIN -->|"Không"| UNLOCKED["Mở khóa phiên POS\n(Tab Chủ thẻ ở trạng thái chờ bấm Đọc)"]

    UNLOCKED --> OP_MENU{"Chọn thao tác nghiệp vụ\n(Mọi thao tác đều tự động Ký số RSA trước khi chạy)"}
    OP_MENU --> OP_READ["Tab Chủ thẻ: Đọc thông tin từ thẻ\nGiải mã AES hồ sơ + ảnh -> Bảng 2 cột"]
    OP_READ --> OP_EDIT["Sửa thông tin & Chọn/Xóa ảnh -> Lưu\nValidate -> Nén JPEG -> Chunking -> AES -> FBC4"]
    OP_MENU --> OP_TOPUP["Tab Nạp & Dịch vụ:\n• Cách 1 — Nạp tiền QR PayOS: Tự động đối soát 3s/lần\n  (KHÔNG nút tự XN; chỉ cộng thẻ khi NH báo PAID đủ tiền)\n• Mua dịch vụ -> Tích điểm theo Hạng -> Sync Cloud"]
    OP_MENU --> OP_BOOK["Tab Đặt sân:\n1. Chọn đơn đặt trước App -> Thanh toán & Check-in\n2. Hoặc thu tiền sân vãng lai (ô trống tự nhập)"]
    OP_MENU --> OP_REWARD["Tab Đổi quà: Đổi quà bằng điểm\nTrừ điểm -> Ghi Ring Buffer & Cloud"]
    OP_MENU --> OP_SEC["Tab Bảo mật: Đổi PIN / Đổi PUK / Khóa khẩn cấp"]
    OP_MENU --> EJECT["Rút thẻ (onEjectCard)\nLưu FBC4 -> Xóa MK & PIN khỏi RAM -> Ẩn toàn bộ UI"]

    %% NHÁNH QUẢN TRỊ ADMIN
    MODE -->|"Đăng nhập Admin\n(Đọc ADMIN_PASSCODE từ .env)"| ADMIN_TAB["Mở Tab Quản trị + Hiện khung Tra cứu ở Tab Chủ thẻ"]
    ADMIN_TAB --> ADM_ACT{"Nghiệp vụ Quản trị"}
    ADM_ACT --> ADM_ISSUE["Cấp thẻ hàng loạt\nSinh mã FC-2026-xxxx, PIN 123456, PUK 888888\nGắn cờ đổi lần đầu -> Lưu FBC4 & Sync Cloud"]
    ADM_ACT --> ADM_DBL["Nhấp đúp 1 dòng / Bấm Nạp tiền thành viên\nMở Khe 3 Admin -> Hộp thoại 3 chế độ:\nVIEW | EDIT (hồ sơ/ảnh) | TOPUP (Cách 2: Nạp tiền trực tiếp)"]
    ADM_ACT --> ADM_QR["Cấu hình QR / PayOS\nLưu 3 khóa PayOS vào .env\nĐồng bộ STK ngân hàng công khai lên Firestore"]
    ADM_ACT --> ADM_LOCK["Khóa / Mở khóa hàng loạt\n(Tùy chọn Khôi phục khẩn cấp Khe 3\nkhi quên cả PIN lẫn PUK)"]
    ADM_ACT --> ADM_REPLACE["Cấp lại thẻ bị mất\nKhóa vĩnh viễn thẻ cũ -> Tạo thẻ mới\nChuyển nguyên số dư, điểm, tổng chi tiêu & hạng"]
    ADM_ACT --> ADM_CSV["Xuất danh sách CSV (UTF-8 BOM)"]
```

---

## 3. Sơ đồ tuần tự chi tiết: Cắm thẻ, Ký số RSA, Mở Master Key & Lưu/Đọc dữ liệu

```mermaid
sequenceDiagram
    autonumber
    actor User as Chủ thẻ / POS
    participant UI as MainFrame (Swing)
    participant SVC as SmartCardService
    participant FB as FirebaseSyncService
    participant CHIP as FootballMemberApplet (jCardSim)
    participant DISK as EEPROM File (FBC4)

    Note over User,DISK: GIAI ĐOẠN 1 — CẮM THẺ & XÁC THỰC KÝ SỐ RSA-1024
    User->>UI: Bấm "Quẹt thẻ" & chọn thẻ
    UI->>SVC: switchCardFile(path) / insertOrReinsertCard()
    SVC->>DISK: Đọc file FBC4
    SVC->>CHIP: importEepromSnapshot() [sessionMasterKey = CLEARED]
    UI->>SVC: getCardId() -> INS_GET_CARD_ID (0x24)
    CHIP-->>SVC: cardId công khai
    UI->>FB: fetchRegisteredPublicKeyByCardId(cardId)
    FB-->>UI: serverPubKey (Base64 X.509)
    UI->>SVC: authenticateCardOnInsert(serverPubKey)
    SVC->>CHIP: INS_GET_PUBLIC_KEY (0x40)
    CHIP-->>SVC: cardPubKey (Modulus + Exponent)
    SVC->>SVC: Đối chiếu cardPubKey == serverPubKey (lệch -> 0x6988)
    SVC->>CHIP: INS_SIGN_CHALLENGE (0x41) [OP|CARD_INSERT|...|nonce16B]
    CHIP-->>SVC: signature (128B SHA1withRSA bởi Private Key nội bộ)
    SVC->>SVC: Verify SHA1withRSA & ghim trustedSessionPublicKey
    SVC-->>UI: Cập nhật Badge "Ký số RSA: Hợp lệ (Cloud)"

    Note over User,DISK: GIAI ĐOẠN 2 — XÁC THỰC PIN & MỞ MASTER KEY (KHE 1)
    User->>UI: Nhập mã PIN
    UI->>SVC: verifyPin(pin) -> INS_VERIFY_PIN (0x10)
    CHIP->>CHIP: pin.check(pin) -> KDF SHA-256(pin, pinSalt, 1000 vòng)
    CHIP->>CHIP: Giải mã wrappedMkByPin & kiểm tra KCV 16B
    CHIP->>CHIP: Nạp Master Key vào sessionMasterKey (RAM TRANSIENT_RESET)
    CHIP-->>SVC: 0x9000 (Thành công)

    Note over User,DISK: GIAI ĐOẠN 3 — ĐỌC THÔNG TIN & ẢNH TỪ THẺ
    User->>UI: Bấm "Đọc thông tin từ thẻ"
    UI->>SVC: readPersonalInfo()
    SVC->>CHIP: INS_SIGN_CHALLENGE (0x41) [OP|READ_INFO|...|nonce]
    CHIP-->>SVC: RSA Signature -> POS Verify OK
    SVC->>CHIP: INS_GET_PERSONAL_INFO (0x21)
    CHIP->>CHIP: AES-128-CBC Decrypt bằng sessionMasterKey + aesIv
    CHIP-->>SVC: Chuỗi UTF-8 MemberInfo -> deserialize()
    UI->>SVC: readAvatar()
    SVC->>CHIP: INS_SIGN_CHALLENGE [OP|READ_AVATAR] -> Verify OK
    loop chunkIdx = 0 .. N-1 (200B/gói)
        SVC->>CHIP: INS_GET_AVATAR_CHUNK (0x26, P1=chunkIdx)
        CHIP-->>SVC: Mảnh JPEG giải mã (<= 200B)
    end
    SVC-->>UI: MemberInfo + byte[] JPEG -> Hiển thị Bảng 2 cột & Avatar 108x108

    Note over User,DISK: GIAI ĐOẠN 4 — SỬA & LƯU DỮ LIỆU + ẢNH XUỐNG THẺ
    User->>UI: Sửa hồ sơ / Chọn ảnh mới -> Bấm "Lưu"
    UI->>SVC: savePersonalInfo(info)
    SVC->>SVC: validatePersonalInfo() (Regex SĐT VN + Ngày sinh STRICT)
    SVC->>CHIP: INS_SIGN_CHALLENGE [OP|SAVE_INFO] -> Verify OK
    SVC->>CHIP: INS_SET_CARD_ID (0x23) + INS_SET_PERSONAL_INFO (0x20)
    CHIP->>CHIP: Pad bội số 16B -> AES-128-CBC Encrypt bằng sessionMasterKey
    SVC->>DISK: exportEepromSnapshot (FBC4) -> *.tmp -> ATOMIC_MOVE
    opt Nếu có thay đổi ảnh (avatarDirty == true)
        UI->>SVC: saveAvatar(jpegBytes <= 6128B)
        SVC->>CHIP: INS_SIGN_CHALLENGE [OP|SAVE_AVATAR] -> Verify OK
        loop chunkIdx = 0 .. N-1 (P2=0x01 ở gói cuối)
            SVC->>CHIP: INS_SET_AVATAR_CHUNK (0x25, P1=chunkIdx, P2=flag)
        end
        CHIP->>CHIP: Gói cuối -> Pad 16B -> AES Encrypt -> Xóa avatarWorkBuffer
        SVC->>DISK: Lưu atomic FBC4 xuống data/cards/<cardId>.eeprom
    end
    UI->>FB: syncCardToUser(uid, cardId, summary, cardPublicKey)
    UI-->>User: Quay lại Bảng VIEW đã cập nhật
```

---

## 4. Sơ đồ xử lý nén ảnh & phân mảnh APDU Chunking

```mermaid
flowchart LR
    A["Ảnh gốc JPG/PNG\n(File hoặc URL Firestore)"] --> B["ImageIO.read()\n-> BufferedImage"]
    B --> C["Square Center-Crop\ns = min(W, H)"]
    C --> D["Resize 100x100 RGB\nNền trắng + Bicubic"]
    D --> E["Nén JPEG thích ứng\nq = 0.80 -> 0.65 -> 0.50\n-> 0.35 -> 0.22"]
    E --> F{"Dung lượng\n<= 6.128 B?"}
    F -->|"Không"| G["Fallback 72x72\nJPEG q = 0.50"]
    G --> H{"<= 6.128 B?"}
    H -->|"Không"| ERR["Báo lỗi ảnh quá lớn"]
    H -->|"Có"| CHUNK
    F -->|"Có"| CHUNK["Ký RSA (SAVE_AVATAR)\nChia gói 200B/APDU\n(P1=idx, P2=0/1 last)"]
    CHUNK --> CHIP_BUF["Chip gom vào\navatarWorkBuffer"]
    CHIP_BUF --> AES_ENC["Gói cuối (P2=1):\nZero-pad bội 16B\nAES-128-CBC Encrypt\nbằng sessionMasterKey"]
    AES_ENC --> STORE["Lưu encryptedAvatar (<= 6.144B)\nXóa trắng avatarWorkBuffer\nGhi atomic FBC4"]
```

---

## 5. Sơ đồ quản lý 3 khe bọc Master Key (PIN / PUK / Admin Recovery)

```mermaid
flowchart TD
    MK["Master Key (MK — AES-128, 16B)\nSinh ngẫu nhiên 1 lần trong chip\nKHÔNG lưu dạng rõ trong EEPROM"]

    MK --> S1["Khe 1: PIN Slot (64B)\npinSalt(16) + pinWrapIv(16)\n+ AES(KEK_PIN, MK || KCV)"]
    MK --> S2["Khe 2: PUK Slot (64B)\npukSalt(16) + pukWrapIv(16)\n+ AES(KEK_PUK, MK || KCV)"]
    MK --> S3["Khe 3: Admin Slot (64B)\nadminSalt(16) + adminWrapIv(16)\n+ AES(KEK_ADMIN, MK || KCV)"]

    S1 -->|"verifyPin(PIN)\nKDF SHA-256 x1000"| RAM["sessionMasterKey (RAM)\nTYPE_AES_TRANSIENT_RESET\nTự xóa khi rút / khóa thẻ"]
    RAM -->|"Đổi PIN (changePin)"| REWRAP1["Sinh salt/IV mới\nBọc lại Khe 1 bằng PIN mới\n(Không mã hóa lại dữ liệu)"]
    RAM --> DATA["Mã hóa / Giải mã AES-128-CBC\nHồ sơ cá nhân & Ảnh đại diện"]

    S2 -->|"Quên PIN -> unblockPin(PUK, PIN mới)"| RECOVER_PIN["Mở Khe 2 lấy lại MK gốc\nCập nhật PIN mới & bọc lại Khe 1\nBảo toàn 100% dữ liệu & ảnh"]
    S2 -->|"Đổi PUK (changePuk)"| REWRAP2["Mở Khe 2 bằng PUK cũ\nBọc lại Khe 2 bằng PUK mới"]

    S3 -->|"Admin nhấp đúp Tab Quản trị"| ADM_RW["Mở tạm Khe 3 vào tempKekKey\nĐọc/Sửa hồ sơ & ảnh -> Xóa ngay"]
    S3 -->|"Admin nạp tiền trực tiếp (Cách 2)\nadminTopUp(adminSecret, amount)"| ADM_TOPUP["Kiểm chứng KCV Khe 3 + Ký RSA\nCộng số dư & ghi TX_TOP_UP (không cần PIN)"]
    S3 -->|"Quên cả PIN lẫn PUK\nadminRecoverPinAndPuk()"| ADM_REC["Mở Khe 3 lấy lại MK gốc\nĐặt lại PIN & PUK mới\nBọc lại cả Khe 1 & Khe 2\nBật cờ đổi PIN/PUK lần đầu"]
```

---

## 6. Sơ đồ vòng đời trạng thái thẻ & Master Key trong RAM

```mermaid
stateDiagram-v2
    [*] --> ChuaCamThe: Khởi động POS
    ChuaCamThe --> DaCam_ChuaPIN: Quẹt thẻ + Ký số RSA hợp lệ\n(sessionMasterKey = CLEARED)
    ChuaCamThe --> BiTuChoi: Ký số RSA thất bại (0x6988)
    BiTuChoi --> ChuaCamThe: Tự động ngắt kết nối thẻ

    DaCam_ChuaPIN --> BatBuocDoiLanDau: Nhập PIN đúng (firstLoginFlags != 0)\n[MK nạp vào RAM tạm]
    DaCam_ChuaPIN --> DaXacThuc_ChoDoc: Nhập PIN đúng (thẻ đã kích hoạt)\n[MK nạp vào RAM]
    DaCam_ChuaPIN --> DaKhoa: Sai PIN 3 lần hoặc Cloud báo mất\n[MK bị xóa trắng]

    BatBuocDoiLanDau --> DaXacThuc_ChoDoc: Đổi thành công PUK mới & PIN mới\n[firstLoginFlags = 0]
    BatBuocDoiLanDau --> DaCam_ChuaPIN: Bấm Hủy -> resetPinSession()\n[Xóa PIN & MK khỏi RAM]

    DaXacThuc_ChoDoc --> DaDocBang_SanSang: Bấm "Đọc thông tin từ thẻ"\n[memberTableLoaded = true]
    DaDocBang_SanSang --> DangChinhSua: Bấm "Sửa thông tin"
    DangChinhSua --> DaDocBang_SanSang: Bấm "Lưu" (AES + FBC4 + Cloud) hoặc "Hủy"

    DaXacThuc_ChoDoc --> DaKhoa: Khóa khẩn cấp / Cloud báo mất\n[Xóa MK khỏi RAM]
    DaDocBang_SanSang --> DaKhoa: Khóa khẩn cấp / Cloud báo mất\n[Xóa MK khỏi RAM]

    DaKhoa --> DaCam_ChuaPIN: Mở khóa bằng PUK (Khe 2)\nhoặc Khôi phục Admin (Khe 3)

    DaCam_ChuaPIN --> ChuaCamThe: Rút thẻ (Lưu FBC4)
    DaXacThuc_ChoDoc --> ChuaCamThe: Rút thẻ (Lưu FBC4 + Xóa MK RAM)
    DaDocBang_SanSang --> ChuaCamThe: Rút thẻ (Lưu FBC4 + Xóa MK RAM)
```

---

## 7. Sơ đồ tuần tự: Luồng nạp tiền 2 cách (PayOS QR đối soát ngân hàng & Admin nạp trực tiếp)

```mermaid
sequenceDiagram
    autonumber
    actor Actor as Chủ thẻ / Admin
    participant UI as MainFrame (Swing)
    participant ENV as EnvConfig (.env)
    participant QR as TopUpQrService
    participant PAYOS as PayOS API v2 (Ngân hàng Admin)
    participant SVC as SmartCardService
    participant CHIP as FootballMemberApplet
    participant FB as FirebaseSyncService

    Note over Actor,FB: CÁCH 1 — CHỦ THẺ NẠP TIỀN QUA MÃ QR PAYOS (TỰ ĐỘNG ĐỐI SOÁT NGÂN HÀNG)
    Actor->>UI: Nhập số tiền (>= 2.000 VND) -> Bấm "Tạo mã QR nạp tiền"
    UI->>ENV: reload() & đọc PAYOS_CLIENT_ID / API_KEY / CHECKSUM_KEY
    alt Thiếu 1 trong 3 khóa PayOS trong .env
        UI-->>Actor: Từ chối tạo QR — Yêu cầu cấu hình .env hoặc nhờ Admin nạp (Cách 2)
    else Đủ khóa PayOS
        UI->>QR: createVerifiedPayOsSession(cfg, cardId, amount)
        QR->>PAYOS: POST /v2/payment-requests (ký HMAC-SHA256, expiredAt = +15 phút)
        PAYOS-->>QR: code=00, orderCode, qrCode (EMVCo), accountNumber, checkoutUrl
        QR->>QR: Xác minh khớp orderCode, amount & qrCode không rỗng
        QR-->>UI: TopUpQrSession -> Mở hộp thoại QR (KHÔNG có nút tự xác nhận)
        UI->>QR: fetchScannablePayOsQrImage(qrRawData) -> Hiển thị mã QR thật
        Actor->>PAYOS: Quét QR chuyển khoản từ ứng dụng Ngân hàng
        loop Tự động mỗi 3 giây (hoặc bấm "Kiểm tra giao dịch")
            UI->>QR: verifyPayOsPayment(cfg, orderCode)
            QR->>PAYOS: GET /v2/payment-requests/{orderCode}
            PAYOS-->>QR: status, amountPaid, amountRemaining, transactions[0].reference
            alt status == PAID && khớp orderCode && amountPaid >= amount && amountRemaining <= 0
                UI->>SVC: completeUserQrTopUp() -> cardService.topUp(amount)
                SVC->>CHIP: INS_SIGN_CHALLENGE (TOP_UP) -> Verify RSA-1024 OK
                SVC->>CHIP: INS_TOP_UP (0x30) -> Cộng balance + Ring Buffer + Lưu atomic FBC4
                UI->>FB: syncCardToUser() + recordCardTransaction(orderCode, bankRef, rsaSig)
                UI-->>Actor: Thông báo "NGÂN HÀNG ĐÃ NHẬN TIỀN — NẠP THẺ THÀNH CÔNG!"
            else PENDING / Chuyển thiếu / Đóng hộp thoại
                UI-->>Actor: Giữ trạng thái chờ (hoặc gọi POST .../cancel nếu bấm Hủy)
            end
        end
    end

    Note over Actor,FB: CÁCH 2 — ADMIN NẠP TIỀN TRỰC TIẾP TẠI TAB QUẢN TRỊ (KHÔNG CẦN PIN CHỦ THẺ)
    Actor->>UI: Đăng nhập Admin -> Xác minh ADMIN_PASSCODE trong .env (MessageDigest.isEqual)
    Actor->>UI: Chọn thành viên bấm "Nạp tiền thành viên" (hoặc nhấp đúp -> "Nạp tiền vào thẻ")
    Actor->>UI: Nhập số tiền & ghi chú -> Bấm "Cộng tiền vào thẻ" -> Xác nhận
    UI->>SVC: adminTopUpInsertedCard(amount) hoặc adminTopUpOnDisk(cardFile, amount)
    SVC->>CHIP: INS_SIGN_CHALLENGE (ADMIN_TOP_UP) -> Verify RSA-1024 OK
    SVC->>CHIP: adminTopUp(ADMIN_RECOVERY_SECRET, amount, nowSec)
    CHIP->>CHIP: Kiểm tra !cardLocked + Xác thực KCV Khe 3 (Admin Slot)
    CHIP->>CHIP: Cộng balance + Ghi Ring Buffer TX_TOP_UP + Xóa biến tạm
    SVC->>SVC: Lưu atomic FBC4 xuống data/cards/<cardId>.eeprom
    UI->>FB: syncCardToUser() + recordCardTransaction(note, rsaSignature)
    UI-->>Actor: Cập nhật số dư trên bảng Quản trị / POS & báo thành công
```
