package com.footballcard.card;

import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.security.PublicKey;
import java.util.List;
import java.util.function.Consumer;

/**
 * Facade / Orchestrator cho tang dich vu the thong minh POS (tuong thich nguoc 100%).
 *
 * Dieu phoi va ket noi 8 service chuyen trach theo tung cum chuc nang:
 * - {@link CardTransportSession}   : Giao tiep APDU & vong doi dau doc the jCardSim
 * - {@link CardEepromStorage}      : Luu tru atomic file .eeprom (FBC4) tren o dia
 * - {@link CardRsaSecurityService} : Xac thuc ky so RSA-1024 khi cam the & moi thao tac
 * - {@link CardAuthService}        : Xac thuc PIN / PUK, doi lan dau & khoa the
 * - {@link CardProfileService}     : Ho so ca nhan AES & validate SDT / Ngay sinh
 * - {@link CardAvatarService}      : Nen anh JPEG <= 6KB & APDU Chunking 200B
 * - {@link CardWalletService}      : Nap tien, thanh toan, tich diem, doi qua & lich su 5 GD
 * - {@link CardAdminService}       : Cap the, cap lai the, Khe 3 Admin & nap tien truc tiep
 */
public class SmartCardService {

    public static final int SW_RSA_AUTH_FAILED = 0x6988;

    private final CardTransportSession transport;
    private final CardRsaSecurityService rsaService;
    private final CardWalletService walletService;
    private final CardAuthService authService;
    private final CardProfileService profileService;
    private final CardAvatarService avatarService;
    private final CardAdminService adminService;

    public SmartCardService() {
        this.transport = new CardTransportSession();
        this.rsaService = new CardRsaSecurityService(transport);
        this.transport.setOnSessionReset(rsaService::resetSessionState);
        this.walletService = new CardWalletService(transport, rsaService);
        this.authService = new CardAuthService(transport, rsaService, walletService);
        this.profileService = new CardProfileService(transport, rsaService);
        this.avatarService = new CardAvatarService(transport, rsaService);
        this.adminService = new CardAdminService(transport, rsaService, walletService);
    }

    // ===== TRUY CAP TRUC TIEP TUNG SERVICE CON =====

    public CardTransportSession transport()   { return transport; }
    public CardRsaSecurityService rsa()       { return rsaService; }
    public CardAuthService auth()             { return authService; }
    public CardProfileService profile()       { return profileService; }
    public CardAvatarService avatar()         { return avatarService; }
    public CardWalletService wallet()         { return walletService; }
    public CardAdminService admin()           { return adminService; }

    // ===== 1. VONG DOI THE & LUU TRU EEPROM =====

    public void setStoragePath(Path storagePath)                          { transport.setStoragePath(storagePath); }
    public Path getStoragePath()                                          { return transport.getStoragePath(); }
    public boolean hasSavedCardOnDisk()                                   { return transport.hasSavedCardOnDisk(); }
    public void setApduLogger(Consumer<String> logger)                    { transport.setApduLogger(logger); }
    public void insertNewSimulatedCard()                                  { transport.insertNewSimulatedCard(); }
    public boolean insertOrReinsertCard()                                 { return transport.insertOrReinsertCard(); }
    public boolean hasCreatedCard()                                       { return transport.hasCreatedCard(); }
    public boolean isCardInserted()                                       { return transport.isCardInserted(); }
    public boolean isPinVerifiedSession()                                 { return transport.isPinVerifiedSession(); }
    public void ejectCard()                                               { transport.ejectCard(); }
    public boolean switchCardFile(Path newStoragePath)                    { return transport.switchCardFile(newStoragePath); }
    public void persistEepromIfConfigured()                               { CardEepromStorage.persistEeprom(transport); }
    public void migrateStoragePath(Path newPath, boolean deleteOldFile)   { CardEepromStorage.migrateStoragePath(transport, newPath, deleteOldFile); }
    public static Path getCardFilePath(Path cardsDir, String cardId)      { return CardEepromStorage.getCardFilePath(cardsDir, cardId); }
    public static String readCardIdFromDisk(Path eepromPath)              { return CardEepromStorage.readCardIdFromDisk(eepromPath); }
    public static CardModels.CardSummary readSummaryFromDisk(Path path)   { return CardEepromStorage.readSummaryFromDisk(path); }
    public static String toHex(byte[] bytes)                              { return CardTransportSession.toHex(bytes); }

    // ===== 2. XAC THUC PIN / PUK & KHOA THE =====

    public boolean isSessionMasterKeyLoaded()                             { return authService.isSessionMasterKeyLoaded(); }
    public void resetPinSession()                                         { authService.resetPinSession(); }
    public void completeFirstLoginChange(String curPin, String newPin, String curPuk, String newPuk) throws CardException {
        authService.completeFirstLoginChange(curPin, newPin, curPuk, newPuk);
    }
    public void verifyPin(String pin) throws CardException                { authService.verifyPin(pin); }
    public void changePin(String newPin) throws CardException             { authService.changePin(newPin); }
    public void changePin(String oldPin, String newPin) throws CardException { authService.changePin(oldPin, newPin); }
    public void changePuk(String oldPuk, String newPuk) throws CardException { authService.changePuk(oldPuk, newPuk); }
    public void unblockPinWithPuk(String puk, String newPin) throws CardException { authService.unblockPinWithPuk(puk, newPin); }
    public void lockCardEmergency() throws CardException                  { authService.lockCardEmergency(); }

    // ===== 3. HO SO CA NHAN & VALIDATE =====

    public void setCardId(String cardId) throws CardException             { profileService.setCardId(cardId); }
    public String getCardId() throws CardException                        { return profileService.getCardId(); }
    public void savePersonalInfo(CardModels.MemberInfo info) throws CardException { profileService.savePersonalInfo(info); }
    public CardModels.MemberInfo readPersonalInfo() throws CardException  { return profileService.readPersonalInfo(); }
    public String readEncryptedPersonalInfoHex() throws CardException     { return profileService.readEncryptedPersonalInfoHex(); }
    public static void validatePersonalInfo(CardModels.MemberInfo info) throws CardException { CardProfileService.validatePersonalInfo(info); }
    public static void validatePhoneNumber(String phone) throws CardException { CardProfileService.validatePhoneNumber(phone); }
    public static void validateDateOfBirth(String dob) throws CardException { CardProfileService.validateDateOfBirth(dob); }

    // ===== 4. ANH DAI DIEN (NEN JPEG & CHUNKING) =====

    public void saveAvatar(byte[] jpegBytes) throws CardException         { avatarService.saveAvatar(jpegBytes); }
    public byte[] readAvatar() throws CardException                       { return avatarService.readAvatar(); }
    public static byte[] compressAvatarFromFile(File file) throws IOException { return CardAvatarService.compressAvatarFromFile(file); }
    public static byte[] compressAvatarFromUrl(String url) throws IOException { return CardAvatarService.compressAvatarFromUrl(url); }
    public static byte[] compressAvatar(BufferedImage src) throws IOException { return CardAvatarService.compressAvatar(src); }

    // ===== 5. TAI CHINH, THANH TOAN, TICH DIEM & DOI QUA =====

    public void topUp(int amountVnd) throws CardException                 { walletService.topUp(amountVnd); }
    public CardModels.PayResult pay(int amountVnd, byte txType, String referenceId) throws CardException {
        return walletService.pay(amountVnd, txType, referenceId);
    }
    public int redeemReward(int pointsCost) throws CardException          { return walletService.redeemReward(pointsCost); }
    public CardModels.CardSummary getSummary() throws CardException       { return walletService.getSummary(); }
    public List<CardModels.CardTxRecord> getOnCardTxHistory() throws CardException { return walletService.getOnCardTxHistory(); }

    // ===== 6. XAC THUC CHU KY SO RSA-1024 =====

    public void setSignatureAuditListener(Consumer<SignatureVerificationRecord> listener) { rsaService.setSignatureAuditListener(listener); }
    public boolean isRsaAuthenticatedSession()                            { return rsaService.isRsaAuthenticatedSession(); }
    public boolean isVerifiedWithServerKey()                              { return rsaService.isVerifiedWithServerKey(); }
    public String getLastVerifiedAction()                                 { return rsaService.getLastVerifiedAction(); }
    public String getLastVerifiedSignatureBase64()                        { return rsaService.getLastVerifiedSignatureBase64(); }
    public String getLastVerifiedFingerprint()                            { return rsaService.getLastVerifiedFingerprint(); }
    public long getLastVerifiedTimestampMs()                              { return rsaService.getLastVerifiedTimestampMs(); }
    public int getVerifiedOperationCount()                                { return rsaService.getVerifiedOperationCount(); }
    public PublicKey getCardRsaPublicKey() throws CardException           { return rsaService.getCardRsaPublicKey(); }
    public String getCardRsaPublicKeyBase64() throws CardException        { return rsaService.getCardRsaPublicKeyBase64(); }
    public byte[] signChallenge(byte[] challenge) throws CardException    { return rsaService.signChallenge(challenge); }
    public static PublicKey decodePublicKeyBase64(String b64) throws CardException { return CardRsaSecurityService.decodePublicKeyBase64(b64); }
    public SignatureVerificationRecord authenticateCardOnInsert(String serverPubKey) throws CardException {
        return rsaService.authenticateCardOnInsert(serverPubKey);
    }
    public SignatureVerificationRecord pinTrustedServerPublicKey(String serverPubKey) throws CardException {
        return rsaService.pinTrustedServerPublicKey(serverPubKey);
    }
    public SignatureVerificationRecord verifyOperationSignature(String code, String label, String detail) throws CardException {
        return rsaService.verifyOperationSignature(code, label, detail);
    }
    public boolean verifyCardAuthenticity() throws CardException          { return rsaService.verifyCardAuthenticity(); }

    // ===== 7. QUAN TRI ADMIN (CAP THE, KHE 3 & NAP TRUC TIEP) =====

    public void adminRecoverInsertedCardPinPuk(String resetPin, String resetPuk) throws CardException {
        adminService.adminRecoverInsertedCardPinPuk(resetPin, resetPuk);
    }
    public void adminRecoverInsertedCardPinPuk(byte[] adminSecret, String resetPin, String resetPuk) throws CardException {
        adminService.adminRecoverInsertedCardPinPuk(adminSecret, resetPin, resetPuk);
    }
    public AdminTopUpResult adminTopUpInsertedCard(int amountVnd) throws CardException {
        return adminService.adminTopUpInsertedCard(amountVnd);
    }
    public AdminTopUpResult adminTopUpInsertedCard(byte[] adminSecret, int amountVnd) throws CardException {
        return adminService.adminTopUpInsertedCard(adminSecret, amountVnd);
    }
    public void adminUpdateInsertedCardProfile(CardModels.MemberInfo info, byte[] avatar, boolean updateAvatar) throws CardException {
        adminService.adminUpdateInsertedCardProfile(info, avatar, updateAvatar);
    }
    public static IssuedCardResult issueCardForUser(CardModels.MemberInfo info, String pin, int initBal, Path path) throws CardException {
        return CardAdminService.issueCardForUser(info, pin, initBal, path);
    }
    public static IssuedCardResult replaceLostCardForUser(
            Path oldPath, CardModels.MemberInfo newInfo, String pin, int bal, int pts, int spent, Path newPath) throws CardException {
        return CardAdminService.replaceLostCardForUser(oldPath, newInfo, pin, bal, pts, spent, newPath);
    }
    public static boolean lockCardFileOnDisk(Path eepromPath) throws CardException {
        return CardAdminService.lockCardFileOnDisk(eepromPath);
    }
    public static boolean unlockCardFileOnDisk(Path eepromPath, String adminPuk, String resetPin) throws CardException {
        return CardAdminService.unlockCardFileOnDisk(eepromPath, adminPuk, resetPin);
    }
    public static boolean adminRecoverPinPukOnDisk(Path eepromPath, String resetPin, String resetPuk) throws CardException {
        return CardAdminService.adminRecoverPinPukOnDisk(eepromPath, resetPin, resetPuk);
    }
    public static boolean adminRecoverPinPukOnDisk(Path eepromPath, byte[] secret, String resetPin, String resetPuk) throws CardException {
        return CardAdminService.adminRecoverPinPukOnDisk(eepromPath, secret, resetPin, resetPuk);
    }
    public static AdminTopUpResult adminTopUpOnDisk(Path eepromPath, int amountVnd) throws CardException {
        return CardAdminService.adminTopUpOnDisk(eepromPath, amountVnd);
    }
    public static AdminTopUpResult adminTopUpOnDisk(Path eepromPath, byte[] secret, int amountVnd) throws CardException {
        return CardAdminService.adminTopUpOnDisk(eepromPath, secret, amountVnd);
    }
    public static AdminCardProfile adminReadProfileFromDisk(Path eepromPath) {
        return CardAdminService.adminReadProfileFromDisk(eepromPath);
    }
    public static CardModels.CardSummary adminSaveProfileToDisk(
            Path eepromPath, CardModels.MemberInfo info, byte[] avatar, boolean updateAvatar) throws CardException {
        return CardAdminService.adminSaveProfileToDisk(eepromPath, info, avatar, updateAvatar);
    }

    // ===== DTO & EXCEPTION DUNG CHUNG =====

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

    public static class IssuedCardResult {
        public String cardId;
        public CardModels.CardSummary summary;
        public String rsaPublicKeyBase64;
        public Path eepromPath;
    }

    public static class AdminTopUpResult {
        public CardModels.CardSummary summary;
        public String rsaSignatureBase64;
    }

    public static class AdminCardProfile {
        public CardModels.MemberInfo memberInfo;
        public byte[] avatarBytes;
        public CardModels.CardSummary summary;
    }

    public static class CardException extends Exception {
        public final int sw;

        public CardException(String message, int sw) {
            super(message);
            this.sw = sw;
        }
    }
}
