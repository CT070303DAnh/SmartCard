package com.footballcard.card;

import com.footballcard.applet.CardConstants;
import com.footballcard.applet.FootballMemberApplet;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Cum 8 (POS Card): Nghiep vu Quan tri Admin — cap the hang loat, cap lai the mat,
 * khoa/mo khoa the tren o dia, khoi phuc khan cap Khe 3, xem/sua ho so & nap tien truc tiep (Cach 2).
 */
public class CardAdminService {

    private final CardTransportSession transport;
    private final CardRsaSecurityService rsa;
    private final CardWalletService wallet;

    public CardAdminService(CardTransportSession transport, CardRsaSecurityService rsa, CardWalletService wallet) {
        this.transport = transport;
        this.rsa = rsa;
        this.wallet = wallet;
    }

    // ===== THAO TAC ADMIN TREN THE DANG CAM TREN DAU DOC POS =====

    public void adminRecoverInsertedCardPinPuk(String resetPin, String resetPuk) throws SmartCardService.CardException {
        adminRecoverInsertedCardPinPuk(CardConstants.ADMIN_RECOVERY_SECRET, resetPin, resetPuk);
    }

    public void adminRecoverInsertedCardPinPuk(
            byte[] adminSecret, String resetPin, String resetPuk) throws SmartCardService.CardException {
        transport.requireCard();
        CardAuthService.validatePinFormat(resetPin, "Mã PIN đặt lại");
        CardAuthService.validatePukFormat(resetPuk, "Mã PUK đặt lại");
        FootballMemberApplet app = transport.resolveMemberApplet();
        if (app == null) {
            throw new SmartCardService.CardException("Không thể truy cập applet thẻ hiện tại!", 0x6F00);
        }
        try {
            app.adminRecoverPinAndPuk(
                    adminSecret,
                    resetPin.getBytes(StandardCharsets.US_ASCII),
                    resetPuk.getBytes(StandardCharsets.US_ASCII));
        } catch (javacard.framework.ISOException isoEx) {
            int sw = isoEx.getReason() & 0xFFFF;
            if (sw == (CardConstants.SW_KEY_UNWRAP_FAILED & 0xFFFF)) {
                throw new SmartCardService.CardException("Khóa khôi phục Quản trị (Slot 3) không chính xác!", sw);
            }
            throw new SmartCardService.CardException("Khôi phục khẩn cấp PIN/PUK thất bại (SW=" + CardTransportSession.hexSW(sw) + ")", sw);
        }
        transport.setPinVerifiedSession(false);
        CardEepromStorage.persistEeprom(transport);
    }

    public SmartCardService.AdminTopUpResult adminTopUpInsertedCard(int amountVnd) throws SmartCardService.CardException {
        return adminTopUpInsertedCard(CardConstants.ADMIN_RECOVERY_SECRET, amountVnd);
    }

    public SmartCardService.AdminTopUpResult adminTopUpInsertedCard(byte[] adminSecret, int amountVnd)
            throws SmartCardService.CardException {
        transport.requireCard();
        if (amountVnd <= 0) {
            throw new SmartCardService.CardException("Số tiền nạp phải lớn hơn 0!", CardConstants.SW_INVALID_AMOUNT & 0xFFFF);
        }
        if (wallet.getSummary().locked) {
            throw new SmartCardService.CardException(
                    "Thẻ đang bị KHÓA! Vui lòng mở khóa thẻ trước khi nạp tiền.",
                    CardConstants.SW_CARD_LOCKED & 0xFFFF);
        }
        SmartCardService.SignatureVerificationRecord sigRec = rsa.verifyOperationSignature(
                "ADMIN_TOP_UP", "Admin nạp tiền (" + amountVnd + " VND)", String.valueOf(amountVnd));

        FootballMemberApplet app = transport.resolveMemberApplet();
        if (app == null) {
            throw new SmartCardService.CardException("Không thể truy cập applet thẻ hiện tại!", 0x6F00);
        }
        int nowSec = (int) (System.currentTimeMillis() / 1000L);
        try {
            app.adminTopUp(adminSecret, amountVnd, nowSec);
        } catch (javacard.framework.ISOException isoEx) {
            int sw = isoEx.getReason() & 0xFFFF;
            if (sw == (CardConstants.SW_KEY_UNWRAP_FAILED & 0xFFFF)) {
                throw new SmartCardService.CardException("Khóa Quản trị (Slot 3) không hợp lệ! Không thể nạp tiền.", sw);
            }
            if (sw == (CardConstants.SW_CARD_LOCKED & 0xFFFF)) {
                throw new SmartCardService.CardException("Thẻ đang bị KHÓA! Vui lòng mở khóa thẻ trước khi nạp tiền.", sw);
            }
            throw new SmartCardService.CardException("Admin nạp tiền thất bại (SW=" + CardTransportSession.hexSW(sw) + ")", sw);
        }
        CardEepromStorage.persistEeprom(transport);

        SmartCardService.AdminTopUpResult result = new SmartCardService.AdminTopUpResult();
        result.summary = wallet.getSummary();
        result.rsaSignatureBase64 = sigRec.signatureBase64;
        return result;
    }

    public void adminUpdateInsertedCardProfile(
            CardModels.MemberInfo info, byte[] avatarBytes, boolean updateAvatar) throws SmartCardService.CardException {
        transport.requireCard();
        CardProfileService.validatePersonalInfo(info);
        if (info.fullName == null || info.fullName.trim().isEmpty()) {
            throw new SmartCardService.CardException("Họ và tên không được để trống!", 0x6A80);
        }
        byte[] infoBytes = info.serialize().getBytes(StandardCharsets.UTF_8);
        if (infoBytes.length > 224) {
            throw new SmartCardService.CardException(
                    "Thông tin cá nhân vượt quá dung lượng cho phép trên thẻ!", CardConstants.SW_DATA_TOO_LARGE & 0xFFFF);
        }
        if (updateAvatar && avatarBytes != null && avatarBytes.length > CardConstants.MAX_AVATAR_PLAIN_LEN) {
            throw new SmartCardService.CardException(
                    "Ảnh đại diện vượt quá dung lượng cho phép trên thẻ!", CardConstants.SW_DATA_TOO_LARGE & 0xFFFF);
        }
        FootballMemberApplet app = transport.resolveMemberApplet();
        if (app == null) {
            throw new SmartCardService.CardException("Không thể truy cập applet thẻ hiện tại!", 0x6F00);
        }
        byte[] cardIdBytes = (info.cardId != null && !info.cardId.trim().isEmpty())
                ? info.cardId.trim().getBytes(StandardCharsets.UTF_8) : null;
        app.adminUpdateProfile(cardIdBytes, infoBytes, avatarBytes, updateAvatar);
        CardEepromStorage.persistEeprom(transport);
    }

    // ===== THAO TAC ADMIN TRUC TIEP TREN FILE EEPROM O DIA =====

    public static SmartCardService.IssuedCardResult issueCardForUser(
            CardModels.MemberInfo info, String initialPin, int initialBalance, Path targetEepromPath)
            throws SmartCardService.CardException {
        if (info == null || info.cardId == null || info.cardId.trim().isEmpty()) {
            throw new SmartCardService.CardException("Mã thẻ (Card ID) không được để trống!", 0x6A80);
        }
        String pinToSet = (initialPin == null || initialPin.isEmpty()) ? "123456" : initialPin;
        CardAuthService.validatePinFormat(pinToSet, "Mã PIN khởi tạo");
        if (initialBalance < 0) {
            throw new SmartCardService.CardException("Số dư khởi tạo không được âm!", CardConstants.SW_INVALID_AMOUNT & 0xFFFF);
        }

        SmartCardService issuer = new SmartCardService();
        issuer.setStoragePath(targetEepromPath);
        issuer.insertNewSimulatedCard();
        issuer.verifyPin("123456");
        if (!"123456".equals(pinToSet)) {
            issuer.changePin("123456", pinToSet);
        }
        issuer.profile().writePersonalInfoPayload(info);
        if (initialBalance > 0) {
            issuer.topUp(initialBalance);
        }

        FootballMemberApplet app = issuer.transport().resolveMemberApplet();
        if (app != null) {
            app.setFirstLoginFlags((byte) (CardConstants.FLAG_MUST_CHANGE_PIN | CardConstants.FLAG_MUST_CHANGE_PUK));
        }
        issuer.persistEepromIfConfigured();

        SmartCardService.IssuedCardResult result = new SmartCardService.IssuedCardResult();
        result.cardId = info.cardId.trim();
        result.summary = issuer.getSummary();
        result.rsaPublicKeyBase64 = issuer.getCardRsaPublicKeyBase64();
        result.eepromPath = targetEepromPath;
        issuer.ejectCard();
        return result;
    }

    public static SmartCardService.IssuedCardResult replaceLostCardForUser(
            Path oldCardEepromPath, CardModels.MemberInfo newInfo, String initialPin,
            int fallbackBalance, int fallbackPoints, int fallbackTotalSpent, Path newCardEepromPath)
            throws SmartCardService.CardException {
        if (newInfo == null || newInfo.cardId == null || newInfo.cardId.trim().isEmpty()) {
            throw new SmartCardService.CardException("Mã thẻ mới không được để trống!", 0x6A80);
        }
        String pinToSet = (initialPin == null || initialPin.isEmpty()) ? "123456" : initialPin;
        CardAuthService.validatePinFormat(pinToSet, "Mã PIN khởi tạo");

        int transferBalance = Math.max(0, fallbackBalance);
        int transferPoints = Math.max(0, fallbackPoints);
        int transferTotalSpent = Math.max(0, fallbackTotalSpent);

        if (oldCardEepromPath != null && Files.isRegularFile(oldCardEepromPath)) {
            CardModels.CardSummary oldSum = CardEepromStorage.readSummaryFromDisk(oldCardEepromPath);
            if (oldSum != null) {
                transferBalance = Math.max(transferBalance, oldSum.balance);
                transferPoints = Math.max(transferPoints, oldSum.loyaltyPoints);
                transferTotalSpent = Math.max(transferTotalSpent, oldSum.totalSpent);
            }
            lockCardFileOnDisk(oldCardEepromPath);
        }

        SmartCardService issuer = new SmartCardService();
        issuer.setStoragePath(newCardEepromPath);
        issuer.insertNewSimulatedCard();
        issuer.verifyPin("123456");
        if (!"123456".equals(pinToSet)) {
            issuer.changePin("123456", pinToSet);
        }
        issuer.profile().writePersonalInfoPayload(newInfo);

        FootballMemberApplet app = issuer.transport().resolveMemberApplet();
        if (app != null) {
            app.seedFinancialState(transferBalance, transferPoints, transferTotalSpent);
            app.setFirstLoginFlags((byte) (CardConstants.FLAG_MUST_CHANGE_PIN | CardConstants.FLAG_MUST_CHANGE_PUK));
        }
        issuer.persistEepromIfConfigured();

        SmartCardService.IssuedCardResult result = new SmartCardService.IssuedCardResult();
        result.cardId = newInfo.cardId.trim();
        result.summary = issuer.getSummary();
        result.rsaPublicKeyBase64 = issuer.getCardRsaPublicKeyBase64();
        result.eepromPath = newCardEepromPath;
        issuer.ejectCard();
        return result;
    }

    public static boolean lockCardFileOnDisk(Path eepromPath) throws SmartCardService.CardException {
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

    public static boolean unlockCardFileOnDisk(Path eepromPath, String adminPuk, String resetPin)
            throws SmartCardService.CardException {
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

    public static boolean adminRecoverPinPukOnDisk(Path eepromPath, String resetPin, String resetPuk)
            throws SmartCardService.CardException {
        return adminRecoverPinPukOnDisk(eepromPath, CardConstants.ADMIN_RECOVERY_SECRET, resetPin, resetPuk);
    }

    public static boolean adminRecoverPinPukOnDisk(
            Path eepromPath, byte[] adminSecret, String resetPin, String resetPuk) throws SmartCardService.CardException {
        if (eepromPath == null || !Files.isRegularFile(eepromPath)) {
            return false;
        }
        SmartCardService svc = new SmartCardService();
        svc.setStoragePath(eepromPath);
        svc.insertOrReinsertCard();
        try {
            svc.admin().adminRecoverInsertedCardPinPuk(adminSecret, resetPin, resetPuk);
            return true;
        } finally {
            svc.ejectCard();
        }
    }

    public static SmartCardService.AdminTopUpResult adminTopUpOnDisk(Path eepromPath, int amountVnd)
            throws SmartCardService.CardException {
        return adminTopUpOnDisk(eepromPath, CardConstants.ADMIN_RECOVERY_SECRET, amountVnd);
    }

    public static SmartCardService.AdminTopUpResult adminTopUpOnDisk(
            Path eepromPath, byte[] adminSecret, int amountVnd) throws SmartCardService.CardException {
        if (eepromPath == null || !Files.isRegularFile(eepromPath)) {
            throw new SmartCardService.CardException("Không tìm thấy file thẻ EEPROM cục bộ để nạp tiền!", 0x6A82);
        }
        if (amountVnd <= 0) {
            throw new SmartCardService.CardException("Số tiền nạp phải lớn hơn 0!", CardConstants.SW_INVALID_AMOUNT & 0xFFFF);
        }
        SmartCardService svc = new SmartCardService();
        svc.setStoragePath(eepromPath);
        svc.insertOrReinsertCard();
        try {
            return svc.admin().adminTopUpInsertedCard(adminSecret, amountVnd);
        } finally {
            svc.ejectCard();
        }
    }

    public static SmartCardService.AdminCardProfile adminReadProfileFromDisk(Path eepromPath) {
        if (eepromPath == null || !Files.isRegularFile(eepromPath)) {
            return null;
        }
        try {
            SmartCardService svc = new SmartCardService();
            svc.setStoragePath(eepromPath);
            svc.insertOrReinsertCard();
            FootballMemberApplet fma = svc.transport().resolveMemberApplet();
            if (fma == null) {
                svc.ejectCard();
                return null;
            }
            byte[] plainInfo = fma.adminDecryptPersonalInfo();
            byte[] plainAvatar = fma.adminDecryptAvatar();
            SmartCardService.AdminCardProfile profile = new SmartCardService.AdminCardProfile();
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

    public static CardModels.CardSummary adminSaveProfileToDisk(
            Path eepromPath, CardModels.MemberInfo info, byte[] avatarBytes, boolean updateAvatar)
            throws SmartCardService.CardException {
        if (eepromPath == null || !Files.isRegularFile(eepromPath)) {
            throw new SmartCardService.CardException("Không tìm thấy file EEPROM của thẻ để cập nhật!", 0x6A82);
        }
        CardProfileService.validatePersonalInfo(info);
        if (info.fullName == null || info.fullName.trim().isEmpty()) {
            throw new SmartCardService.CardException("Họ và tên không được để trống!", 0x6A80);
        }
        SmartCardService svc = new SmartCardService();
        svc.setStoragePath(eepromPath);
        svc.insertOrReinsertCard();
        try {
            svc.admin().adminUpdateInsertedCardProfile(info, avatarBytes, updateAvatar);
            return svc.getSummary();
        } finally {
            svc.ejectCard();
        }
    }
}
