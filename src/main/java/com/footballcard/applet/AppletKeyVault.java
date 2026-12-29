package com.footballcard.applet;

import javacard.framework.ISOException;
import javacard.framework.Util;
import javacard.security.AESKey;
import javacard.security.KeyBuilder;
import javacard.security.MessageDigest;
import javacard.security.RandomData;
import javacardx.crypto.Cipher;

/**
 * Cum 1 (Applet): Quan ly Master Key (AES-128), KDF Iterated SHA-256 (1.000 vong),
 * boc khoa 3 khe (PIN Slot, PUK Slot, Admin Slot) va bo ma hoa AES-128-CBC.
 *
 * Master Key KHONG bao gio luu dang ro trong EEPROM; chi giai ma nap vao RAM tam
 * (sessionMasterKey — TYPE_AES_TRANSIENT_RESET) sau khi xac thuc PIN thanh cong.
 */
final class AppletKeyVault {

    static final short AES_BLOCK_SIZE = 16;
    static final short KDF_ITERATIONS = 1000;
    static final short SALT_LEN       = 16;
    static final short WRAPPED_MK_LEN = 32; // 16B MK + 16B KCV
    static final short KEY_SLOT_SIZE  = (short) (SALT_LEN + AES_BLOCK_SIZE + WRAPPED_MK_LEN); // 64 bytes

    private static final byte[] KDF_DOMAIN_TAG = new byte[] { 'F', 'B', 'C', '-', 'K', 'D', 'F', '-', 'V', '1' };
    private static final byte[] MK_KCV_TAG     = new byte[] { 'F', 'B', 'C', '-', 'M', 'K', '-', 'K', 'C', 'V' };

    private final RandomData secureRandom;
    private final MessageDigest sha256;
    private final AESKey sessionMasterKey; // Transient RAM key (tu xoa khi reset/rut the/khoa the)
    private final AESKey tempKekKey;       // Transient RAM key dung tam khi wrap/unwrap/admin
    private final byte[] kdfDigestBuf;     // 32B scratch buffer cho SHA-256 KDF
    private final Cipher aesCipher;

    // Khe 1: Master Key boc bang KEK dan xuat tu PIN
    final byte[] pinSalt;
    final byte[] pinWrapIv;
    final byte[] wrappedMkByPin;

    // Khe 2: Master Key boc bang KEK dan xuat tu PUK (khoi phuc khi quen PIN)
    final byte[] pukSalt;
    final byte[] pukWrapIv;
    final byte[] wrappedMkByPuk;

    // Khe 3: Master Key boc bang KEK dan xuat tu Admin Recovery Secret
    final byte[] adminSalt;
    final byte[] adminWrapIv;
    final byte[] wrappedMkByAdmin;

    // IV ma hoa du lieu ca nhan & anh dai dien
    final byte[] aesIv;

    AppletKeyVault(byte[] initPin, short initPinLen, byte[] initPuk, short initPukLen) {
        secureRandom = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);
        sha256 = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);
        sessionMasterKey = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES_TRANSIENT_RESET, KeyBuilder.LENGTH_AES_128, false);
        tempKekKey = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES_TRANSIENT_RESET, KeyBuilder.LENGTH_AES_128, false);
        kdfDigestBuf = new byte[32];
        aesCipher = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_CBC_NOPAD, false);

        pinSalt = new byte[SALT_LEN];
        pinWrapIv = new byte[AES_BLOCK_SIZE];
        wrappedMkByPin = new byte[WRAPPED_MK_LEN];

        pukSalt = new byte[SALT_LEN];
        pukWrapIv = new byte[AES_BLOCK_SIZE];
        wrappedMkByPuk = new byte[WRAPPED_MK_LEN];

        adminSalt = new byte[SALT_LEN];
        adminWrapIv = new byte[AES_BLOCK_SIZE];
        wrappedMkByAdmin = new byte[WRAPPED_MK_LEN];

        aesIv = new byte[AES_BLOCK_SIZE];
        secureRandom.generateData(aesIv, (short) 0, AES_BLOCK_SIZE);

        // Sinh Master Key (AES-128) ngau nhien va boc vao 3 khe khoa -> xoa ngay ban ro
        byte[] rawMasterKey = new byte[AES_BLOCK_SIZE];
        secureRandom.generateData(rawMasterKey, (short) 0, AES_BLOCK_SIZE);
        wrapMasterKeyIntoAllSlots(rawMasterKey, initPin, (short) 0, initPinLen, initPuk, (short) 0, initPukLen);
        Util.arrayFillNonAtomic(rawMasterKey, (short) 0, AES_BLOCK_SIZE, (byte) 0);
        sessionMasterKey.clearKey();
    }

    // ===== TRANG THAI MASTER KEY TRONG RAM =====

    boolean isSessionMasterKeyLoaded() {
        return sessionMasterKey.isInitialized();
    }

    void clearSessionKey() {
        sessionMasterKey.clearKey();
    }

    void copySessionMasterKey(byte[] outMk16) {
        sessionMasterKey.getKey(outMk16, (short) 0);
    }

    // ===== MO / BOC KHE KHOA =====

    void openSessionWithPin(byte[] pinBuf, short pinOff, short pinLen) {
        byte[] tmpMk = new byte[AES_BLOCK_SIZE];
        try {
            unwrapMasterKeyFromSlot(pinBuf, pinOff, pinLen, pinSalt, pinWrapIv, wrappedMkByPin, tmpMk);
            sessionMasterKey.setKey(tmpMk, (short) 0);
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AES_BLOCK_SIZE, (byte) 0);
        }
    }

    void wrapPinSlot(byte[] mk16, byte[] pinBuf, short pinOff, short pinLen) {
        wrapMasterKeyIntoSlot(mk16, pinBuf, pinOff, pinLen, pinSalt, pinWrapIv, wrappedMkByPin);
    }

    void unwrapPukSlot(byte[] pukBuf, short pukOff, short pukLen, byte[] outMk16) {
        unwrapMasterKeyFromSlot(pukBuf, pukOff, pukLen, pukSalt, pukWrapIv, wrappedMkByPuk, outMk16);
    }

    void wrapPukSlot(byte[] mk16, byte[] pukBuf, short pukOff, short pukLen) {
        wrapMasterKeyIntoSlot(mk16, pukBuf, pukOff, pukLen, pukSalt, pukWrapIv, wrappedMkByPuk);
    }

    void unwrapAdminSlot(byte[] adminSecret, byte[] outMk16) {
        if (adminSecret == null || adminSecret.length == 0) {
            ISOException.throwIt(CardConstants.SW_KEY_UNWRAP_FAILED);
        }
        unwrapMasterKeyFromSlot(adminSecret, (short) 0, (short) adminSecret.length,
                adminSalt, adminWrapIv, wrappedMkByAdmin, outMk16);
    }

    void wrapMasterKeyIntoAllSlots(
            byte[] mk16, byte[] curPin, short curPinOff, short curPinLen,
            byte[] curPuk, short curPukOff, short curPukLen) {
        wrapMasterKeyIntoSlot(mk16, curPin, curPinOff, curPinLen, pinSalt, pinWrapIv, wrappedMkByPin);
        wrapMasterKeyIntoSlot(mk16, curPuk, curPukOff, curPukLen, pukSalt, pukWrapIv, wrappedMkByPuk);
        wrapMasterKeyIntoSlot(
                mk16,
                CardConstants.ADMIN_RECOVERY_SECRET, (short) 0, (short) CardConstants.ADMIN_RECOVERY_SECRET.length,
                adminSalt, adminWrapIv, wrappedMkByAdmin);
    }

    // ===== MA HOA / GIAI MA DU LIEU BANG SESSION KEY HOAC TEMP ADMIN KEY =====

    short encryptWithSessionKey(byte[] plainBuf, short plainOff, short paddedLen, byte[] cipherOut, short outOff) {
        aesCipher.init(sessionMasterKey, Cipher.MODE_ENCRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
        return aesCipher.doFinal(plainBuf, plainOff, paddedLen, cipherOut, outOff);
    }

    short decryptWithSessionKey(byte[] cipherIn, short inOff, short cipherLen, byte[] plainOut, short outOff) {
        aesCipher.init(sessionMasterKey, Cipher.MODE_DECRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
        return aesCipher.doFinal(cipherIn, inOff, cipherLen, plainOut, outOff);
    }

    short encryptWithRawKey(byte[] rawMk16, byte[] plainBuf, short plainOff, short paddedLen, byte[] cipherOut, short outOff) {
        try {
            tempKekKey.setKey(rawMk16, (short) 0);
            aesCipher.init(tempKekKey, Cipher.MODE_ENCRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
            return aesCipher.doFinal(plainBuf, plainOff, paddedLen, cipherOut, outOff);
        } finally {
            tempKekKey.clearKey();
        }
    }

    short decryptWithRawKey(byte[] rawMk16, byte[] cipherIn, short inOff, short cipherLen, byte[] plainOut, short outOff) {
        try {
            tempKekKey.setKey(rawMk16, (short) 0);
            aesCipher.init(tempKekKey, Cipher.MODE_DECRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
            return aesCipher.doFinal(cipherIn, inOff, cipherLen, plainOut, outOff);
        } finally {
            tempKekKey.clearKey();
        }
    }

    // ===== KDF ITERATED SHA-256 & KCV 16B =====

    private void deriveKek(byte[] secret, short secretOff, short secretLen, byte[] salt16, byte[] outKek16) {
        // Vong 0: H0 = SHA-256(secret || salt || domainTag)
        sha256.reset();
        sha256.update(secret, secretOff, secretLen);
        sha256.update(salt16, (short) 0, SALT_LEN);
        sha256.doFinal(KDF_DOMAIN_TAG, (short) 0, (short) KDF_DOMAIN_TAG.length, kdfDigestBuf, (short) 0);

        // Vong 1..N-1: Hi = SHA-256(H_{i-1} || secret || salt)
        for (short i = 1; i < KDF_ITERATIONS; i++) {
            sha256.reset();
            sha256.update(kdfDigestBuf, (short) 0, (short) 32);
            sha256.update(secret, secretOff, secretLen);
            sha256.doFinal(salt16, (short) 0, SALT_LEN, kdfDigestBuf, (short) 0);
        }

        Util.arrayCopyNonAtomic(kdfDigestBuf, (short) 0, outKek16, (short) 0, AES_BLOCK_SIZE);
        Util.arrayFillNonAtomic(kdfDigestBuf, (short) 0, (short) 32, (byte) 0);
    }

    private void computeMasterKeyKcv(byte[] mk16, short mkOff, byte[] outKcv16, short outOff) {
        sha256.reset();
        sha256.update(mk16, mkOff, AES_BLOCK_SIZE);
        sha256.doFinal(MK_KCV_TAG, (short) 0, (short) MK_KCV_TAG.length, kdfDigestBuf, (short) 0);
        Util.arrayCopyNonAtomic(kdfDigestBuf, (short) 0, outKcv16, outOff, AES_BLOCK_SIZE);
        Util.arrayFillNonAtomic(kdfDigestBuf, (short) 0, (short) 32, (byte) 0);
    }

    private void wrapMasterKeyIntoSlot(
            byte[] mk16, byte[] secret, short secretOff, short secretLen,
            byte[] slotSalt16, byte[] slotWrapIv16, byte[] slotWrappedOut32) {
        secureRandom.generateData(slotSalt16, (short) 0, SALT_LEN);
        secureRandom.generateData(slotWrapIv16, (short) 0, AES_BLOCK_SIZE);

        byte[] kek16 = new byte[AES_BLOCK_SIZE];
        byte[] plain32 = new byte[WRAPPED_MK_LEN];
        try {
            deriveKek(secret, secretOff, secretLen, slotSalt16, kek16);
            tempKekKey.setKey(kek16, (short) 0);
            Util.arrayCopyNonAtomic(mk16, (short) 0, plain32, (short) 0, AES_BLOCK_SIZE);
            computeMasterKeyKcv(mk16, (short) 0, plain32, AES_BLOCK_SIZE);
            aesCipher.init(tempKekKey, Cipher.MODE_ENCRYPT, slotWrapIv16, (short) 0, AES_BLOCK_SIZE);
            aesCipher.doFinal(plain32, (short) 0, WRAPPED_MK_LEN, slotWrappedOut32, (short) 0);
        } finally {
            Util.arrayFillNonAtomic(kek16, (short) 0, AES_BLOCK_SIZE, (byte) 0);
            Util.arrayFillNonAtomic(plain32, (short) 0, WRAPPED_MK_LEN, (byte) 0);
            tempKekKey.clearKey();
        }
    }

    private void unwrapMasterKeyFromSlot(
            byte[] secret, short secretOff, short secretLen,
            byte[] slotSalt16, byte[] slotWrapIv16, byte[] slotWrappedIn32, byte[] outMk16) {
        byte[] kek16 = new byte[AES_BLOCK_SIZE];
        byte[] plain32 = new byte[WRAPPED_MK_LEN];
        byte[] expectedKcv = new byte[AES_BLOCK_SIZE];
        try {
            deriveKek(secret, secretOff, secretLen, slotSalt16, kek16);
            tempKekKey.setKey(kek16, (short) 0);
            aesCipher.init(tempKekKey, Cipher.MODE_DECRYPT, slotWrapIv16, (short) 0, AES_BLOCK_SIZE);
            aesCipher.doFinal(slotWrappedIn32, (short) 0, WRAPPED_MK_LEN, plain32, (short) 0);
            computeMasterKeyKcv(plain32, (short) 0, expectedKcv, (short) 0);
            if (Util.arrayCompare(plain32, AES_BLOCK_SIZE, expectedKcv, (short) 0, AES_BLOCK_SIZE) != 0) {
                Util.arrayFillNonAtomic(outMk16, (short) 0, AES_BLOCK_SIZE, (byte) 0);
                ISOException.throwIt(CardConstants.SW_KEY_UNWRAP_FAILED);
            }
            Util.arrayCopyNonAtomic(plain32, (short) 0, outMk16, (short) 0, AES_BLOCK_SIZE);
        } finally {
            Util.arrayFillNonAtomic(kek16, (short) 0, AES_BLOCK_SIZE, (byte) 0);
            Util.arrayFillNonAtomic(plain32, (short) 0, WRAPPED_MK_LEN, (byte) 0);
            Util.arrayFillNonAtomic(expectedKcv, (short) 0, AES_BLOCK_SIZE, (byte) 0);
            tempKekKey.clearKey();
        }
    }
}
