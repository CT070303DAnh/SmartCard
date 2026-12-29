package com.footballcard.applet;

import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;

/**
 * Java Card Applet Gateway / APDU Router cho The Thanh Vien San Bong (jCardSim 3.0.5).
 *
 * Dieu phoi 19 lenh APDU (CLA = 0x80) den 6 module chuyen trach:
 * - {@link AppletKeyVault}        : Master Key AES-128, KDF SHA-256 & 3 khe boc khoa (PIN/PUK/Admin)
 * - {@link PinAuthManager}        : Xac thuc PIN/PUK, co doi lan dau, khoa the & khoi phuc Khe 3
 * - {@link EncryptedProfileStore} : Card ID, ho so ca nhan & anh dai dien ma hoa AES (Chunking 200B)
 * - {@link WalletLedgerManager}   : Nap tien, thanh toan, tich diem theo hang, doi qua & Ring Buffer 5 GD
 * - {@link RsaSignatureModule}    : Cap khoa RSA-1024 & ky so challenge chong gia mao the
 * - {@link AppletSnapshotCodec}   : Dong goi / khoi phuc snapshot EEPROM (FBC1..FBC4)
 */
public class FootballMemberApplet extends Applet {

    private final PinAuthManager authManager;
    private final AppletKeyVault keyVault;
    private final EncryptedProfileStore profileStore;
    private final WalletLedgerManager walletLedger;
    private final RsaSignatureModule rsaModule;

    private FootballMemberApplet() {
        authManager = new PinAuthManager();
        keyVault = new AppletKeyVault(
                authManager.pinValue, authManager.pinLen,
                authManager.pukValue, authManager.pukLen);
        authManager.bindKeyVault(keyVault);
        profileStore = new EncryptedProfileStore(authManager, keyVault);
        walletLedger = new WalletLedgerManager(authManager, keyVault);
        rsaModule = new RsaSignatureModule(authManager);

        register();
    }

    public static void install(byte[] bArray, short bOffset, byte bLength) {
        new FootballMemberApplet();
    }

    @Override
    public void deselect() {
        authManager.resetPinValidation();
    }

    @Override
    public void process(APDU apdu) {
        if (selectingApplet()) {
            return;
        }

        byte[] buf = apdu.getBuffer();
        if (buf[ISO7816.OFFSET_CLA] != CardConstants.CLA_PROPRIETARY) {
            ISOException.throwIt(ISO7816.SW_CLA_NOT_SUPPORTED);
        }

        byte ins = buf[ISO7816.OFFSET_INS];
        switch (ins) {
            // --- Cum 1: Xac thuc PIN / PUK & Khoa the ---
            case CardConstants.INS_VERIFY_PIN:
                authManager.verifyPin(apdu);
                break;
            case CardConstants.INS_CHANGE_PIN:
                authManager.changePin(apdu);
                break;
            case CardConstants.INS_UNBLOCK_PIN:
                authManager.unblockPin(apdu);
                break;
            case CardConstants.INS_LOCK_CARD:
                authManager.lockCard();
                break;
            case CardConstants.INS_CHANGE_PUK:
                authManager.changePuk(apdu);
                break;

            // --- Cum 2: Card ID, Ho so ca nhan & Anh dai dien AES ---
            case CardConstants.INS_SET_CARD_ID:
                profileStore.setCardId(apdu);
                break;
            case CardConstants.INS_GET_CARD_ID:
                profileStore.getCardId(apdu);
                break;
            case CardConstants.INS_SET_PERSONAL_INFO:
                profileStore.setPersonalInfo(apdu);
                break;
            case CardConstants.INS_GET_PERSONAL_INFO:
                profileStore.getPersonalInfo(apdu);
                break;
            case CardConstants.INS_GET_ENCRYPTED_DUMP:
                profileStore.getEncryptedDump(apdu);
                break;
            case CardConstants.INS_SET_AVATAR_CHUNK:
                profileStore.setAvatarChunk(apdu);
                break;
            case CardConstants.INS_GET_AVATAR_CHUNK:
                profileStore.getAvatarChunk(apdu);
                break;

            // --- Cum 3: Vi the, Tich diem, Doi qua & Ring Buffer ---
            case CardConstants.INS_TOP_UP:
                walletLedger.topUp(apdu);
                break;
            case CardConstants.INS_PAY:
                walletLedger.pay(apdu);
                break;
            case CardConstants.INS_REDEEM_REWARD:
                walletLedger.redeemReward(apdu);
                break;
            case CardConstants.INS_GET_SUMMARY:
                walletLedger.getSummary(apdu);
                break;
            case CardConstants.INS_GET_TX_HISTORY:
                walletLedger.getTxHistory(apdu);
                break;

            // --- Cum 4: Chu ky so RSA-1024 ---
            case CardConstants.INS_GET_PUBLIC_KEY:
                rsaModule.getPublicKey(apdu);
                break;
            case CardConstants.INS_SIGN_CHALLENGE:
                rsaModule.signChallenge(apdu);
                break;

            default:
                ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
        }
    }

    // =========================================================================
    // CONG JCARDSIM CHO SNAPSHOT EEPROM & QUAN TRI ADMIN (KHE 3)
    // =========================================================================

    public byte[] exportEepromSnapshot() {
        return AppletSnapshotCodec.exportSnapshot(authManager, keyVault, profileStore, walletLedger, rsaModule);
    }

    public void importEepromSnapshot(byte[] data) {
        AppletSnapshotCodec.importSnapshot(data, authManager, keyVault, profileStore, walletLedger, rsaModule);
    }

    public void setFirstLoginFlags(byte flags) {
        authManager.setFirstLoginFlags(flags);
    }

    public void resetPinValidation() {
        authManager.resetPinValidation();
    }

    public boolean isSessionMasterKeyLoaded() {
        return keyVault.isSessionMasterKeyLoaded();
    }

    public void seedFinancialState(int initialBalance, int initialPoints, int initialTotalSpent) {
        walletLedger.seedFinancialState(initialBalance, initialPoints, initialTotalSpent);
    }

    public byte[] adminDecryptPersonalInfo() {
        return profileStore.adminDecryptPersonalInfo(CardConstants.ADMIN_RECOVERY_SECRET);
    }

    public byte[] adminDecryptPersonalInfo(byte[] adminSecret) {
        return profileStore.adminDecryptPersonalInfo(adminSecret);
    }

    public byte[] adminDecryptAvatar() {
        return profileStore.adminDecryptAvatar(CardConstants.ADMIN_RECOVERY_SECRET);
    }

    public byte[] adminDecryptAvatar(byte[] adminSecret) {
        return profileStore.adminDecryptAvatar(adminSecret);
    }

    public void adminUpdateProfile(byte[] newCardIdBytes, byte[] plainInfoBytes,
                                   byte[] plainAvatarBytes, boolean updateAvatar) {
        profileStore.adminUpdateProfile(CardConstants.ADMIN_RECOVERY_SECRET, newCardIdBytes, plainInfoBytes, plainAvatarBytes, updateAvatar);
    }

    public void adminUpdateProfile(byte[] adminSecret, byte[] newCardIdBytes, byte[] plainInfoBytes,
                                   byte[] plainAvatarBytes, boolean updateAvatar) {
        profileStore.adminUpdateProfile(adminSecret, newCardIdBytes, plainInfoBytes, plainAvatarBytes, updateAvatar);
    }

    public void adminRecoverPinAndPuk(byte[] adminSecret, byte[] newPin, byte[] newPuk) {
        authManager.adminRecoverPinAndPuk(adminSecret, newPin, newPuk);
    }

    public int adminTopUp(byte[] adminSecret, int amountVnd, int timestampSec) {
        return walletLedger.adminTopUp(adminSecret, amountVnd, timestampSec);
    }
}
