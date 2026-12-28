package com.footballcard.card;

import com.footballcard.applet.CardConstants;
import com.footballcard.applet.FootballMemberApplet;
import com.licel.jcardsim.base.SimulatorRuntime;
import com.licel.jcardsim.smartcardio.CardSimulator;
import com.licel.jcardsim.utils.AIDUtil;
import javacard.framework.AID;
import javacard.framework.Applet;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import javax.smartcardio.CommandAPDU;
import javax.smartcardio.ResponseAPDU;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.net.URI;
import java.net.URLConnection;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Tang dich vu giao tiep APDU giua phan mem POS (NetBeans) va The ao jCardSim.
 */
public class SmartCardService {

    /**
     * Subclass nho cua SimulatorRuntime de truy cap instance Applet cho viec
     * luu/nap EEPROM ao.
     */
    private static class PersistentSimulatorRuntime extends SimulatorRuntime {
        public Applet resolveApplet(AID aid) {
            return getApplet(aid);
        }
    }

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    public static final int SW_RSA_AUTH_FAILED = 0x6988;

    private PersistentSimulatorRuntime simulatorRuntime;
    private CardSimulator simulator;
    private AID appletAID;
    private boolean cardInserted;
    private boolean pinVerifiedSession;
    private Path storagePath;
    private Consumer<String> apduLogger;

    // Trang thai xac thuc chu ky so RSA-1024 theo phien cam the
    private PublicKey trustedSessionPublicKey;
    private boolean verifiedWithServerKey;
    private boolean rsaAuthenticatedSession;
    private String lastVerifiedAction = "";
    private String lastVerifiedSignatureBase64 = "";
    private String lastVerifiedFingerprint = "";
    private long lastVerifiedTimestampMs = 0L;
    private int verifiedOperationCount = 0;
    private Consumer<SignatureVerificationRecord> signatureAuditListener;

    public SmartCardService() {
        this.cardInserted = false;
        this.pinVerifiedSession = false;
    }

    public void setSignatureAuditListener(Consumer<SignatureVerificationRecord> listener) {
        this.signatureAuditListener = listener;
    }

    public boolean isRsaAuthenticatedSession() {
        return rsaAuthenticatedSession;
    }

    public boolean isVerifiedWithServerKey() {
        return verifiedWithServerKey;
    }

    public String getLastVerifiedAction() {
        return lastVerifiedAction;
    }

    public String getLastVerifiedSignatureBase64() {
        return lastVerifiedSignatureBase64;
    }

    public String getLastVerifiedFingerprint() {
        return lastVerifiedFingerprint;
    }

    public long getLastVerifiedTimestampMs() {
        return lastVerifiedTimestampMs;
    }

    public int getVerifiedOperationCount() {
        return verifiedOperationCount;
    }

    private void resetRsaSessionState() {
        trustedSessionPublicKey = null;
        verifiedWithServerKey = false;
        rsaAuthenticatedSession = false;
        lastVerifiedAction = "";
        lastVerifiedSignatureBase64 = "";
        lastVerifiedFingerprint = "";
        lastVerifiedTimestampMs = 0L;
        verifiedOperationCount = 0;
    }

    public void setStoragePath(Path storagePath) {
        this.storagePath = storagePath;
    }

    public Path getStoragePath() {
        return storagePath;
    }

    public boolean hasSavedCardOnDisk() {
        return storagePath != null && Files.isRegularFile(storagePath);
    }

    public void setApduLogger(Consumer<String> logger) {
        this.apduLogger = logger;
    }

    /**
     * Khoi tao the ao jCardSim moi hoan toan (cai dat va chon
     * FootballMemberApplet).
     * Neu co cau hinh storagePath, ghi de file EEPROM moi len o cung.
     */
    public void insertNewSimulatedCard() {
        simulatorRuntime = new PersistentSimulatorRuntime();
        simulator = new CardSimulator(simulatorRuntime);
        appletAID = AIDUtil.create(CardConstants.APPLET_AID_BYTES);
        simulator.installApplet(appletAID, FootballMemberApplet.class);
        simulator.selectApplet(appletAID);
        cardInserted = true;
        pinVerifiedSession = false;
        resetRsaSessionState();
        persistEepromIfConfigured();
        log("THẺ ẢO MỚI ĐÃ ĐƯỢC CÀI ĐẶT & CHỌN APPLET (AID: " + toHex(CardConstants.APPLET_AID_BYTES) + ")");
    }

    /**
     * Dua the ao vao dau doc:
     * - Neu da co the trong RAM (vi du sau khi rut the): dua lai chinh the do vao
     * dau doc,
     * giu nguyen EEPROM va reset phien xac thuc PIN.
     * - Neu chua co trong RAM nhung co file EEPROM da luu tren o cung (khi chay lai
     * chuong trinh):
     * tu dong nap lai toan bo du lieu EEPROM tu file (PIN moi, PUK moi, so du,
     * diem, AES, RSA).
     * - Neu chua co the nao: tao the ao moi (PIN mac dinh 123456).
     *
     * @return true neu tao the moi, false neu nap/dua lai the hien co.
     */
    public boolean insertOrReinsertCard() {
        if (simulator != null && appletAID != null) {
            simulator.reset();
            simulator.selectApplet(appletAID);
            cardInserted = true;
            pinVerifiedSession = false;
            resetRsaSessionState();
            log("ĐÃ ĐƯA LẠI THẺ ẢO VÀO ĐẦU ĐỌC (GIỮ NGUYÊN DỮ LIỆU & MÃ PIN HIỆN TẠI).");
            return false;
        }
        if (hasSavedCardOnDisk()) {
            try {
                byte[] snapshot = Files.readAllBytes(storagePath);
                simulatorRuntime = new PersistentSimulatorRuntime();
                simulator = new CardSimulator(simulatorRuntime);
                appletAID = AIDUtil.create(CardConstants.APPLET_AID_BYTES);
                simulator.installApplet(appletAID, FootballMemberApplet.class);
                Applet app = simulatorRuntime.resolveApplet(appletAID);
                if (app instanceof FootballMemberApplet) {
                    ((FootballMemberApplet) app).importEepromSnapshot(snapshot);
                }
                simulator.selectApplet(appletAID);
                cardInserted = true;
                pinVerifiedSession = false;
                resetRsaSessionState();
                log("ĐÃ NẠP THẺ ẢO TỪ FILE EEPROM: " + storagePath.toAbsolutePath());
                return false;
            } catch (Exception ex) {
                log("[CẢNH BÁO] Không thể đọc file EEPROM đã lưu (" + ex.getMessage() + "), tạo thẻ mới.");
            }
        }
        insertNewSimulatedCard();
        return true;
    }

    public boolean hasCreatedCard() {
        return simulator != null && appletAID != null;
    }

    public boolean isCardInserted() {
        return cardInserted && simulator != null;
    }

    public boolean isPinVerifiedSession() {
        return pinVerifiedSession;
    }

    public void ejectCard() {
        persistEepromIfConfigured();
        cardInserted = false;
        pinVerifiedSession = false;
        resetRsaSessionState();
        if (simulator != null) {
            simulator.reset();
        }
        log("ĐÃ RÚT THẺ KHỎI ĐẦU ĐỌC ẢO (DỮ LIỆU TRÊN THẺ VẪN ĐƯỢC LƯU GIỮ).");
    }

    /**
     * Chuyen dau doc POS sang mot file EEPROM the khac (dung khi Admin chon the cua 1 nguoi dung).
     */
    public boolean switchCardFile(Path newStoragePath) {
        if (isCardInserted()) {
            ejectCard();
        }
        this.simulator = null;
        this.simulatorRuntime = null;
        this.appletAID = null;
        this.cardInserted = false;
        this.pinVerifiedSession = false;
        this.storagePath = newStoragePath;
        return insertOrReinsertCard();
    }

    /**
     * Chuyen file luu tru cua the dang cam sang duong dan moi (thong nhat kho luu data/cards/<cardId>.eeprom)
     * va xoa file tam cu (neu la data/virtual_card.eeprom).
     */
    public void migrateStoragePath(Path newStoragePath, boolean deleteOldFile) {
        if (newStoragePath == null) return;
        Path oldPath = this.storagePath;
        this.storagePath = newStoragePath;
        persistEepromIfConfigured();
        if (deleteOldFile && oldPath != null
                && !oldPath.toAbsolutePath().equals(newStoragePath.toAbsolutePath())) {
            try {
                Files.deleteIfExists(oldPath);
            } catch (IOException ignored) {
            }
        }
    }

    public static Path getCardFilePath(Path cardsDir, String cardId) {
        String safe = (cardId == null ? "card" : cardId.trim().replaceAll("[^A-Za-z0-9_-]", "_"));
        if (safe.isEmpty()) {
            safe = "card";
        }
        return cardsDir.resolve(safe + ".eeprom");
    }

    /**
     * Cap phat 1 the ao moi cho nguoi dung (sinh khoa AES-128 & RSA-1024 rieng biet,
     * dat PIN khoi tao, luu thong tin ma hoa, nap so du ban dau va luu ra file .eeprom).
     */
    public static IssuedCardResult issueCardForUser(
            CardModels.MemberInfo info,
            String initialPin,
            int initialBalance,
            Path targetEepromPath) throws CardException {
        if (info == null || info.cardId == null || info.cardId.trim().isEmpty()) {
            throw new CardException("Mã thẻ (Card ID) không được để trống!", 0x6A80);
        }
        String pinToSet = (initialPin == null || initialPin.isEmpty()) ? "123456" : initialPin;
        validatePinFormat(pinToSet, "Mã PIN khởi tạo");
        if (initialBalance < 0) {
            throw new CardException("Số dư khởi tạo không được âm!", CardConstants.SW_INVALID_AMOUNT & 0xFFFF);
        }

        SmartCardService issuer = new SmartCardService();
        issuer.setStoragePath(targetEepromPath);
        issuer.insertNewSimulatedCard();
        issuer.verifyPin("123456");
        if (!"123456".equals(pinToSet)) {
            issuer.changePin("123456", pinToSet);
        }
        issuer.writePersonalInfoPayload(info);
        if (initialBalance > 0) {
            issuer.topUp(initialBalance);
        }

        // The moi cap luon bat buoc nguoi dung doi ca ma PIN & PUK o lan dang nhap dau tien
        Applet app = issuer.simulatorRuntime.resolveApplet(issuer.appletAID);
        if (app instanceof FootballMemberApplet) {
            ((FootballMemberApplet) app).setFirstLoginFlags(
                    (byte) (CardConstants.FLAG_MUST_CHANGE_PIN | CardConstants.FLAG_MUST_CHANGE_PUK));
        }
        issuer.persistEepromIfConfigured();

        IssuedCardResult result = new IssuedCardResult();
        result.cardId = info.cardId.trim();
        result.summary = issuer.getSummary();
        result.rsaPublicKeyBase64 = issuer.getCardRsaPublicKeyBase64();
        result.eepromPath = targetEepromPath;
        issuer.ejectCard();
        return result;
    }

    /**
     * Cap lai the moi cho khach bao mat / hong the:
     * 1. Khoa vinh vien the cu (neu co file EEPROM cu) va doc so du/diem/tong chi tieu tu the cu.
     * 2. Tao the moi hoan toan (khoa AES-128 & RSA-1024 moi), ghi thong tin ca nhan, dat PIN khoi tao.
     * 3. Chuyen nguyen ven so du, diem tich luy va tong chi tieu (giu nguyen hang thanh vien) sang the moi.
     */
    public static IssuedCardResult replaceLostCardForUser(
            Path oldCardEepromPath,
            CardModels.MemberInfo newInfo,
            String initialPin,
            int fallbackBalance,
            int fallbackPoints,
            int fallbackTotalSpent,
            Path newCardEepromPath) throws CardException {
        if (newInfo == null || newInfo.cardId == null || newInfo.cardId.trim().isEmpty()) {
            throw new CardException("Mã thẻ mới không được để trống!", 0x6A80);
        }
        String pinToSet = (initialPin == null || initialPin.isEmpty()) ? "123456" : initialPin;
        validatePinFormat(pinToSet, "Mã PIN khởi tạo");

        int transferBalance = Math.max(0, fallbackBalance);
        int transferPoints = Math.max(0, fallbackPoints);
        int transferTotalSpent = Math.max(0, fallbackTotalSpent);

        // 1. Doc so du/diem tu the cu (uu tien du lieu EEPROM) va khoa vinh vien the cu
        if (oldCardEepromPath != null && Files.isRegularFile(oldCardEepromPath)) {
            CardModels.CardSummary oldSum = readSummaryFromDisk(oldCardEepromPath);
            if (oldSum != null) {
                transferBalance = Math.max(transferBalance, oldSum.balance);
                transferPoints = Math.max(transferPoints, oldSum.loyaltyPoints);
                transferTotalSpent = Math.max(transferTotalSpent, oldSum.totalSpent);
            }
            lockCardFileOnDisk(oldCardEepromPath);
        }

        // 2. Khoi tao the moi voi khoa AES & RSA moi hoan toan
        SmartCardService issuer = new SmartCardService();
        issuer.setStoragePath(newCardEepromPath);
        issuer.insertNewSimulatedCard();
        issuer.verifyPin("123456");
        if (!"123456".equals(pinToSet)) {
            issuer.changePin("123456", pinToSet);
        }
        issuer.writePersonalInfoPayload(newInfo);

        // 3. Chuyen nguyen ven so du, diem va tong chi tieu (giu nguyen hang thanh vien)
        // va bat buoc doi PIN & PUK o lan dang nhap dau tien cua the moi
        Applet app = issuer.simulatorRuntime.resolveApplet(issuer.appletAID);
        if (app instanceof FootballMemberApplet) {
            FootballMemberApplet fma = (FootballMemberApplet) app;
            fma.seedFinancialState(transferBalance, transferPoints, transferTotalSpent);
            fma.setFirstLoginFlags(
                    (byte) (CardConstants.FLAG_MUST_CHANGE_PIN | CardConstants.FLAG_MUST_CHANGE_PUK));
        }
        issuer.persistEepromIfConfigured();

        IssuedCardResult result = new IssuedCardResult();
        result.cardId = newInfo.cardId.trim();
        result.summary = issuer.getSummary();
        result.rsaPublicKeyBase64 = issuer.getCardRsaPublicKeyBase64();
        result.eepromPath = newCardEepromPath;
        issuer.ejectCard();
        return result;
    }

    /**
     * Khoa the trong file EEPROM tren o cung. Tra ve true neu tim thay & khoa thanh cong.
     */
    public static boolean lockCardFileOnDisk(Path eepromPath) throws CardException {
        if (eepromPath == null || !Files.isRegularFile(eepromPath)) {
            return false;
        }
        SmartCardService svc = new SmartCardService();
        svc.setStoragePath(eepromPath);
        svc.insertOrReinsertCard();
        svc.lockCardEmergency();
        svc.ejectCard();
        return true;
    }

    /**
     * Mo khoa the trong file EEPROM bang ma PUK va dat lai PIN (tu dong mo Khe 2 PUK lay Master Key goc va boc lai Khe 1).
     * Tra ve true neu tim thay & mo khoa thanh cong.
     */
    public static boolean unlockCardFileOnDisk(Path eepromPath, String adminPuk, String resetPin) throws CardException {
        if (eepromPath == null || !Files.isRegularFile(eepromPath)) {
            return false;
        }
        SmartCardService svc = new SmartCardService();
        svc.setStoragePath(eepromPath);
        svc.insertOrReinsertCard();
        svc.unblockPinWithPuk(adminPuk, resetPin);
        svc.ejectCard();
        return true;
    }

    /**
     * Khoi phuc khan cap bang Khe 3 (Admin Recovery Key) khi chu the quen CA PIN LAN PUK:
     * Mo Khe 3 lay lai Master Key goc -> dat lai PIN & PUK moi -> boc lai Khe 1 & Khe 2 -> giu nguyen 100% du lieu ma hoa!
     */
    public static boolean adminRecoverPinPukOnDisk(
            Path eepromPath, String resetPin, String resetPuk) throws CardException {
        return adminRecoverPinPukOnDisk(eepromPath, CardConstants.ADMIN_RECOVERY_SECRET, resetPin, resetPuk);
    }

    public static boolean adminRecoverPinPukOnDisk(
            Path eepromPath, byte[] adminSecret, String resetPin, String resetPuk) throws CardException {
        if (eepromPath == null || !Files.isRegularFile(eepromPath)) {
            return false;
        }
        SmartCardService svc = new SmartCardService();
        svc.setStoragePath(eepromPath);
        svc.insertOrReinsertCard();
        try {
            svc.adminRecoverInsertedCardPinPuk(adminSecret, resetPin, resetPuk);
            return true;
        } finally {
            svc.ejectCard();
        }
    }

    /**
     * Khoi phuc khan cap the dang cam tren dau doc POS bang Khe 3 (Admin Recovery Key).
     */
    public void adminRecoverInsertedCardPinPuk(String resetPin, String resetPuk) throws CardException {
        adminRecoverInsertedCardPinPuk(CardConstants.ADMIN_RECOVERY_SECRET, resetPin, resetPuk);
    }

    public void adminRecoverInsertedCardPinPuk(
            byte[] adminSecret, String resetPin, String resetPuk) throws CardException {
        requireCard();
        validatePinFormat(resetPin, "Mã PIN đặt lại");
        validatePukFormat(resetPuk, "Mã PUK đặt lại");
        Applet app = simulatorRuntime.resolveApplet(appletAID);
        if (!(app instanceof FootballMemberApplet)) {
            throw new CardException("Không thể truy cập applet thẻ hiện tại!", 0x6F00);
        }
        try {
            ((FootballMemberApplet) app).adminRecoverPinAndPuk(
                    adminSecret,
                    resetPin.getBytes(StandardCharsets.US_ASCII),
                    resetPuk.getBytes(StandardCharsets.US_ASCII));
        } catch (javacard.framework.ISOException isoEx) {
            int sw = isoEx.getReason() & 0xFFFF;
            if (sw == (CardConstants.SW_KEY_UNWRAP_FAILED & 0xFFFF)) {
                throw new CardException("Khóa khôi phục Quản trị (Slot 3) không chính xác!", sw);
            }
            throw new CardException("Khôi phục khẩn cấp PIN/PUK thất bại (SW=" + hexSW(sw) + ")", sw);
        }
        pinVerifiedSession = false;
        persistEepromIfConfigured();
    }

    /**
     * Kiem tra Master Key (AES-128) co dang nam trong RAM tam cua chip hay khong (chi true sau khi verifyPin thanh cong).
     */
    public boolean isSessionMasterKeyLoaded() {
        if (!isCardInserted() || simulatorRuntime == null || appletAID == null) {
            return false;
        }
        Applet app = simulatorRuntime.resolveApplet(appletAID);
        return (app instanceof FootballMemberApplet) && ((FootballMemberApplet) app).isSessionMasterKeyLoaded();
    }

    /**
     * Ket qua nap tien truc tiep boi Quan tri vien (kem chu ky so RSA da xac minh).
     */
    public static class AdminTopUpResult {
        public CardModels.CardSummary summary;
        public String rsaSignatureBase64;
    }

    /**
     * Cach 2 — Quan tri Admin nap tien truc tiep vao file the EEPROM tren o cung (khong can PIN chu the):
     * 1. Xac thuc ky so RSA-1024 chong gia mao the.
     * 2. Xac thuc quyen Admin qua Khe 3 (Admin Recovery Secret) va cong tien + ghi Ring Buffer TX_TOP_UP.
     * 3. Luu atomic FBC4 ra file .eeprom.
     */
    public static AdminTopUpResult adminTopUpOnDisk(Path eepromPath, int amountVnd) throws CardException {
        return adminTopUpOnDisk(eepromPath, CardConstants.ADMIN_RECOVERY_SECRET, amountVnd);
    }

    public static AdminTopUpResult adminTopUpOnDisk(
            Path eepromPath, byte[] adminSecret, int amountVnd) throws CardException {
        if (eepromPath == null || !Files.isRegularFile(eepromPath)) {
            throw new CardException("Không tìm thấy file thẻ EEPROM cục bộ để nạp tiền!", 0x6A82);
        }
        if (amountVnd <= 0) {
            throw new CardException("Số tiền nạp phải lớn hơn 0!", CardConstants.SW_INVALID_AMOUNT & 0xFFFF);
        }
        SmartCardService svc = new SmartCardService();
        svc.setStoragePath(eepromPath);
        svc.insertOrReinsertCard();
        try {
            return svc.adminTopUpInsertedCard(adminSecret, amountVnd);
        } finally {
            svc.ejectCard();
        }
    }

    /**
     * Cach 2 — Quan tri Admin nap tien truc tiep vao the dang cam tren dau doc POS (co xac thuc ky so RSA & Khe 3).
     */
    public AdminTopUpResult adminTopUpInsertedCard(int amountVnd) throws CardException {
        return adminTopUpInsertedCard(CardConstants.ADMIN_RECOVERY_SECRET, amountVnd);
    }

    public AdminTopUpResult adminTopUpInsertedCard(byte[] adminSecret, int amountVnd) throws CardException {
        requireCard();
        if (amountVnd <= 0) {
            throw new CardException("Số tiền nạp phải lớn hơn 0!", CardConstants.SW_INVALID_AMOUNT & 0xFFFF);
        }
        if (getSummary().locked) {
            throw new CardException("Thẻ đang bị KHÓA! Vui lòng mở khóa thẻ trước khi nạp tiền.",
                    CardConstants.SW_CARD_LOCKED & 0xFFFF);
        }
        // Xac thuc ky so RSA-1024 truoc khi cong tien
        SignatureVerificationRecord sigRec = verifyOperationSignature(
                "ADMIN_TOP_UP", "Admin nạp tiền (" + amountVnd + " VND)", String.valueOf(amountVnd));

        Applet app = simulatorRuntime.resolveApplet(appletAID);
        if (!(app instanceof FootballMemberApplet)) {
            throw new CardException("Không thể truy cập applet thẻ hiện tại!", 0x6F00);
        }
        int nowSec = (int) (System.currentTimeMillis() / 1000L);
        try {
            ((FootballMemberApplet) app).adminTopUp(adminSecret, amountVnd, nowSec);
        } catch (javacard.framework.ISOException isoEx) {
            int sw = isoEx.getReason() & 0xFFFF;
            if (sw == (CardConstants.SW_KEY_UNWRAP_FAILED & 0xFFFF)) {
                throw new CardException("Khóa Quản trị (Slot 3) không hợp lệ! Không thể nạp tiền.", sw);
            }
            if (sw == (CardConstants.SW_CARD_LOCKED & 0xFFFF)) {
                throw new CardException("Thẻ đang bị KHÓA! Vui lòng mở khóa thẻ trước khi nạp tiền.", sw);
            }
            throw new CardException("Admin nạp tiền thất bại (SW=" + hexSW(sw) + ")", sw);
        }
        persistEepromIfConfigured();

        AdminTopUpResult result = new AdminTopUpResult();
        result.summary = getSummary();
        result.rsaSignatureBase64 = sigRec.signatureBase64;
        return result;
    }

    /**
     * Doc nhanh thong tin tom tat (so du, diem, trang thai khoa) tu 1 file EEPROM tren o cung.
     */
    public static CardModels.CardSummary readSummaryFromDisk(Path eepromPath) {
        if (eepromPath == null || !Files.isRegularFile(eepromPath)) {
            return null;
        }
        try {
            SmartCardService svc = new SmartCardService();
            svc.setStoragePath(eepromPath);
            svc.insertOrReinsertCard();
            return svc.getSummary();
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * Ho so the chi tiet (thong tin ca nhan, anh dai dien, tom tat vi the) danh cho Quan tri vien.
     */
    public static class AdminCardProfile {
        public CardModels.MemberInfo memberInfo;
        public byte[] avatarBytes;
        public CardModels.CardSummary summary;
    }

    /**
     * Quan tri Admin: Doc & giai ma thong tin ca nhan, anh dai dien va tom tat vi the tu file EEPROM tren o cung.
     */
    public static AdminCardProfile adminReadProfileFromDisk(Path eepromPath) {
        if (eepromPath == null || !Files.isRegularFile(eepromPath)) {
            return null;
        }
        try {
            SmartCardService svc = new SmartCardService();
            svc.setStoragePath(eepromPath);
            svc.insertOrReinsertCard();
            Applet app = svc.simulatorRuntime.resolveApplet(svc.appletAID);
            if (!(app instanceof FootballMemberApplet)) {
                svc.ejectCard();
                return null;
            }
            FootballMemberApplet fma = (FootballMemberApplet) app;
            byte[] plainInfo = fma.adminDecryptPersonalInfo();
            byte[] plainAvatar = fma.adminDecryptAvatar();
            AdminCardProfile profile = new AdminCardProfile();
            profile.memberInfo = (plainInfo != null && plainInfo.length > 0)
                    ? CardModels.MemberInfo.deserialize(new String(plainInfo, StandardCharsets.UTF_8))
                    : new CardModels.MemberInfo();
            if (profile.memberInfo.cardId == null || profile.memberInfo.cardId.isEmpty()) {
                profile.memberInfo.cardId = svc.getCardId();
            }
            profile.avatarBytes = (plainAvatar != null && plainAvatar.length > 0) ? plainAvatar : null;
            profile.summary = svc.getSummary();
            svc.ejectCard();
            return profile;
        } catch (Exception ignored) {
            return null;
        }
    }

    /**
     * Quan tri Admin: Cap nhat thong tin ca nhan (va tuy chon anh dai dien) ma hoa AES-128 truc tiep vao file EEPROM tren o cung.
     * Giu nguyen ma PIN, PUK, so du, diem, lich su giao dich va cap khoa RSA cua the.
     */
    public static CardModels.CardSummary adminSaveProfileToDisk(
            Path eepromPath, CardModels.MemberInfo info, byte[] avatarBytes, boolean updateAvatar) throws CardException {
        if (eepromPath == null || !Files.isRegularFile(eepromPath)) {
            throw new CardException("Không tìm thấy file EEPROM của thẻ để cập nhật!", 0x6A82);
        }
        validatePersonalInfo(info);
        if (info.fullName == null || info.fullName.trim().isEmpty()) {
            throw new CardException("Họ và tên không được để trống!", 0x6A80);
        }
        SmartCardService svc = new SmartCardService();
        svc.setStoragePath(eepromPath);
        svc.insertOrReinsertCard();
        try {
            svc.adminUpdateInsertedCardProfile(info, avatarBytes, updateAvatar);
            return svc.getSummary();
        } finally {
            svc.ejectCard();
        }
    }

    /**
     * Quan tri Admin: Cap nhat ho so ma hoa AES truc tiep len the dang cam tren dau doc POS hien tai va luu ra o cung.
     */
    public void adminUpdateInsertedCardProfile(
            CardModels.MemberInfo info, byte[] avatarBytes, boolean updateAvatar) throws CardException {
        requireCard();
        validatePersonalInfo(info);
        if (info.fullName == null || info.fullName.trim().isEmpty()) {
            throw new CardException("Họ và tên không được để trống!", 0x6A80);
        }
        byte[] infoBytes = info.serialize().getBytes(StandardCharsets.UTF_8);
        if (infoBytes.length > 224) {
            throw new CardException("Thông tin cá nhân vượt quá dung lượng cho phép trên thẻ!", CardConstants.SW_DATA_TOO_LARGE & 0xFFFF);
        }
        if (updateAvatar && avatarBytes != null && avatarBytes.length > CardConstants.MAX_AVATAR_PLAIN_LEN) {
            throw new CardException("Ảnh đại diện vượt quá dung lượng cho phép trên thẻ!", CardConstants.SW_DATA_TOO_LARGE & 0xFFFF);
        }
        Applet app = simulatorRuntime.resolveApplet(appletAID);
        if (!(app instanceof FootballMemberApplet)) {
            throw new CardException("Không thể truy cập applet thẻ hiện tại!", 0x6F00);
        }
        byte[] cardIdBytes = (info.cardId != null && !info.cardId.trim().isEmpty())
                ? info.cardId.trim().getBytes(StandardCharsets.UTF_8) : null;
        ((FootballMemberApplet) app).adminUpdateProfile(cardIdBytes, infoBytes, avatarBytes, updateAvatar);
        persistEepromIfConfigured();
    }

    /**
     * Doc nhanh Card ID cong khai (khong can PIN) tu 1 file EEPROM tren o cung.
     */
    public static String readCardIdFromDisk(Path eepromPath) {
        if (eepromPath == null || !Files.isRegularFile(eepromPath)) {
            return "";
        }
        try {
            SmartCardService svc = new SmartCardService();
            svc.setStoragePath(eepromPath);
            svc.insertOrReinsertCard();
            String id = svc.getCardId();
            return id == null ? "" : id.trim();
        } catch (Exception ignored) {
            return "";
        }
    }

    /**
     * Luu trang thai EEPROM hien tai cua the ao ra o cung (ghi atomic qua file
     * tam).
     */
    public void persistEepromIfConfigured() {
        if (storagePath == null || simulatorRuntime == null || appletAID == null) {
            return;
        }
        try {
            Applet app = simulatorRuntime.resolveApplet(appletAID);
            if (!(app instanceof FootballMemberApplet)) {
                return;
            }
            byte[] snapshot = ((FootballMemberApplet) app).exportEepromSnapshot();
            Path parent = storagePath.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = storagePath.resolveSibling(storagePath.getFileName().toString() + ".tmp");
            Files.write(tmp, snapshot);
            Files.move(tmp, storagePath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ex) {
            // Fallback neu he thong file khong ho tro ATOMIC_MOVE
            try {
                Applet app = simulatorRuntime.resolveApplet(appletAID);
                if (app instanceof FootballMemberApplet) {
                    byte[] snapshot = ((FootballMemberApplet) app).exportEepromSnapshot();
                    Files.write(storagePath, snapshot);
                }
            } catch (Exception ignored) {
                log("[CẢNH BÁO] Không thể lưu EEPROM thẻ ra ổ cứng: " + ex.getMessage());
            }
        }
    }

    // =========================================================================
    // 1. XAC THUC PIN / PUK & KHOA THE
    // =========================================================================

    /**
     * Huy trang thai xac thuc PIN hien tai (ca phien POS lan chip the) — dung khi nguoi dung
     * khong hoan tat doi PIN/PUK lan dau.
     */
    public void resetPinSession() {
        pinVerifiedSession = false;
        if (simulatorRuntime != null && appletAID != null) {
            try {
                Applet app = simulatorRuntime.resolveApplet(appletAID);
                if (app instanceof FootballMemberApplet) {
                    ((FootballMemberApplet) app).resetPinValidation();
                }
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * Hoan tat bat buoc doi ma PIN va PUK o lan dang nhap dau tien cua the moi cap.
     * Kiem tra hop le toan bo truoc khi ghi len chip (doi PUK truoc, sau do doi PIN)
     * de tranh truong hop nhap sai PUK cu nhung PIN da bi doi.
     */
    public void completeFirstLoginChange(
            String currentPin, String newPin, String currentPuk, String newPuk) throws CardException {
        requireCard();
        CardModels.CardSummary sum = getSummary();
        if (!sum.requiresFirstLoginChange()) {
            return;
        }
        if (sum.mustChangePin) {
            if (currentPin == null || currentPin.isEmpty()) {
                throw new CardException("Vui lòng nhập mã PIN hiện tại!", 0x6A80);
            }
            validatePinFormat(newPin, "Mã PIN mới");
            if (newPin.equals(currentPin)) {
                throw new CardException("Mã PIN mới phải khác mã PIN mặc định/hiện tại!", 0x6A80);
            }
        }
        if (sum.mustChangePuk) {
            if (currentPuk == null || currentPuk.isEmpty() || currentPuk.length() > CardConstants.PUK_MAX_SIZE) {
                throw new CardException("Vui lòng nhập mã PUK hiện tại hợp lệ (mặc định: 888888)!", 0x6A80);
            }
            validatePukFormat(newPuk, "Mã PUK mới");
            if (newPuk.equals(currentPuk)) {
                throw new CardException("Mã PUK mới phải khác mã PUK mặc định/hiện tại!", 0x6A80);
            }
            if (sum.mustChangePin && newPuk.equals(newPin)) {
                throw new CardException("Mã PUK mới phải khác mã PIN mới để đảm bảo bảo mật!", 0x6A80);
            }
        }

        // Doi PUK truoc (neu sai PUK cu se dung lai ngay, khong lam doi PIN)
        if (sum.mustChangePuk) {
            changePuk(currentPuk, newPuk);
        }
        // Sau do doi PIN va tu dong xac thuc lai bang PIN moi
        if (sum.mustChangePin) {
            changePin(currentPin, newPin);
        }
    }

    public void verifyPin(String pin) throws CardException {
        requireCard();
        byte[] data = pin.getBytes(StandardCharsets.US_ASCII);
        ResponseAPDU resp = send(CardConstants.INS_VERIFY_PIN, 0x00, 0x00, data);
        int sw = resp.getSW();
        if (sw == 0x9000) {
            pinVerifiedSession = true;
            return;
        }
        pinVerifiedSession = false;
        if (sw == (CardConstants.SW_CARD_LOCKED & 0xFFFF)) {
            throw new CardException("Thẻ đã bị KHÓA do nhập sai PIN quá 3 lần! Vui lòng dùng mã PUK để mở khóa.", sw);
        }
        if ((sw & 0xFFF0) == 0x63C0) {
            int remaining = sw & 0x0F;
            throw new CardException("Sai mã PIN! Còn lại " + remaining + " lần thử.", sw);
        }
        throw new CardException("Xác thực PIN thất bại (SW=" + hexSW(sw) + ")", sw);
    }

    public void changePin(String newPin) throws CardException {
        requireCard();
        validatePinFormat(newPin, "Mã PIN mới");
        if (pinVerifiedSession) {
            verifyOperationSignature("CHANGE_PIN", "Đổi mã PIN", "");
        }
        byte[] data = newPin.getBytes(StandardCharsets.US_ASCII);
        ResponseAPDU resp = send(CardConstants.INS_CHANGE_PIN, 0x00, 0x00, data);
        checkSW(resp, "Đổi mã PIN thất bại");
        // Sau khi đổi PIN cần xác thực lại với PIN mới
        verifyPin(newPin);
    }

    public void changePin(String oldPin, String newPin) throws CardException {
        requireCard();
        if (oldPin == null || oldPin.isEmpty()) {
            throw new CardException("Vui lòng nhập mã PIN hiện tại!", 0x6A80);
        }
        validatePinFormat(newPin, "Mã PIN mới");
        if (newPin.equals(oldPin)) {
            throw new CardException("Mã PIN mới phải khác mã PIN hiện tại!", 0x6A80);
        }
        verifyPin(oldPin);
        changePin(newPin);
    }

    public void changePuk(String oldPuk, String newPuk) throws CardException {
        requireCard();
        if (oldPuk == null || oldPuk.isEmpty() || oldPuk.length() > CardConstants.PUK_MAX_SIZE) {
            throw new CardException("Mã PUK hiện tại không hợp lệ!", 0x6A80);
        }
        validatePukFormat(newPuk, "Mã PUK mới");
        if (newPuk.equals(oldPuk)) {
            throw new CardException("Mã PUK mới phải khác mã PUK hiện tại!", 0x6A80);
        }
        if (!getSummary().locked) {
            verifyOperationSignature("CHANGE_PUK", "Đổi mã PUK", "");
        }
        byte[] oldPukBytes = oldPuk.getBytes(StandardCharsets.US_ASCII);
        byte[] newPukBytes = newPuk.getBytes(StandardCharsets.US_ASCII);
        byte[] payload = new byte[1 + oldPukBytes.length + 1 + newPukBytes.length];
        payload[0] = (byte) oldPukBytes.length;
        System.arraycopy(oldPukBytes, 0, payload, 1, oldPukBytes.length);
        payload[1 + oldPukBytes.length] = (byte) newPukBytes.length;
        System.arraycopy(newPukBytes, 0, payload, 2 + oldPukBytes.length, newPukBytes.length);

        ResponseAPDU resp = send(CardConstants.INS_CHANGE_PUK, 0x00, 0x00, payload);
        if (resp.getSW() == (CardConstants.SW_PUK_LOCKED & 0xFFFF)) {
            throw new CardException("Mã PUK đã bị KHÓA do nhập sai quá 5 lần!", resp.getSW());
        }
        if (resp.getSW() == (CardConstants.SW_WRONG_PUK & 0xFFFF)) {
            throw new CardException("Mã PUK hiện tại không chính xác!", resp.getSW());
        }
        checkSW(resp, "Đổi mã PUK thất bại");
    }

    public void unblockPinWithPuk(String puk, String newPin) throws CardException {
        requireCard();
        if (puk == null || puk.isEmpty() || puk.length() > CardConstants.PUK_MAX_SIZE) {
            throw new CardException("Mã PUK không hợp lệ!", 0x6A80);
        }
        validatePinFormat(newPin, "Mã PIN đặt lại");
        byte[] pukBytes = puk.getBytes(StandardCharsets.US_ASCII);
        byte[] pinBytes = newPin.getBytes(StandardCharsets.US_ASCII);
        byte[] payload = new byte[1 + pukBytes.length + 1 + pinBytes.length];
        payload[0] = (byte) pukBytes.length;
        System.arraycopy(pukBytes, 0, payload, 1, pukBytes.length);
        payload[1 + pukBytes.length] = (byte) pinBytes.length;
        System.arraycopy(pinBytes, 0, payload, 2 + pukBytes.length, pinBytes.length);

        ResponseAPDU resp = send(CardConstants.INS_UNBLOCK_PIN, 0x00, 0x00, payload);
        if (resp.getSW() == (CardConstants.SW_PUK_LOCKED & 0xFFFF)) {
            throw new CardException("Mã PUK đã bị KHÓA do nhập sai quá 5 lần!", resp.getSW());
        }
        if (resp.getSW() == (CardConstants.SW_WRONG_PUK & 0xFFFF)) {
            throw new CardException("Mã PUK không chính xác!", resp.getSW());
        }
        checkSW(resp, "Mở khóa thẻ bằng PUK thất bại");
        pinVerifiedSession = false;
    }

    private static void validatePinFormat(String pin, String label) throws CardException {
        if (pin == null || pin.length() < 4 || pin.length() > CardConstants.PIN_MAX_SIZE) {
            throw new CardException(label + " phải có từ 4 đến " + CardConstants.PIN_MAX_SIZE + " ký tự!", 0x6700);
        }
    }

    private static void validatePukFormat(String puk, String label) throws CardException {
        if (puk == null || puk.length() < 4 || puk.length() > CardConstants.PUK_MAX_SIZE) {
            throw new CardException(label + " phải có từ 4 đến " + CardConstants.PUK_MAX_SIZE + " ký tự!", 0x6700);
        }
    }

    public void lockCardEmergency() throws CardException {
        requireCard();
        ResponseAPDU resp = send(CardConstants.INS_LOCK_CARD, 0x00, 0x00, null);
        checkSW(resp, "Khóa thẻ thất bại");
        pinVerifiedSession = false;
    }

    // =========================================================================
    // 2. CARD ID & THONG TIN CA NHAN (MA HOA AES-128)
    // =========================================================================

    public void setCardId(String cardId) throws CardException {
        requireCard();
        byte[] data = cardId.getBytes(StandardCharsets.UTF_8);
        ResponseAPDU resp = send(CardConstants.INS_SET_CARD_ID, 0x00, 0x00, data);
        checkSW(resp, "Ghi Card ID that bai");
    }

    public String getCardId() throws CardException {
        requireCard();
        ResponseAPDU resp = send(CardConstants.INS_GET_CARD_ID, 0x00, 0x00, null);
        checkSW(resp, "Doc Card ID that bai");
        return new String(resp.getData(), StandardCharsets.UTF_8);
    }

    private static final Pattern VN_PHONE_PATTERN = Pattern.compile("^(0|\\+84)[35789]\\d{8}$");
    private static final DateTimeFormatter STRICT_DOB_FORMATTER = DateTimeFormatter
            .ofPattern("dd/MM/uuuu")
            .withResolverStyle(ResolverStyle.STRICT);

    public static void validatePersonalInfo(CardModels.MemberInfo info) throws CardException {
        if (info == null) {
            throw new CardException("Thông tin chủ thẻ không được để trống!", 0x6A80);
        }
        validatePhoneNumber(info.phoneNumber);
        validateDateOfBirth(info.dateOfBirth);
    }

    public static void validatePhoneNumber(String phone) throws CardException {
        String trimmed = phone == null ? "" : phone.trim();
        if (trimmed.isEmpty()) {
            throw new CardException("Vui lòng nhập số điện thoại!", 0x6A80);
        }
        if (!VN_PHONE_PATTERN.matcher(trimmed).matches()) {
            throw new CardException(
                    "Số điện thoại không hợp lệ! Vui lòng nhập 10 chữ số bắt đầu bằng 03, 05, 07, 08, 09 (hoặc +84).",
                    0x6A80);
        }
    }

    public static void validateDateOfBirth(String dob) throws CardException {
        String trimmed = dob == null ? "" : dob.trim();
        if (trimmed.isEmpty()) {
            throw new CardException("Vui lòng nhập ngày sinh (định dạng dd/MM/yyyy)!", 0x6A80);
        }
        LocalDate parsed;
        try {
            parsed = LocalDate.parse(trimmed, STRICT_DOB_FORMATTER);
        } catch (DateTimeParseException ex) {
            throw new CardException(
                    "Ngày sinh không hợp lệ! Vui lòng nhập đúng định dạng dd/MM/yyyy và ngày có thực (ví dụ: 15/08/2002).",
                    0x6A80);
        }
        LocalDate today = LocalDate.now();
        if (parsed.isAfter(today)) {
            throw new CardException("Ngày sinh không được lớn hơn ngày hiện tại!", 0x6A80);
        }
        if (parsed.isBefore(today.minusYears(120))) {
            throw new CardException("Ngày sinh không hợp lệ (tuổi vượt quá 120)!", 0x6A80);
        }
    }

    public void savePersonalInfo(CardModels.MemberInfo info) throws CardException {
        requireCard();
        validatePersonalInfo(info);
        if (pinVerifiedSession) {
            verifyOperationSignature("SAVE_INFO", "Lưu thông tin chủ thẻ", info.cardId);
        }
        writePersonalInfoPayload(info);
    }

    private void writePersonalInfoPayload(CardModels.MemberInfo info) throws CardException {
        requireCard();
        if (info.cardId != null && !info.cardId.isEmpty()) {
            setCardId(info.cardId);
        }
        byte[] data = info.serialize().getBytes(StandardCharsets.UTF_8);
        ResponseAPDU resp = send(CardConstants.INS_SET_PERSONAL_INFO, 0x00, 0x00, data);
        checkSW(resp, "Luu & ma hoa thong tin ca nhan that bai");
    }

    public CardModels.MemberInfo readPersonalInfo() throws CardException {
        requireCard();
        if (pinVerifiedSession) {
            verifyOperationSignature("READ_INFO", "Đọc thông tin từ thẻ", "");
        }
        ResponseAPDU resp = send(CardConstants.INS_GET_PERSONAL_INFO, 0x00, 0x00, null);
        checkSW(resp, "Doc & giai ma thong tin ca nhan that bai");
        String raw = new String(resp.getData(), StandardCharsets.UTF_8);
        return CardModels.MemberInfo.deserialize(raw);
    }

    /**
     * Doc du lieu dang ma hoa AES thuc te trong EEPROM the (dung de demo bao mat).
     */
    public String readEncryptedPersonalInfoHex() throws CardException {
        requireCard();
        ResponseAPDU resp = send(CardConstants.INS_GET_ENCRYPTED_DUMP, 0x00, 0x00, null);
        checkSW(resp, "Doc du lieu ma hoa that bai");
        return toHex(resp.getData());
    }

    /**
     * Luu anh dai dien chu the (JPEG <= 6128 bytes) xuong chip theo tung goi 200 bytes va ma hoa AES.
     * Truyen null hoac mang rong de xoa anh tren the.
     */
    public void saveAvatar(byte[] jpegBytes) throws CardException {
        requireCard();
        int avatarLen = (jpegBytes == null) ? 0 : jpegBytes.length;
        if (avatarLen > CardConstants.MAX_AVATAR_PLAIN_LEN) {
            throw new CardException(
                    "Dung lượng ảnh sau nén (" + avatarLen + " bytes) vượt quá giới hạn EEPROM thẻ ("
                            + CardConstants.MAX_AVATAR_PLAIN_LEN + " bytes)!",
                    CardConstants.SW_DATA_TOO_LARGE & 0xFFFF);
        }
        if (pinVerifiedSession) {
            verifyOperationSignature("SAVE_AVATAR", avatarLen == 0 ? "Xóa ảnh chủ thẻ" : "Lưu ảnh chủ thẻ", "len=" + avatarLen);
        }
        if (avatarLen == 0) {
            ResponseAPDU resp = send(CardConstants.INS_SET_AVATAR_CHUNK, 0x00, 0x01, null);
            checkSW(resp, "Xoa anh dai dien that bai");
            return;
        }
        int chunkSize = CardConstants.AVATAR_CHUNK_SIZE;
        int totalChunks = (avatarLen + chunkSize - 1) / chunkSize;
        for (int i = 0; i < totalChunks; i++) {
            int start = i * chunkSize;
            int end = Math.min(start + chunkSize, avatarLen);
            byte[] slice = Arrays.copyOfRange(jpegBytes, start, end);
            int flags = (i == totalChunks - 1) ? 0x01 : 0x00;
            ResponseAPDU resp = send(CardConstants.INS_SET_AVATAR_CHUNK, i, flags, slice);
            checkSW(resp, "Luu anh dai dien that bai (goi " + i + ")");
        }
    }

    /**
     * Doc va giai ma anh dai dien chu the tu EEPROM (bat buoc da xac thuc PIN).
     * Tra ve mang rong neu the chua co anh.
     */
    public byte[] readAvatar() throws CardException {
        requireCard();
        if (pinVerifiedSession) {
            verifyOperationSignature("READ_AVATAR", "Đọc ảnh chủ thẻ", "");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int maxChunks = (CardConstants.MAX_AVATAR_PLAIN_LEN / CardConstants.AVATAR_CHUNK_SIZE) + 2;
        for (int i = 0; i < maxChunks; i++) {
            ResponseAPDU resp = send(CardConstants.INS_GET_AVATAR_CHUNK, i, 0x00, null);
            checkSW(resp, "Doc anh dai dien that bai");
            byte[] part = resp.getData();
            if (part == null || part.length == 0) {
                break;
            }
            out.write(part, 0, part.length);
            if (part.length < CardConstants.AVATAR_CHUNK_SIZE) {
                break;
            }
        }
        return out.toByteArray();
    }

    /**
     * Doc file anh (JPG/PNG), tu dong crop vuong 100x100 px va nen JPEG <= 6KB de luu vao chip the.
     */
    public static byte[] compressAvatarFromFile(File file) throws IOException {
        if (file == null || !file.isFile()) {
            throw new IOException("Không tìm thấy file ảnh đã chọn!");
        }
        BufferedImage img = ImageIO.read(file);
        if (img == null) {
            throw new IOException("Định dạng file ảnh không hợp lệ! Hãy chọn ảnh JPG hoặc PNG.");
        }
        return compressAvatar(img);
    }

    /**
     * Tai anh tu URL (vi du avatarUrl tren Firestore) va nen ve <= 6KB.
     */
    public static byte[] compressAvatarFromUrl(String urlStr) throws IOException {
        if (urlStr == null || urlStr.trim().isEmpty()) {
            return new byte[0];
        }
        URLConnection conn = URI.create(urlStr.trim()).toURL().openConnection();
        conn.setConnectTimeout(4000);
        conn.setReadTimeout(4000);
        try (InputStream in = conn.getInputStream()) {
            BufferedImage img = ImageIO.read(in);
            if (img == null) {
                return new byte[0];
            }
            return compressAvatar(img);
        }
    }

    /**
     * Crop vuong trung tam, resize 100x100 px va nen JPEG vua voi bo nho EEPROM the (<= 6128 bytes).
     */
    public static byte[] compressAvatar(BufferedImage src) throws IOException {
        if (src == null) {
            throw new IOException("Ảnh đầu vào rỗng!");
        }
        int size = Math.min(src.getWidth(), src.getHeight());
        int x = (src.getWidth() - size) / 2;
        int y = (src.getHeight() - size) / 2;
        BufferedImage cropped = src.getSubimage(x, y, size, size);

        int targetDim = 100;
        BufferedImage resized = new BufferedImage(targetDim, targetDim, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = resized.createGraphics();
        g2.setColor(Color.WHITE);
        g2.fillRect(0, 0, targetDim, targetDim);
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.drawImage(cropped, 0, 0, targetDim, targetDim, null);
        g2.dispose();

        float[] qualities = { 0.80f, 0.65f, 0.50f, 0.35f, 0.22f };
        byte[] last = null;
        for (float q : qualities) {
            last = encodeJpeg(resized, q);
            if (last.length <= CardConstants.MAX_AVATAR_PLAIN_LEN) {
                return last;
            }
        }
        // Fallback: giam kich thuoc xuong 72x72 neu anh qua nhieu chi tiet
        BufferedImage smaller = new BufferedImage(72, 72, BufferedImage.TYPE_INT_RGB);
        Graphics2D g3 = smaller.createGraphics();
        g3.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g3.drawImage(resized, 0, 0, 72, 72, null);
        g3.dispose();
        byte[] compact = encodeJpeg(smaller, 0.50f);
        if (compact.length > CardConstants.MAX_AVATAR_PLAIN_LEN) {
            throw new IOException("Ảnh quá lớn không thể nén dưới 6KB!");
        }
        return compact;
    }

    private static byte[] encodeJpeg(BufferedImage image, float quality) throws IOException {
        Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpg");
        if (!writers.hasNext()) {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(image, "jpg", baos);
            return baos.toByteArray();
        }
        ImageWriter writer = writers.next();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (MemoryCacheImageOutputStream ios = new MemoryCacheImageOutputStream(baos)) {
            writer.setOutput(ios);
            ImageWriteParam param = writer.getDefaultWriteParam();
            if (param.canWriteCompressed()) {
                param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                param.setCompressionQuality(quality);
            }
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return baos.toByteArray();
    }

    // =========================================================================
    // 3. NAP TIEN, THANH TOAN, TICH DIEM, DOI QUA & LICH SU TREN THE
    // =========================================================================

    public void topUp(int amountVnd) throws CardException {
        requireCard();
        if (pinVerifiedSession) {
            verifyOperationSignature("TOP_UP", "Nạp tiền (" + amountVnd + " VND)", String.valueOf(amountVnd));
        }
        byte[] payload = packAmountAndNow(amountVnd);
        ResponseAPDU resp = send(CardConstants.INS_TOP_UP, 0x00, 0x00, payload);
        checkSW(resp, "Nap tien that bai");
    }

    public CardModels.PayResult pay(int amountVnd, byte txType, String referenceId) throws CardException {
        requireCard();
        String opCode = (txType == CardConstants.TX_PAY_BOOKING) ? "PAY_BOOKING" : "PAY_SERVICE";
        String opLabel = (txType == CardConstants.TX_PAY_BOOKING) ? "Thanh toán đặt sân" : "Thanh toán dịch vụ";
        SignatureVerificationRecord sigRec = null;
        if (pinVerifiedSession) {
            sigRec = verifyOperationSignature(opCode, opLabel, (referenceId == null ? "" : referenceId) + "|" + amountVnd);
        }
        byte[] payload = packAmountAndNow(amountVnd);
        ResponseAPDU resp = send(CardConstants.INS_PAY, txType & 0xFF, 0x00, payload);
        checkSW(resp, "Thanh toan that bai");

        ByteBuffer bb = ByteBuffer.wrap(resp.getData());
        CardModels.PayResult result = new CardModels.PayResult();
        result.earnedPoints = bb.getInt();
        result.newBalance = bb.getInt();
        if (sigRec == null) {
            sigRec = verifyOperationSignature(opCode, opLabel, (referenceId == null ? "" : referenceId) + "|" + amountVnd);
        }
        result.rsaSignatureBase64 = sigRec.signatureBase64;
        return result;
    }

    public int redeemReward(int pointsCost) throws CardException {
        requireCard();
        if (pinVerifiedSession) {
            verifyOperationSignature("REDEEM_REWARD", "Đổi quà (" + pointsCost + " điểm)", String.valueOf(pointsCost));
        }
        byte[] payload = packAmountAndNow(pointsCost);
        ResponseAPDU resp = send(CardConstants.INS_REDEEM_REWARD, 0x00, 0x00, payload);
        checkSW(resp, "Doi qua that bai");
        return ByteBuffer.wrap(resp.getData()).getInt();
    }

    public CardModels.CardSummary getSummary() throws CardException {
        requireCard();
        ResponseAPDU resp = send(CardConstants.INS_GET_SUMMARY, 0x00, 0x00, null);
        checkSW(resp, "Doc trang thai the that bai");
        ByteBuffer bb = ByteBuffer.wrap(resp.getData());
        CardModels.CardSummary summary = new CardModels.CardSummary();
        summary.balance = bb.getInt();
        summary.loyaltyPoints = bb.getInt();
        summary.totalSpent = bb.getInt();
        summary.tierCode = bb.get();
        summary.locked = bb.get() == 1;
        summary.pinTriesRemaining = bb.get() & 0xFF;
        summary.pukTriesRemaining = bb.hasRemaining() ? (bb.get() & 0xFF) : CardConstants.PUK_TRY_LIMIT;
        byte flags = bb.hasRemaining() ? bb.get() : 0;
        summary.mustChangePin = (flags & CardConstants.FLAG_MUST_CHANGE_PIN) != 0;
        summary.mustChangePuk = (flags & CardConstants.FLAG_MUST_CHANGE_PUK) != 0;
        return summary;
    }

    public List<CardModels.CardTxRecord> getOnCardTxHistory() throws CardException {
        requireCard();
        ResponseAPDU resp = send(CardConstants.INS_GET_TX_HISTORY, 0x00, 0x00, null);
        checkSW(resp, "Doc lich su giao dich tren the that bai");
        byte[] data = resp.getData();
        List<CardModels.CardTxRecord> list = new ArrayList<>();
        if (data.length == 0) {
            return list;
        }
        int count = data[0] & 0xFF;
        ByteBuffer bb = ByteBuffer.wrap(data, 1, data.length - 1);
        for (int i = 0; i < count && bb.remaining() >= 13; i++) {
            CardModels.CardTxRecord r = new CardModels.CardTxRecord();
            r.type = bb.get();
            r.amount = bb.getInt();
            r.pointsDelta = bb.getInt();
            r.timestampSec = bb.getInt();
            list.add(r);
        }
        return list;
    }

    // =========================================================================
    // 4. XAC THUC CHU KY SO RSA (CHONG GIA MAO THE)
    // =========================================================================

    public PublicKey getCardRsaPublicKey() throws CardException {
        requireCard();
        ResponseAPDU modResp = send(CardConstants.INS_GET_PUBLIC_KEY, 0x00, 0x00, null);
        checkSW(modResp, "Doc RSA Modulus that bai");
        ResponseAPDU expResp = send(CardConstants.INS_GET_PUBLIC_KEY, 0x01, 0x00, null);
        checkSW(expResp, "Doc RSA Exponent that bai");
        try {
            BigInteger modulus = new BigInteger(1, modResp.getData());
            BigInteger exponent = new BigInteger(1, expResp.getData());
            KeyFactory kf = KeyFactory.getInstance("RSA");
            return kf.generatePublic(new RSAPublicKeySpec(modulus, exponent));
        } catch (Exception e) {
            throw new CardException("Khong the tai tao RSA Public Key: " + e.getMessage(), 0x6F00);
        }
    }

    public String getCardRsaPublicKeyBase64() throws CardException {
        return Base64.getEncoder().encodeToString(getCardRsaPublicKey().getEncoded());
    }

    public byte[] signChallenge(byte[] challenge) throws CardException {
        requireCard();
        ResponseAPDU resp = send(CardConstants.INS_SIGN_CHALLENGE, 0x00, 0x00, challenge);
        checkSW(resp, "Ky so RSA that bai");
        return resp.getData();
    }

    public static PublicKey decodePublicKeyBase64(String base64X509) throws CardException {
        if (base64X509 == null || base64X509.trim().isEmpty()) {
            throw new CardException("Khóa công khai RSA rỗng!", SW_RSA_AUTH_FAILED);
        }
        try {
            byte[] encoded = Base64.getDecoder().decode(base64X509.trim());
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(encoded));
        } catch (Exception e) {
            throw new CardException("Khóa công khai RSA đăng ký trên hệ thống không hợp lệ: " + e.getMessage(), SW_RSA_AUTH_FAILED);
        }
    }

    /**
     * Xac thuc ky so RSA-1024 ngay khi cam the (Challenge-Response voi SecureRandom nonce).
     * Neu co khoa cong khai da dang ky tren may chu (expectedServerPubKeyBase64), bat buoc khoa tren the
     * phai khop tuyet doi voi khoa he thong va ky thanh cong challenge de chong gia mao / nhan ban the.
     */
    public SignatureVerificationRecord authenticateCardOnInsert(String expectedServerPubKeyBase64) throws CardException {
        requireCard();
        PublicKey cardPubKey = getCardRsaPublicKey();
        PublicKey verifyKey = cardPubKey;
        boolean withServerKey = false;

        if (expectedServerPubKeyBase64 != null && !expectedServerPubKeyBase64.trim().isEmpty()) {
            PublicKey serverPubKey = decodePublicKeyBase64(expectedServerPubKeyBase64);
            if (!Arrays.equals(cardPubKey.getEncoded(), serverPubKey.getEncoded())) {
                rsaAuthenticatedSession = false;
                trustedSessionPublicKey = null;
                throw new CardException(
                        "CẢNH BÁO GIẢ MẠO THẺ: Khóa công khai RSA trên thẻ KHÔNG khớp với khóa đã đăng ký trên hệ thống!",
                        SW_RSA_AUTH_FAILED);
            }
            verifyKey = serverPubKey;
            withServerKey = true;
        }

        String cid = "";
        try {
            cid = getCardId();
        } catch (Exception ignored) {
        }
        SignatureVerificationRecord rec = executeSignedChallenge(verifyKey, "CARD_INSERT", "Xác thực thẻ khi cắm", cid, withServerKey);
        this.trustedSessionPublicKey = verifyKey;
        this.verifiedWithServerKey = withServerKey;
        this.rsaAuthenticatedSession = true;
        return rec;
    }

    /**
     * Doi chieu & ghim khoa cong khai tu may chu (goi sau khi biet UID cua chu the).
     */
    public SignatureVerificationRecord pinTrustedServerPublicKey(String expectedServerPubKeyBase64) throws CardException {
        if (expectedServerPubKeyBase64 == null || expectedServerPubKeyBase64.trim().isEmpty()) {
            return null;
        }
        return authenticateCardOnInsert(expectedServerPubKeyBase64);
    }

    /**
     * Xac thuc ky so RSA-1024 truoc moi thao tac tren the (nap tien, dich vu, luu/doc thong tin, doi qua, doi PIN/PUK...).
     * Doi chieu khoa cong khai hien tai voi khoa da ghim trong phien va xac minh chu ky challenge moi nhat.
     */
    public SignatureVerificationRecord verifyOperationSignature(
            String actionCode, String actionLabel, String payloadDetail) throws CardException {
        requireCard();
        PublicKey cardPubKey = getCardRsaPublicKey();
        PublicKey verifyKey = cardPubKey;

        if (trustedSessionPublicKey != null) {
            if (!Arrays.equals(cardPubKey.getEncoded(), trustedSessionPublicKey.getEncoded())) {
                rsaAuthenticatedSession = false;
                throw new CardException(
                        "CẢNH BÁO GIẢ MẠO: Khóa công khai RSA của thẻ không khớp với phiên đã xác thực! Thao tác '"
                                + actionLabel + "' đã bị chặn.",
                        SW_RSA_AUTH_FAILED);
            }
            verifyKey = trustedSessionPublicKey;
        } else {
            trustedSessionPublicKey = cardPubKey;
        }

        return executeSignedChallenge(verifyKey, actionCode, actionLabel, payloadDetail, verifiedWithServerKey);
    }

    private SignatureVerificationRecord executeSignedChallenge(
            PublicKey verifyKey, String actionCode, String actionLabel, String payloadDetail, boolean withServerKey)
            throws CardException {
        byte[] nonce = new byte[16];
        SECURE_RANDOM.nextBytes(nonce);
        String detail = (payloadDetail == null) ? "" : payloadDetail.trim();
        if (detail.length() > 36) {
            detail = detail.substring(0, 36);
        }
        String rawChallenge = "OP|" + actionCode + "|" + detail + "|" + (System.currentTimeMillis() / 1000L)
                + "|" + toCompactHex(nonce);
        byte[] challengeBytes = rawChallenge.getBytes(StandardCharsets.UTF_8);
        if (challengeBytes.length > 120) {
            challengeBytes = Arrays.copyOf(challengeBytes, 120);
        }

        byte[] sigBytes = signChallenge(challengeBytes);
        boolean valid;
        try {
            Signature verifier = Signature.getInstance("SHA1withRSA");
            verifier.initVerify(verifyKey);
            verifier.update(challengeBytes);
            valid = verifier.verify(sigBytes);
        } catch (Exception e) {
            rsaAuthenticatedSession = false;
            throw new CardException("Lỗi xác minh chữ ký số RSA: " + e.getMessage(), SW_RSA_AUTH_FAILED);
        }

        if (!valid) {
            rsaAuthenticatedSession = false;
            throw new CardException(
                    "Xác thực chữ ký số RSA THẤT BẠI cho thao tác '" + actionLabel + "'! Thẻ có dấu hiệu bị giả mạo.",
                    SW_RSA_AUTH_FAILED);
        }

        String sigBase64 = Base64.getEncoder().encodeToString(sigBytes);
        String fp = formatSignatureFingerprint(sigBytes);
        long nowMs = System.currentTimeMillis();

        this.rsaAuthenticatedSession = true;
        this.lastVerifiedAction = actionLabel;
        this.lastVerifiedSignatureBase64 = sigBase64;
        this.lastVerifiedFingerprint = fp;
        this.lastVerifiedTimestampMs = nowMs;
        this.verifiedOperationCount++;

        SignatureVerificationRecord rec = new SignatureVerificationRecord(
                actionCode, actionLabel, sigBase64, fp, withServerKey, nowMs, this.verifiedOperationCount);
        log("[RSA VERIFIED #" + this.verifiedOperationCount + "] " + actionLabel + " | sig=" + fp);
        if (signatureAuditListener != null) {
            signatureAuditListener.accept(rec);
        }
        return rec;
    }

    public boolean verifyCardAuthenticity() throws CardException {
        return authenticateCardOnInsert(null) != null;
    }

    private static String toCompactHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02X", b));
        }
        return sb.toString();
    }

    private static String formatSignatureFingerprint(byte[] sigBytes) {
        if (sigBytes == null || sigBytes.length < 6) {
            return "";
        }
        return String.format("%02X%02X%02X%02X...%02X%02X",
                sigBytes[0], sigBytes[1], sigBytes[2], sigBytes[3],
                sigBytes[sigBytes.length - 2], sigBytes[sigBytes.length - 1]);
    }

    public static class SignatureVerificationRecord {
        public final String actionCode;
        public final String actionLabel;
        public final String signatureBase64;
        public final String shortFingerprint;
        public final boolean verifiedWithServerKey;
        public final long timestampMs;
        public final int sequenceNumber;

        public SignatureVerificationRecord(
                String actionCode, String actionLabel, String signatureBase64,
                String shortFingerprint, boolean verifiedWithServerKey, long timestampMs, int sequenceNumber) {
            this.actionCode = actionCode;
            this.actionLabel = actionLabel;
            this.signatureBase64 = signatureBase64;
            this.shortFingerprint = shortFingerprint;
            this.verifiedWithServerKey = verifiedWithServerKey;
            this.timestampMs = timestampMs;
            this.sequenceNumber = sequenceNumber;
        }
    }

    // =========================================================================
    // APDU TRANSPORT & HELPERS
    // =========================================================================

    private void requireCard() throws CardException {
        if (!isCardInserted()) {
            throw new CardException("Chưa đưa thẻ ảo vào đầu đọc! Hãy bấm 'Khởi tạo / Quẹt thẻ ảo'.", 0x6F00);
        }
    }

    private ResponseAPDU send(byte ins, int p1, int p2, byte[] data) {
        CommandAPDU cmd = (data == null || data.length == 0)
                ? new CommandAPDU(CardConstants.CLA_PROPRIETARY & 0xFF, ins & 0xFF, p1, p2)
                : new CommandAPDU(CardConstants.CLA_PROPRIETARY & 0xFF, ins & 0xFF, p1, p2, data);
        log(">> CMD : " + toHex(cmd.getBytes()));
        ResponseAPDU resp = simulator.transmitCommand(cmd);
        log("<< RESP: " + toHex(resp.getBytes()) + " [SW=" + hexSW(resp.getSW()) + "]");
        if (isMutatingInstruction(ins) || (ins == CardConstants.INS_SET_AVATAR_CHUNK && p2 == 0x01)) {
            persistEepromIfConfigured();
        }
        return resp;
    }

    private static boolean isMutatingInstruction(byte ins) {
        return ins == CardConstants.INS_VERIFY_PIN
                || ins == CardConstants.INS_CHANGE_PIN
                || ins == CardConstants.INS_UNBLOCK_PIN
                || ins == CardConstants.INS_LOCK_CARD
                || ins == CardConstants.INS_CHANGE_PUK
                || ins == CardConstants.INS_SET_CARD_ID
                || ins == CardConstants.INS_SET_PERSONAL_INFO
                || ins == CardConstants.INS_TOP_UP
                || ins == CardConstants.INS_PAY
                || ins == CardConstants.INS_REDEEM_REWARD;
    }

    private void checkSW(ResponseAPDU resp, String errorPrefix) throws CardException {
        int sw = resp.getSW();
        if (sw == 0x9000)
            return;
        if (sw == (CardConstants.SW_PIN_VERIFICATION_REQUIRED & 0xFFFF)) {
            throw new CardException("Vui lòng xác thực mã PIN trước khi thực hiện thao tác này!", sw);
        }
        if (sw == (CardConstants.SW_CARD_LOCKED & 0xFFFF)) {
            throw new CardException("Thẻ đang bị KHÓA! Vui lòng mở khóa bằng mã PUK.", sw);
        }
        if (sw == (CardConstants.SW_INSUFFICIENT_BALANCE & 0xFFFF)) {
            throw new CardException("Số dư trong thẻ không đủ để thanh toán!", sw);
        }
        if (sw == (CardConstants.SW_INSUFFICIENT_POINTS & 0xFFFF)) {
            throw new CardException("Điểm tích lũy không đủ để đổi quà này!", sw);
        }
        if (sw == (CardConstants.SW_INVALID_AMOUNT & 0xFFFF)) {
            throw new CardException("Số tiền / số điểm không hợp lệ!", sw);
        }
        if (sw == (CardConstants.SW_KEY_UNWRAP_FAILED & 0xFFFF)) {
            throw new CardException("Giải mã khóa chủ (Master Key) từ khe khóa thất bại! Dữ liệu khóa không hợp lệ.", sw);
        }
        throw new CardException(errorPrefix + " (SW=" + hexSW(sw) + ")", sw);
    }

    private static byte[] packAmountAndNow(int amount) {
        int nowSec = (int) (System.currentTimeMillis() / 1000L);
        return ByteBuffer.allocate(8).putInt(amount).putInt(nowSec).array();
    }

    private void log(String msg) {
        if (apduLogger != null) {
            apduLogger.accept(msg);
        }
    }

    public static String toHex(byte[] bytes) {
        if (bytes == null || bytes.length == 0)
            return "(rong)";
        StringBuilder sb = new StringBuilder(bytes.length * 3);
        for (byte b : bytes) {
            sb.append(String.format("%02X ", b));
        }
        return sb.toString().trim();
    }

    private static String hexSW(int sw) {
        return String.format("%04X", sw & 0xFFFF);
    }

    public static class IssuedCardResult {
        public String cardId;
        public CardModels.CardSummary summary;
        public String rsaPublicKeyBase64;
        public Path eepromPath;
    }

    public static class CardException extends Exception {
        public final int sw;

        public CardException(String message, int sw) {
            super(message);
            this.sw = sw;
        }
    }
}
