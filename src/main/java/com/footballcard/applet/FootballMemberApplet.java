package com.footballcard.applet;

import javacard.framework.APDU;
import javacard.framework.Applet;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.OwnerPIN;
import javacard.framework.Util;
import javacard.security.AESKey;
import javacard.security.KeyBuilder;
import javacard.security.KeyPair;
import javacard.security.MessageDigest;
import javacard.security.RSAPrivateKey;
import javacard.security.RSAPublicKey;
import javacard.security.RandomData;
import javacard.security.Signature;
import javacardx.crypto.Cipher;

/**
 * Java Card Applet cho The Thanh Vien San Bong (chay tren jCardSim).
 *
 * Chuc nang chinh:
 * 1. Xac thuc PIN (toi da 3 lan sai -> tu dong khoa the), doi PIN, mo khoa bang PUK, khoa khan cap.
 * 2. Luu & ma hoa thong tin ca nhan bang AES-128-CBC (khoa sinh ngau nhien ngay tren the).
 * 3. Nap tien, thanh toan tien san/dich vu, tu dong tich diem theo hang thanh vien, doi qua.
 * 4. Luu lich su 5 giao dich gan nhat ngay trong bo nho EEPROM (Ring Buffer).
 * 5. Sinh cap khoa RSA-1024 tren the va ky so giao dich/challenge chong gia mao the.
 */
public class FootballMemberApplet extends Applet {

    // ===== BO NHO EEPROM =====
    private static final short MAX_CARD_ID_LEN     = 32;
    private static final short MAX_INFO_PLAIN_LEN  = 208; // < 224 (boi so 16 cho AES)
    private static final short MAX_INFO_CIPHER_LEN = 224;
    private static final short AES_BLOCK_SIZE      = 16;

    // Cau hinh KDF (Iterated SHA-256) & Boc khoa 3 khe (Key Wrapping: 16B MK + 16B KCV)
    private static final short KDF_ITERATIONS      = 1000;
    private static final short SALT_LEN            = 16;
    private static final short WRAPPED_MK_LEN      = 32;
    private static final short KEY_SLOT_SIZE       = (short) (SALT_LEN + AES_BLOCK_SIZE + WRAPPED_MK_LEN); // 64 bytes
    private static final byte[] KDF_DOMAIN_TAG     = new byte[] { 'F', 'B', 'C', '-', 'K', 'D', 'F', '-', 'V', '1' };
    private static final byte[] MK_KCV_TAG         = new byte[] { 'F', 'B', 'C', '-', 'M', 'K', '-', 'K', 'C', 'V' };

    // Ring buffer luu 5 giao dich gan nhat (moi record = 13 bytes: 1B type + 4B amount + 4B pointsDelta + 4B timestampSec)
    private static final byte MAX_TX_HISTORY = 5;
    private static final short TX_RECORD_SIZE = 13;

    private final OwnerPIN pin;
    private final OwnerPIN puk;
    private final byte[] pinValue;
    private byte pinLen;
    private final byte[] pukValue;
    private byte pukLen;
    private boolean cardLocked;
    private byte firstLoginFlags;

    // Card ID cong khai (de POS tra cuu booking & trang thai the tren Firebase)
    private final byte[] cardId;
    private short cardIdLen;

    // Phan cap khoa Master Key (AES-128 ngau nhien) & 3 Khe boc khoa trong EEPROM
    // Master Key KHONG bao gio luu dang ro trong EEPROM; chi giai ma nap vao RAM sau khi xac thuc PIN
    private final RandomData secureRandom;
    private final MessageDigest sha256;
    private final AESKey sessionMasterKey; // Transient RAM key (tu xoa khi reset/rut the/khoa the)
    private final AESKey tempKekKey;       // Transient RAM key dung tam khi wrap/unwrap/admin
    private final byte[] kdfDigestBuf;     // 32B scratch buffer cho SHA-256 KDF

    // Khe 1: Master Key duoc boc bang KEK dan xuat tu ma PIN
    private final byte[] pinSalt;
    private final byte[] pinWrapIv;
    private final byte[] wrappedMkByPin;

    // Khe 2: Master Key duoc boc bang KEK dan xuat tu ma PUK (khoi phuc khi quen PIN)
    private final byte[] pukSalt;
    private final byte[] pukWrapIv;
    private final byte[] wrappedMkByPuk;

    // Khe 3: Master Key duoc boc bang KEK dan xuat tu Admin Recovery Secret
    private final byte[] adminSalt;
    private final byte[] adminWrapIv;
    private final byte[] wrappedMkByAdmin;

    // Thong tin ca nhan duoc ma hoa AES-128-CBC bang Master Key
    private final byte[] aesIv;
    private final Cipher aesCipher;
    private final byte[] encryptedPersonalInfo;
    private short encryptedInfoLen;
    private short plainInfoLen;

    // Anh dai dien chu the (nen JPEG <= 6KB, ma hoa AES-128-CBC trong EEPROM)
    private final byte[] encryptedAvatar;
    private final byte[] avatarWorkBuffer;
    private short encryptedAvatarLen;
    private short plainAvatarLen;
    private short stagingAvatarLen;

    // Tai chinh & tich diem
    private int balance;        // VND
    private int loyaltyPoints;  // Diem tich luy
    private int totalSpent;     // Tong chi tieu -> tinh hang thanh vien

    // Lich su giao dich tren the
    private final byte[] txHistoryBuffer;
    private byte txCount;
    private byte txHeadIndex;

    // Cap khoa RSA-1024 ky so chong gia mao
    private final KeyPair rsaKeyPair;
    private final RSAPublicKey rsaPublicKey;
    private final RSAPrivateKey rsaPrivateKey;
    private final Signature rsaSignature;

    private FootballMemberApplet() {
        // 1. Khoi tao PIN & PUK
        pin = new OwnerPIN(CardConstants.PIN_TRY_LIMIT, CardConstants.PIN_MAX_SIZE);
        pinValue = new byte[CardConstants.PIN_MAX_SIZE];
        pinLen = (byte) CardConstants.DEFAULT_PIN.length;
        Util.arrayCopyNonAtomic(CardConstants.DEFAULT_PIN, (short) 0, pinValue, (short) 0, pinLen);
        pin.update(pinValue, (short) 0, pinLen);

        puk = new OwnerPIN(CardConstants.PUK_TRY_LIMIT, CardConstants.PUK_MAX_SIZE);
        pukValue = new byte[CardConstants.PUK_MAX_SIZE];
        pukLen = (byte) CardConstants.DEFAULT_PUK.length;
        Util.arrayCopyNonAtomic(CardConstants.DEFAULT_PUK, (short) 0, pukValue, (short) 0, pukLen);
        puk.update(pukValue, (short) 0, pukLen);

        cardLocked = false;
        firstLoginFlags = (byte) (CardConstants.FLAG_MUST_CHANGE_PIN | CardConstants.FLAG_MUST_CHANGE_PUK);

        // 2. Khoi tao Card ID
        cardId = new byte[MAX_CARD_ID_LEN];
        cardIdLen = 0;

        // 3. Sinh Master Key (AES-128) ngau nhien va boc vao 3 khe khoa (PIN, PUK, Admin) — KHONG luu MK dang ro
        secureRandom = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);
        sha256 = MessageDigest.getInstance(MessageDigest.ALG_SHA_256, false);
        sessionMasterKey = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES_TRANSIENT_RESET, KeyBuilder.LENGTH_AES_128, false);
        tempKekKey = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES_TRANSIENT_RESET, KeyBuilder.LENGTH_AES_128, false);
        kdfDigestBuf = new byte[32];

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
        aesCipher = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_CBC_NOPAD, false);

        byte[] rawMasterKey = new byte[AES_BLOCK_SIZE];
        secureRandom.generateData(rawMasterKey, (short) 0, AES_BLOCK_SIZE);
        wrapMasterKeyIntoAllSlots(rawMasterKey, pinValue, (short) 0, pinLen, pukValue, (short) 0, pukLen);
        Util.arrayFillNonAtomic(rawMasterKey, (short) 0, AES_BLOCK_SIZE, (byte) 0); // Xoa MK ban ro khoi bo nho
        sessionMasterKey.clearKey();

        encryptedPersonalInfo = new byte[MAX_INFO_CIPHER_LEN];
        encryptedInfoLen = 0;
        plainInfoLen = 0;

        encryptedAvatar = new byte[CardConstants.MAX_AVATAR_CIPHER_LEN];
        avatarWorkBuffer = new byte[CardConstants.MAX_AVATAR_CIPHER_LEN];
        encryptedAvatarLen = 0;
        plainAvatarLen = 0;
        stagingAvatarLen = 0;

        // 4. Tai chinh & Lich su
        balance = 0;
        loyaltyPoints = 0;
        totalSpent = 0;
        txHistoryBuffer = new byte[(short) (MAX_TX_HISTORY * TX_RECORD_SIZE)];
        txCount = 0;
        txHeadIndex = 0;

        // 5. Sinh cap khoa RSA-1024 tren the
        rsaKeyPair = new KeyPair(KeyPair.ALG_RSA, KeyBuilder.LENGTH_RSA_1024);
        rsaKeyPair.genKeyPair();
        rsaPublicKey = (RSAPublicKey) rsaKeyPair.getPublic();
        rsaPrivateKey = (RSAPrivateKey) rsaKeyPair.getPrivate();
        rsaSignature = Signature.getInstance(Signature.ALG_RSA_SHA_PKCS1, false);

        register();
    }

    public static void install(byte[] bArray, short bOffset, byte bLength) {
        new FootballMemberApplet();
    }

    @Override
    public void deselect() {
        pin.reset();
        sessionMasterKey.clearKey();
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
            // --- Xac thuc & Bao mat ---
            case CardConstants.INS_VERIFY_PIN:
                verifyPin(apdu);
                break;
            case CardConstants.INS_CHANGE_PIN:
                changePin(apdu);
                break;
            case CardConstants.INS_UNBLOCK_PIN:
                unblockPin(apdu);
                break;
            case CardConstants.INS_LOCK_CARD:
                lockCard();
                break;
            case CardConstants.INS_CHANGE_PUK:
                changePuk(apdu);
                break;

            // --- Thong tin ca nhan (AES) ---
            case CardConstants.INS_SET_CARD_ID:
                setCardId(apdu);
                break;
            case CardConstants.INS_GET_CARD_ID:
                getCardId(apdu);
                break;
            case CardConstants.INS_SET_PERSONAL_INFO:
                setPersonalInfo(apdu);
                break;
            case CardConstants.INS_GET_PERSONAL_INFO:
                getPersonalInfo(apdu);
                break;
            case CardConstants.INS_GET_ENCRYPTED_DUMP:
                getEncryptedDump(apdu);
                break;
            case CardConstants.INS_SET_AVATAR_CHUNK:
                setAvatarChunk(apdu);
                break;
            case CardConstants.INS_GET_AVATAR_CHUNK:
                getAvatarChunk(apdu);
                break;

            // --- Tai chinh, Tich diem & Doi qua ---
            case CardConstants.INS_TOP_UP:
                topUp(apdu);
                break;
            case CardConstants.INS_PAY:
                pay(apdu);
                break;
            case CardConstants.INS_REDEEM_REWARD:
                redeemReward(apdu);
                break;
            case CardConstants.INS_GET_SUMMARY:
                getSummary(apdu);
                break;
            case CardConstants.INS_GET_TX_HISTORY:
                getTxHistory(apdu);
                break;

            // --- Chu ky so RSA ---
            case CardConstants.INS_GET_PUBLIC_KEY:
                getPublicKey(apdu);
                break;
            case CardConstants.INS_SIGN_CHALLENGE:
                signChallenge(apdu);
                break;

            default:
                ISOException.throwIt(ISO7816.SW_INS_NOT_SUPPORTED);
        }
    }

    // =========================================================================
    // 1. XAC THUC PIN / PUK & KHOA THE
    // =========================================================================

    private void checkNotLocked() {
        if (cardLocked || pin.getTriesRemaining() == 0) {
            cardLocked = true;
            ISOException.throwIt(CardConstants.SW_CARD_LOCKED);
        }
    }

    private void checkPinValidated() {
        checkNotLocked();
        if (!pin.isValidated() || !sessionMasterKey.isInitialized()) {
            ISOException.throwIt(CardConstants.SW_PIN_VERIFICATION_REQUIRED);
        }
    }

    private void verifyPin(APDU apdu) {
        checkNotLocked();
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (len < 4 || len > CardConstants.PIN_MAX_SIZE) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (!pin.check(buf, ISO7816.OFFSET_CDATA, (byte) len)) {
            sessionMasterKey.clearKey();
            byte tries = pin.getTriesRemaining();
            if (tries == 0) {
                cardLocked = true;
                ISOException.throwIt(CardConstants.SW_CARD_LOCKED);
            }
            // Tra ve 0x63C<tries> theo chuan ISO 7816-4
            ISOException.throwIt((short) (0x63C0 | (tries & 0x0F)));
        }
        // PIN dung -> dan xuat KEK_PIN qua KDF va mo khoa Master Key tu Khe 1 nap vao RAM tam
        byte[] tmpMk = new byte[AES_BLOCK_SIZE];
        try {
            unwrapMasterKeyFromSlot(buf, ISO7816.OFFSET_CDATA, len, pinSalt, pinWrapIv, wrappedMkByPin, tmpMk);
            sessionMasterKey.setKey(tmpMk, (short) 0);
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AES_BLOCK_SIZE, (byte) 0);
        }
    }

    private void changePin(APDU apdu) {
        checkPinValidated();
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (len < 4 || len > CardConstants.PIN_MAX_SIZE) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        // Lay Master Key dang mo trong RAM de boc lai Khe 1 bang KEK_PIN moi (khong can ma hoa lai du lieu)
        byte[] tmpMk = new byte[AES_BLOCK_SIZE];
        try {
            sessionMasterKey.getKey(tmpMk, (short) 0);
            pin.update(buf, ISO7816.OFFSET_CDATA, (byte) len);
            Util.arrayFillNonAtomic(pinValue, (short) 0, CardConstants.PIN_MAX_SIZE, (byte) 0);
            Util.arrayCopyNonAtomic(buf, ISO7816.OFFSET_CDATA, pinValue, (short) 0, len);
            pinLen = (byte) len;
            wrapMasterKeyIntoSlot(tmpMk, buf, ISO7816.OFFSET_CDATA, len, pinSalt, pinWrapIv, wrappedMkByPin);
            pin.resetAndUnblock();
            sessionMasterKey.clearKey();
            firstLoginFlags = (byte) (firstLoginFlags & ~CardConstants.FLAG_MUST_CHANGE_PIN);
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AES_BLOCK_SIZE, (byte) 0);
        }
    }

    /**
     * Data format: [1 byte pukLen][pukBytes...][1 byte newPinLen][newPinBytes...]
     * Khi quen PIN: dung PUK -> KDF -> giai ma Khe 2 lay lai Master Key goc -> boc lai Khe 1 bang PIN moi!
     */
    private void unblockPin(APDU apdu) {
        if (puk.getTriesRemaining() == 0) {
            ISOException.throwIt(CardConstants.SW_PUK_LOCKED);
        }
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (len < 6) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short offset = ISO7816.OFFSET_CDATA;
        byte inputPukLen = buf[offset++];
        if (inputPukLen <= 0 || inputPukLen > CardConstants.PUK_MAX_SIZE || (short) (1 + inputPukLen + 1) > len) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        short pukOffset = offset;
        if (!puk.check(buf, pukOffset, inputPukLen)) {
            if (puk.getTriesRemaining() == 0) {
                ISOException.throwIt(CardConstants.SW_PUK_LOCKED);
            }
            ISOException.throwIt(CardConstants.SW_WRONG_PUK);
        }
        offset += inputPukLen;
        byte newPinLen = buf[offset++];
        if (newPinLen < 4 || newPinLen > CardConstants.PIN_MAX_SIZE || (short) (offset - ISO7816.OFFSET_CDATA + newPinLen) != len) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        short newPinOffset = offset;

        // Mo Khe 2 bang KEK_PUK lay lai Master Key goc, sau do boc lai Khe 1 bang KEK_PIN moi
        byte[] tmpMk = new byte[AES_BLOCK_SIZE];
        try {
            unwrapMasterKeyFromSlot(buf, pukOffset, inputPukLen, pukSalt, pukWrapIv, wrappedMkByPuk, tmpMk);
            pin.update(buf, newPinOffset, newPinLen);
            Util.arrayFillNonAtomic(pinValue, (short) 0, CardConstants.PIN_MAX_SIZE, (byte) 0);
            Util.arrayCopyNonAtomic(buf, newPinOffset, pinValue, (short) 0, newPinLen);
            pinLen = newPinLen;
            wrapMasterKeyIntoSlot(tmpMk, buf, newPinOffset, newPinLen, pinSalt, pinWrapIv, wrappedMkByPin);
            pin.resetAndUnblock();
            sessionMasterKey.clearKey();
            cardLocked = false;
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AES_BLOCK_SIZE, (byte) 0);
        }
    }

    /**
     * Data format: [1 byte oldPukLen][oldPukBytes...][1 byte newPukLen][newPukBytes...]
     * Giai ma Khe 2 bang PUK cu lay tam Master Key -> boc lai Khe 2 bang KEK_PUK moi.
     */
    private void changePuk(APDU apdu) {
        if (puk.getTriesRemaining() == 0) {
            ISOException.throwIt(CardConstants.SW_PUK_LOCKED);
        }
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (len < 10) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        short offset = ISO7816.OFFSET_CDATA;
        byte oldPukLen = buf[offset++];
        if (oldPukLen <= 0 || oldPukLen > CardConstants.PUK_MAX_SIZE || (short) (1 + oldPukLen + 1) > len) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        short oldPukOffset = offset;
        if (!puk.check(buf, oldPukOffset, oldPukLen)) {
            if (puk.getTriesRemaining() == 0) {
                ISOException.throwIt(CardConstants.SW_PUK_LOCKED);
            }
            ISOException.throwIt(CardConstants.SW_WRONG_PUK);
        }
        offset += oldPukLen;
        byte newPukLen = buf[offset++];
        if (newPukLen < 4 || newPukLen > CardConstants.PUK_MAX_SIZE || (short) (offset - ISO7816.OFFSET_CDATA + newPukLen) != len) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        short newPukOffset = offset;

        byte[] tmpMk = new byte[AES_BLOCK_SIZE];
        try {
            unwrapMasterKeyFromSlot(buf, oldPukOffset, oldPukLen, pukSalt, pukWrapIv, wrappedMkByPuk, tmpMk);
            puk.update(buf, newPukOffset, newPukLen);
            Util.arrayFillNonAtomic(pukValue, (short) 0, CardConstants.PUK_MAX_SIZE, (byte) 0);
            Util.arrayCopyNonAtomic(buf, newPukOffset, pukValue, (short) 0, newPukLen);
            pukLen = newPukLen;
            wrapMasterKeyIntoSlot(tmpMk, buf, newPukOffset, newPukLen, pukSalt, pukWrapIv, wrappedMkByPuk);
            puk.resetAndUnblock();
            firstLoginFlags = (byte) (firstLoginFlags & ~CardConstants.FLAG_MUST_CHANGE_PUK);
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AES_BLOCK_SIZE, (byte) 0);
        }
    }

    private void lockCard() {
        cardLocked = true;
        pin.reset();
        sessionMasterKey.clearKey();
    }

    // =========================================================================
    // KDF (ITERATED SHA-256) & KEY WRAPPING 3 KHE CHO MASTER KEY
    // =========================================================================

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

    private void wrapMasterKeyIntoAllSlots(
            byte[] mk16, byte[] curPin, short curPinOff, short curPinLen,
            byte[] curPuk, short curPukOff, short curPukLen) {
        wrapMasterKeyIntoSlot(mk16, curPin, curPinOff, curPinLen, pinSalt, pinWrapIv, wrappedMkByPin);
        wrapMasterKeyIntoSlot(mk16, curPuk, curPukOff, curPukLen, pukSalt, pukWrapIv, wrappedMkByPuk);
        wrapMasterKeyIntoSlot(
                mk16,
                CardConstants.ADMIN_RECOVERY_SECRET, (short) 0, (short) CardConstants.ADMIN_RECOVERY_SECRET.length,
                adminSalt, adminWrapIv, wrappedMkByAdmin);
    }

    // =========================================================================
    // 2. CARD ID & THONG TIN CA NHAN MA HOA AES-128-CBC
    // =========================================================================

    private void setCardId(APDU apdu) {
        checkPinValidated();
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (len <= 0 || len > MAX_CARD_ID_LEN) {
            ISOException.throwIt(CardConstants.SW_DATA_TOO_LARGE);
        }
        Util.arrayCopyNonAtomic(buf, ISO7816.OFFSET_CDATA, cardId, (short) 0, len);
        cardIdLen = len;
    }

    private void getCardId(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        Util.arrayCopyNonAtomic(cardId, (short) 0, buf, (short) 0, cardIdLen);
        apdu.setOutgoingAndSend((short) 0, cardIdLen);
    }

    private void setPersonalInfo(APDU apdu) {
        checkPinValidated();
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (len <= 0 || len > MAX_INFO_PLAIN_LEN) {
            ISOException.throwIt(CardConstants.SW_DATA_TOO_LARGE);
        }

        // Pad thanh boi so 16 bytes (zero padding, luu plainInfoLen rieng)
        short paddedLen = (short) (((len + AES_BLOCK_SIZE - 1) / AES_BLOCK_SIZE) * AES_BLOCK_SIZE);
        byte[] padded = new byte[paddedLen];
        Util.arrayCopyNonAtomic(buf, ISO7816.OFFSET_CDATA, padded, (short) 0, len);

        aesCipher.init(sessionMasterKey, Cipher.MODE_ENCRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
        encryptedInfoLen = aesCipher.doFinal(padded, (short) 0, paddedLen, encryptedPersonalInfo, (short) 0);
        plainInfoLen = len;

        // Xoa plaintext tam trong RAM
        Util.arrayFillNonAtomic(padded, (short) 0, paddedLen, (byte) 0);
    }

    private void getPersonalInfo(APDU apdu) {
        checkPinValidated();
        if (encryptedInfoLen == 0) {
            apdu.setOutgoingAndSend((short) 0, (short) 0);
            return;
        }
        byte[] buf = apdu.getBuffer();
        aesCipher.init(sessionMasterKey, Cipher.MODE_DECRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
        aesCipher.doFinal(encryptedPersonalInfo, (short) 0, encryptedInfoLen, buf, (short) 0);
        apdu.setOutgoingAndSend((short) 0, plainInfoLen);
    }

    private void getEncryptedDump(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        Util.arrayCopyNonAtomic(encryptedPersonalInfo, (short) 0, buf, (short) 0, encryptedInfoLen);
        apdu.setOutgoingAndSend((short) 0, encryptedInfoLen);
    }

    /**
     * Ghi anh dai dien chu the theo tung goi nho (P1 = chunkIndex, P2 = 0x01 neu la goi cuoi).
     * Neu chunkIndex == 0 && len == 0 && P2 == 0x01 -> xoa anh hien tai.
     * Khi nhan xong goi cuoi -> tu dong ma hoa AES-128-CBC luu vao EEPROM va xoa buffer tam.
     */
    private void setAvatarChunk(APDU apdu) {
        checkPinValidated();
        byte[] buf = apdu.getBuffer();
        short chunkIdx = (short) (buf[ISO7816.OFFSET_P1] & 0xFF);
        byte flags = buf[ISO7816.OFFSET_P2];
        short len = apdu.setIncomingAndReceive();

        if (chunkIdx == 0) {
            stagingAvatarLen = 0;
            Util.arrayFillNonAtomic(avatarWorkBuffer, (short) 0, (short) avatarWorkBuffer.length, (byte) 0);
            if (len == 0 && flags == 0x01) {
                encryptedAvatarLen = 0;
                plainAvatarLen = 0;
                Util.arrayFillNonAtomic(encryptedAvatar, (short) 0, (short) encryptedAvatar.length, (byte) 0);
                return;
            }
        }

        if (len < 0 || (short) (stagingAvatarLen + len) > CardConstants.MAX_AVATAR_PLAIN_LEN) {
            stagingAvatarLen = 0;
            Util.arrayFillNonAtomic(avatarWorkBuffer, (short) 0, (short) avatarWorkBuffer.length, (byte) 0);
            ISOException.throwIt(CardConstants.SW_DATA_TOO_LARGE);
        }

        if (len > 0) {
            Util.arrayCopyNonAtomic(buf, ISO7816.OFFSET_CDATA, avatarWorkBuffer, stagingAvatarLen, len);
            stagingAvatarLen += len;
        }

        if (flags == 0x01) {
            if (stagingAvatarLen == 0) {
                encryptedAvatarLen = 0;
                plainAvatarLen = 0;
                Util.arrayFillNonAtomic(encryptedAvatar, (short) 0, (short) encryptedAvatar.length, (byte) 0);
                return;
            }
            short paddedLen = (short) (((stagingAvatarLen + AES_BLOCK_SIZE - 1) / AES_BLOCK_SIZE) * AES_BLOCK_SIZE);
            if (paddedLen > stagingAvatarLen) {
                Util.arrayFillNonAtomic(avatarWorkBuffer, stagingAvatarLen, (short) (paddedLen - stagingAvatarLen), (byte) 0);
            }
            aesCipher.init(sessionMasterKey, Cipher.MODE_ENCRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
            encryptedAvatarLen = aesCipher.doFinal(avatarWorkBuffer, (short) 0, paddedLen, encryptedAvatar, (short) 0);
            plainAvatarLen = stagingAvatarLen;
            stagingAvatarLen = 0;
            Util.arrayFillNonAtomic(avatarWorkBuffer, (short) 0, paddedLen, (byte) 0);
        }
    }

    /**
     * Doc tung goi anh dai dien chu the (bat buoc da xac thuc PIN, P1 = chunkIndex).
     */
    private void getAvatarChunk(APDU apdu) {
        checkPinValidated();
        if (encryptedAvatarLen == 0 || plainAvatarLen == 0) {
            apdu.setOutgoingAndSend((short) 0, (short) 0);
            return;
        }
        byte[] buf = apdu.getBuffer();
        short chunkIdx = (short) (buf[ISO7816.OFFSET_P1] & 0xFF);
        short offset = (short) (chunkIdx * CardConstants.AVATAR_CHUNK_SIZE);
        if (offset < 0 || offset >= plainAvatarLen) {
            apdu.setOutgoingAndSend((short) 0, (short) 0);
            return;
        }

        aesCipher.init(sessionMasterKey, Cipher.MODE_DECRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
        aesCipher.doFinal(encryptedAvatar, (short) 0, encryptedAvatarLen, avatarWorkBuffer, (short) 0);

        short remain = (short) (plainAvatarLen - offset);
        short sendLen = remain > CardConstants.AVATAR_CHUNK_SIZE ? CardConstants.AVATAR_CHUNK_SIZE : remain;
        Util.arrayCopyNonAtomic(avatarWorkBuffer, offset, buf, (short) 0, sendLen);
        Util.arrayFillNonAtomic(avatarWorkBuffer, (short) 0, encryptedAvatarLen, (byte) 0);
        apdu.setOutgoingAndSend((short) 0, sendLen);
    }

    // =========================================================================
    // 3. NAP TIEN, THANH TOAN, TICH DIEM, DOI QUA & LICH SU TREN THE
    // =========================================================================

    /**
     * Data: [4B amount VND][4B timestampSec]
     */
    private void topUp(APDU apdu) {
        checkPinValidated();
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (len != 8) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        int amount = getInt(buf, ISO7816.OFFSET_CDATA);
        int timestamp = getInt(buf, (short) (ISO7816.OFFSET_CDATA + 4));
        if (amount <= 0) {
            ISOException.throwIt(CardConstants.SW_INVALID_AMOUNT);
        }
        balance += amount;
        appendTxHistory(CardConstants.TX_TOP_UP, amount, 0, timestamp);
    }

    /**
     * P1 = txType (TX_PAY_BOOKING hoac TX_PAY_SERVICE)
     * Data: [4B amount VND][4B timestampSec]
     * Response: [4B earnedPoints][4B newBalance]
     */
    private void pay(APDU apdu) {
        checkPinValidated();
        byte[] buf = apdu.getBuffer();
        byte txType = buf[ISO7816.OFFSET_P1];
        if (txType != CardConstants.TX_PAY_BOOKING && txType != CardConstants.TX_PAY_SERVICE) {
            txType = CardConstants.TX_PAY_SERVICE;
        }
        short len = apdu.setIncomingAndReceive();
        if (len != 8) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        int amount = getInt(buf, ISO7816.OFFSET_CDATA);
        int timestamp = getInt(buf, (short) (ISO7816.OFFSET_CDATA + 4));
        if (amount <= 0) {
            ISOException.throwIt(CardConstants.SW_INVALID_AMOUNT);
        }
        if (balance < amount) {
            ISOException.throwIt(CardConstants.SW_INSUFFICIENT_BALANCE);
        }

        balance -= amount;
        totalSpent += amount;

        // Tinh diem tich luy: 1 diem / 10.000 VND, nhan he so theo hang thanh vien
        int basePoints = amount / 10000;
        byte tier = computeTier();
        int earnedPoints;
        if (tier == CardConstants.TIER_VIP) {
            earnedPoints = basePoints * 2;
        } else if (tier == CardConstants.TIER_GOLD) {
            earnedPoints = (basePoints * 3) / 2;
        } else if (tier == CardConstants.TIER_SILVER) {
            earnedPoints = (basePoints * 6) / 5;
        } else {
            earnedPoints = basePoints;
        }
        loyaltyPoints += earnedPoints;

        appendTxHistory(txType, amount, earnedPoints, timestamp);

        // Tra ve earnedPoints + newBalance
        setInt(buf, (short) 0, earnedPoints);
        setInt(buf, (short) 4, balance);
        apdu.setOutgoingAndSend((short) 0, (short) 8);
    }

    /**
     * Data: [4B pointsCost][4B timestampSec]
     * Response: [4B remainingPoints]
     */
    private void redeemReward(APDU apdu) {
        checkPinValidated();
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (len != 8) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        int pointsCost = getInt(buf, ISO7816.OFFSET_CDATA);
        int timestamp = getInt(buf, (short) (ISO7816.OFFSET_CDATA + 4));
        if (pointsCost <= 0) {
            ISOException.throwIt(CardConstants.SW_INVALID_AMOUNT);
        }
        if (loyaltyPoints < pointsCost) {
            ISOException.throwIt(CardConstants.SW_INSUFFICIENT_POINTS);
        }

        loyaltyPoints -= pointsCost;
        appendTxHistory(CardConstants.TX_REDEEM_GIFT, 0, -pointsCost, timestamp);

        setInt(buf, (short) 0, loyaltyPoints);
        apdu.setOutgoingAndSend((short) 0, (short) 4);
    }

    /**
     * Response (17 bytes):
     * [0..3]  balance (int)
     * [4..7]  loyaltyPoints (int)
     * [8..11] totalSpent (int)
     * [12]    tier (0..3)
     * [13]    cardLocked (0 or 1)
     * [14]    pinTriesRemaining
     * [15]    pukTriesRemaining
     * [16]    firstLoginFlags (bit 0 = mustChangePin, bit 1 = mustChangePuk)
     */
    private void getSummary(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        setInt(buf, (short) 0, balance);
        setInt(buf, (short) 4, loyaltyPoints);
        setInt(buf, (short) 8, totalSpent);
        buf[12] = computeTier();
        buf[13] = (byte) (cardLocked ? 1 : 0);
        buf[14] = pin.getTriesRemaining();
        buf[15] = puk.getTriesRemaining();
        buf[16] = firstLoginFlags;
        apdu.setOutgoingAndSend((short) 0, (short) 17);
    }

    private void getTxHistory(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        buf[0] = txCount;
        short outOffset = 1;
        // Tra ve theo thu tu moi nhat -> cu nhat
        for (byte i = 0; i < txCount; i++) {
            short idx = (short) ((txHeadIndex - 1 - i + MAX_TX_HISTORY) % MAX_TX_HISTORY);
            short srcOffset = (short) (idx * TX_RECORD_SIZE);
            Util.arrayCopyNonAtomic(txHistoryBuffer, srcOffset, buf, outOffset, TX_RECORD_SIZE);
            outOffset += TX_RECORD_SIZE;
        }
        apdu.setOutgoingAndSend((short) 0, outOffset);
    }

    private void appendTxHistory(byte type, int amount, int pointsDelta, int timestamp) {
        short dst = (short) (txHeadIndex * TX_RECORD_SIZE);
        txHistoryBuffer[dst] = type;
        setInt(txHistoryBuffer, (short) (dst + 1), amount);
        setInt(txHistoryBuffer, (short) (dst + 5), pointsDelta);
        setInt(txHistoryBuffer, (short) (dst + 9), timestamp);

        txHeadIndex = (byte) ((txHeadIndex + 1) % MAX_TX_HISTORY);
        if (txCount < MAX_TX_HISTORY) {
            txCount++;
        }
    }

    private byte computeTier() {
        if (totalSpent >= 10_000_000) {
            return CardConstants.TIER_VIP;
        } else if (totalSpent >= 5_000_000) {
            return CardConstants.TIER_GOLD;
        } else if (totalSpent >= 2_000_000) {
            return CardConstants.TIER_SILVER;
        }
        return CardConstants.TIER_BRONZE;
    }

    // =========================================================================
    // 4. CHU KY SO RSA CHONG GIA MAO THE
    // =========================================================================

    private void getPublicKey(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        byte p1 = buf[ISO7816.OFFSET_P1];
        short len;
        if (p1 == 0x00) {
            len = rsaPublicKey.getModulus(buf, (short) 0);
        } else if (p1 == 0x01) {
            len = rsaPublicKey.getExponent(buf, (short) 0);
        } else {
            ISOException.throwIt(ISO7816.SW_INCORRECT_P1P2);
            return;
        }
        apdu.setOutgoingAndSend((short) 0, len);
    }

    private void signChallenge(APDU apdu) {
        checkNotLocked();
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (len <= 0 || len > 128) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        byte[] challenge = new byte[len];
        Util.arrayCopyNonAtomic(buf, ISO7816.OFFSET_CDATA, challenge, (short) 0, len);

        rsaSignature.init(rsaPrivateKey, Signature.MODE_SIGN);
        short sigLen = rsaSignature.sign(challenge, (short) 0, len, buf, (short) 0);
        apdu.setOutgoingAndSend((short) 0, sigLen);
    }

    // =========================================================================
    // 5. SNAPSHOT / RESTORE EEPROM AO (CHI DUNG CHO JCARDSIM LUU RA FILE)
    // =========================================================================

    private static final byte SNAPSHOT_MAGIC_0 = (byte) 'F';
    private static final byte SNAPSHOT_MAGIC_1 = (byte) 'B';
    private static final byte SNAPSHOT_MAGIC_2 = (byte) 'C';
    private static final byte SNAPSHOT_VER_1   = (byte) '1';
    private static final byte SNAPSHOT_VER_2   = (byte) '2';
    private static final byte SNAPSHOT_VER_3   = (byte) '3';
    private static final byte SNAPSHOT_VER_4   = (byte) '4';

    /**
     * Xuat toan bo trang thai EEPROM cua the ao theo dinh dang FBC4:
     * KHONG bao gio luu Master Key (MK) dang ro! Chi luu 3 khe boc khoa (PIN Slot, PUK Slot, Admin Slot),
     * IV ma hoa du lieu, ban ma ca nhan & anh dai dien, tai chinh, lich su giao dich, cap khoa RSA va co kich hoat.
     */
    public byte[] exportEepromSnapshot() {
        byte[] rsaMod = new byte[128];
        short rsaModLen = rsaPublicKey.getModulus(rsaMod, (short) 0);
        byte[] rsaPubExp = new byte[16];
        short rsaPubExpLen = rsaPublicKey.getExponent(rsaPubExp, (short) 0);
        byte[] rsaPrivExp = new byte[128];
        short rsaPrivExpLen = rsaPrivateKey.getExponent(rsaPrivExp, (short) 0);

        short totalLen = (short) (
                4                           // magic (FBC4)
                + 1 + pinLen + 1            // pinLen + pinValue + pinTries
                + 1 + pukLen + 1            // pukLen + pukValue + pukTries
                + 1                         // cardLocked
                + 2 + cardIdLen             // cardIdLen + cardId
                + KEY_SLOT_SIZE             // Khe 1: pinSalt(16) + pinWrapIv(16) + wrappedMkByPin(32)
                + KEY_SLOT_SIZE             // Khe 2: pukSalt(16) + pukWrapIv(16) + wrappedMkByPuk(32)
                + KEY_SLOT_SIZE             // Khe 3: adminSalt(16) + adminWrapIv(16) + wrappedMkByAdmin(32)
                + AES_BLOCK_SIZE            // aesIv (IV du lieu)
                + 2 + 2 + encryptedInfoLen  // plainInfoLen + encryptedInfoLen + encryptedPersonalInfo
                + 4 + 4 + 4                 // balance + loyaltyPoints + totalSpent
                + 1 + 1 + txHistoryBuffer.length
                + 2 + rsaModLen
                + 2 + rsaPubExpLen
                + 2 + rsaPrivExpLen
                + 2 + 2 + encryptedAvatarLen // plainAvatarLen + encryptedAvatarLen + encryptedAvatar
                + 1                         // firstLoginFlags
        );

        byte[] out = new byte[totalLen];
        short pos = 0;

        out[pos++] = SNAPSHOT_MAGIC_0;
        out[pos++] = SNAPSHOT_MAGIC_1;
        out[pos++] = SNAPSHOT_MAGIC_2;
        out[pos++] = SNAPSHOT_VER_4;

        out[pos++] = pinLen;
        Util.arrayCopyNonAtomic(pinValue, (short) 0, out, pos, pinLen);
        pos += pinLen;
        out[pos++] = pin.getTriesRemaining();

        out[pos++] = pukLen;
        Util.arrayCopyNonAtomic(pukValue, (short) 0, out, pos, pukLen);
        pos += pukLen;
        out[pos++] = puk.getTriesRemaining();

        out[pos++] = (byte) (cardLocked ? 1 : 0);

        Util.setShort(out, pos, cardIdLen);
        pos += 2;
        Util.arrayCopyNonAtomic(cardId, (short) 0, out, pos, cardIdLen);
        pos += cardIdLen;

        // 5. Ghi 3 khe boc Master Key (tuyet doi KHONG ghi MK ban ro!) + IV du lieu
        pos = writeSlot(out, pos, pinSalt, pinWrapIv, wrappedMkByPin);
        pos = writeSlot(out, pos, pukSalt, pukWrapIv, wrappedMkByPuk);
        pos = writeSlot(out, pos, adminSalt, adminWrapIv, wrappedMkByAdmin);
        Util.arrayCopyNonAtomic(aesIv, (short) 0, out, pos, AES_BLOCK_SIZE);
        pos += AES_BLOCK_SIZE;

        Util.setShort(out, pos, plainInfoLen);
        pos += 2;
        Util.setShort(out, pos, encryptedInfoLen);
        pos += 2;
        Util.arrayCopyNonAtomic(encryptedPersonalInfo, (short) 0, out, pos, encryptedInfoLen);
        pos += encryptedInfoLen;

        setInt(out, pos, balance);
        pos += 4;
        setInt(out, pos, loyaltyPoints);
        pos += 4;
        setInt(out, pos, totalSpent);
        pos += 4;

        out[pos++] = txCount;
        out[pos++] = txHeadIndex;
        Util.arrayCopyNonAtomic(txHistoryBuffer, (short) 0, out, pos, (short) txHistoryBuffer.length);
        pos += (short) txHistoryBuffer.length;

        Util.setShort(out, pos, rsaModLen);
        pos += 2;
        Util.arrayCopyNonAtomic(rsaMod, (short) 0, out, pos, rsaModLen);
        pos += rsaModLen;

        Util.setShort(out, pos, rsaPubExpLen);
        pos += 2;
        Util.arrayCopyNonAtomic(rsaPubExp, (short) 0, out, pos, rsaPubExpLen);
        pos += rsaPubExpLen;

        Util.setShort(out, pos, rsaPrivExpLen);
        pos += 2;
        Util.arrayCopyNonAtomic(rsaPrivExp, (short) 0, out, pos, rsaPrivExpLen);
        pos += rsaPrivExpLen;

        // 9. Anh dai dien da ma hoa AES
        Util.setShort(out, pos, plainAvatarLen);
        pos += 2;
        Util.setShort(out, pos, encryptedAvatarLen);
        pos += 2;
        if (encryptedAvatarLen > 0) {
            Util.arrayCopyNonAtomic(encryptedAvatar, (short) 0, out, pos, encryptedAvatarLen);
            pos += encryptedAvatarLen;
        }

        // 10. Co bat buoc doi PIN/PUK lan dau
        out[pos++] = firstLoginFlags;

        // Xoa key tam trong RAM
        Util.arrayFillNonAtomic(rsaPrivExp, (short) 0, (short) rsaPrivExp.length, (byte) 0);
        return out;
    }

    private static short writeSlot(byte[] out, short pos, byte[] salt16, byte[] iv16, byte[] wrapped32) {
        Util.arrayCopyNonAtomic(salt16, (short) 0, out, pos, SALT_LEN);
        pos += SALT_LEN;
        Util.arrayCopyNonAtomic(iv16, (short) 0, out, pos, AES_BLOCK_SIZE);
        pos += AES_BLOCK_SIZE;
        Util.arrayCopyNonAtomic(wrapped32, (short) 0, out, pos, WRAPPED_MK_LEN);
        pos += WRAPPED_MK_LEN;
        return pos;
    }

    private static short readSlot(byte[] in, short pos, byte[] salt16, byte[] iv16, byte[] wrapped32) {
        Util.arrayCopyNonAtomic(in, pos, salt16, (short) 0, SALT_LEN);
        pos += SALT_LEN;
        Util.arrayCopyNonAtomic(in, pos, iv16, (short) 0, AES_BLOCK_SIZE);
        pos += AES_BLOCK_SIZE;
        Util.arrayCopyNonAtomic(in, pos, wrapped32, (short) 0, WRAPPED_MK_LEN);
        pos += WRAPPED_MK_LEN;
        return pos;
    }

    /**
     * Khoi phuc toan bo trang thai EEPROM tu mang byte da luu (ho tro FBC1, FBC2, FBC3 cu va FBC4 3-Slot moi).
     * The cu (FBC1/2/3) duoc tu dong nang cap boc Master Key vao 3 khe khi nap; luon xoa sessionMasterKey trong RAM.
     */
    public void importEepromSnapshot(byte[] data) {
        if (data == null || data.length < 32
                || data[0] != SNAPSHOT_MAGIC_0
                || data[1] != SNAPSHOT_MAGIC_1
                || data[2] != SNAPSHOT_MAGIC_2
                || (data[3] != SNAPSHOT_VER_1 && data[3] != SNAPSHOT_VER_2
                    && data[3] != SNAPSHOT_VER_3 && data[3] != SNAPSHOT_VER_4)) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        sessionMasterKey.clearKey();
        byte version = data[3];

        short pos = 4;

        // 1. PIN
        byte savedPinLen = data[pos++];
        if (savedPinLen < 4 || savedPinLen > CardConstants.PIN_MAX_SIZE) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        Util.arrayFillNonAtomic(pinValue, (short) 0, CardConstants.PIN_MAX_SIZE, (byte) 0);
        Util.arrayCopyNonAtomic(data, pos, pinValue, (short) 0, savedPinLen);
        pinLen = savedPinLen;
        pos += savedPinLen;
        byte savedPinTries = data[pos++];

        pin.update(pinValue, (short) 0, pinLen);
        pin.resetAndUnblock();
        byte[] wrongPin = new byte[CardConstants.PIN_MAX_SIZE];
        wrongPin[0] = (byte) (pinValue[0] ^ 0xFF);
        while (pin.getTriesRemaining() > savedPinTries && pin.getTriesRemaining() > 0) {
            pin.check(wrongPin, (short) 0, pinLen);
        }
        pin.reset();

        // 2. PUK
        byte savedPukLen = data[pos++];
        if (savedPukLen < 4 || savedPukLen > CardConstants.PUK_MAX_SIZE) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        Util.arrayFillNonAtomic(pukValue, (short) 0, CardConstants.PUK_MAX_SIZE, (byte) 0);
        Util.arrayCopyNonAtomic(data, pos, pukValue, (short) 0, savedPukLen);
        pukLen = savedPukLen;
        pos += savedPukLen;
        byte savedPukTries = data[pos++];

        puk.update(pukValue, (short) 0, pukLen);
        puk.resetAndUnblock();
        byte[] wrongPuk = new byte[CardConstants.PUK_MAX_SIZE];
        wrongPuk[0] = (byte) (pukValue[0] ^ 0xFF);
        while (puk.getTriesRemaining() > savedPukTries && puk.getTriesRemaining() > 0) {
            puk.check(wrongPuk, (short) 0, pukLen);
        }
        puk.reset();

        // 3. Trang thai khoa the
        cardLocked = data[pos++] != 0;

        // 4. Card ID
        short savedCardIdLen = Util.getShort(data, pos);
        pos += 2;
        if (savedCardIdLen < 0 || savedCardIdLen > MAX_CARD_ID_LEN) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        Util.arrayFillNonAtomic(cardId, (short) 0, MAX_CARD_ID_LEN, (byte) 0);
        Util.arrayCopyNonAtomic(data, pos, cardId, (short) 0, savedCardIdLen);
        cardIdLen = savedCardIdLen;
        pos += savedCardIdLen;

        // 5. Khe boc Master Key (FBC4) hoac tu dong nang cap tu khoa AES cu (FBC1/2/3) + IV du lieu
        if (version == SNAPSHOT_VER_4) {
            pos = readSlot(data, pos, pinSalt, pinWrapIv, wrappedMkByPin);
            pos = readSlot(data, pos, pukSalt, pukWrapIv, wrappedMkByPuk);
            pos = readSlot(data, pos, adminSalt, adminWrapIv, wrappedMkByAdmin);
        } else {
            byte[] legacyRawMk = new byte[AES_BLOCK_SIZE];
            Util.arrayCopyNonAtomic(data, pos, legacyRawMk, (short) 0, AES_BLOCK_SIZE);
            pos += AES_BLOCK_SIZE;
            wrapMasterKeyIntoAllSlots(legacyRawMk, pinValue, (short) 0, pinLen, pukValue, (short) 0, pukLen);
            Util.arrayFillNonAtomic(legacyRawMk, (short) 0, AES_BLOCK_SIZE, (byte) 0);
        }
        Util.arrayCopyNonAtomic(data, pos, aesIv, (short) 0, AES_BLOCK_SIZE);
        pos += AES_BLOCK_SIZE;

        plainInfoLen = Util.getShort(data, pos);
        pos += 2;
        short savedEncLen = Util.getShort(data, pos);
        pos += 2;
        if (savedEncLen < 0 || savedEncLen > MAX_INFO_CIPHER_LEN) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        Util.arrayFillNonAtomic(encryptedPersonalInfo, (short) 0, MAX_INFO_CIPHER_LEN, (byte) 0);
        Util.arrayCopyNonAtomic(data, pos, encryptedPersonalInfo, (short) 0, savedEncLen);
        encryptedInfoLen = savedEncLen;
        pos += savedEncLen;

        // 6. Tai chinh & Tich diem
        balance = getInt(data, pos);
        pos += 4;
        loyaltyPoints = getInt(data, pos);
        pos += 4;
        totalSpent = getInt(data, pos);
        pos += 4;

        // 7. Lich su giao dich
        txCount = data[pos++];
        txHeadIndex = data[pos++];
        Util.arrayCopyNonAtomic(data, pos, txHistoryBuffer, (short) 0, (short) txHistoryBuffer.length);
        pos += (short) txHistoryBuffer.length;

        // 8. Cap khoa RSA-1024
        short rsaModLen = Util.getShort(data, pos);
        pos += 2;
        rsaPublicKey.setModulus(data, pos, rsaModLen);
        rsaPrivateKey.setModulus(data, pos, rsaModLen);
        pos += rsaModLen;

        short rsaPubExpLen = Util.getShort(data, pos);
        pos += 2;
        rsaPublicKey.setExponent(data, pos, rsaPubExpLen);
        pos += rsaPubExpLen;

        short rsaPrivExpLen = Util.getShort(data, pos);
        pos += 2;
        rsaPrivateKey.setExponent(data, pos, rsaPrivExpLen);
        pos += rsaPrivExpLen;

        // 9. Anh dai dien da ma hoa (co o FBC2, FBC3 va FBC4)
        Util.arrayFillNonAtomic(encryptedAvatar, (short) 0, (short) encryptedAvatar.length, (byte) 0);
        encryptedAvatarLen = 0;
        plainAvatarLen = 0;
        stagingAvatarLen = 0;
        if ((version == SNAPSHOT_VER_2 || version == SNAPSHOT_VER_3 || version == SNAPSHOT_VER_4)
                && (short) (pos + 4) <= data.length) {
            plainAvatarLen = Util.getShort(data, pos);
            pos += 2;
            short savedAvEncLen = Util.getShort(data, pos);
            pos += 2;
            if (savedAvEncLen < 0 || savedAvEncLen > CardConstants.MAX_AVATAR_CIPHER_LEN
                    || (short) (pos + savedAvEncLen) > data.length) {
                ISOException.throwIt(ISO7816.SW_DATA_INVALID);
            }
            if (savedAvEncLen > 0) {
                Util.arrayCopyNonAtomic(data, pos, encryptedAvatar, (short) 0, savedAvEncLen);
                encryptedAvatarLen = savedAvEncLen;
                pos += savedAvEncLen;
            }
        }

        // 10. Co bat buoc doi PIN/PUK lan dau (FBC3/FBC4; the cu FBC1/FBC2 mac dinh = 0)
        if ((version == SNAPSHOT_VER_3 || version == SNAPSHOT_VER_4) && pos < data.length) {
            firstLoginFlags = data[pos++];
        } else {
            firstLoginFlags = 0;
        }
    }

    /**
     * Dat co bat buoc doi PIN/PUK lan dau (dung boi tang cap the Admin jCardSim).
     */
    public void setFirstLoginFlags(byte flags) {
        this.firstLoginFlags = flags;
    }

    /**
     * Huy trang thai da xac thuc PIN & xoa Master Key tam trong RAM.
     */
    public void resetPinValidation() {
        pin.reset();
        sessionMasterKey.clearKey();
    }

    /**
     * Kiem tra Master Key co dang duoc giai ma nam trong RAM (sau khi xac thuc PIN) hay khong.
     */
    public boolean isSessionMasterKeyLoaded() {
        return sessionMasterKey.isInitialized();
    }

    /**
     * Chuyen so du, diem tich luy va tong chi tieu sang the cap lai (chi dung boi tang Admin jCardSim).
     */
    public void seedFinancialState(int initialBalance, int initialPoints, int initialTotalSpent) {
        this.balance = initialBalance < 0 ? 0 : initialBalance;
        this.loyaltyPoints = initialPoints < 0 ? 0 : initialPoints;
        this.totalSpent = initialTotalSpent < 0 ? 0 : initialTotalSpent;
    }

    /**
     * Tang Quan tri Admin (jCardSim): Mo Khe 3 bang Admin Recovery Secret de giai ma thong tin ca nhan
     * (khong luu MK dang ro va khong lam thay doi trang thai phien PIN).
     */
    public byte[] adminDecryptPersonalInfo() {
        return adminDecryptPersonalInfo(CardConstants.ADMIN_RECOVERY_SECRET);
    }

    public byte[] adminDecryptPersonalInfo(byte[] adminSecret) {
        if (encryptedInfoLen <= 0 || plainInfoLen <= 0) {
            return new byte[0];
        }
        if (adminSecret == null || adminSecret.length == 0) {
            ISOException.throwIt(CardConstants.SW_KEY_UNWRAP_FAILED);
        }
        byte[] tmpMk = new byte[AES_BLOCK_SIZE];
        byte[] decrypted = new byte[encryptedInfoLen];
        try {
            unwrapMasterKeyFromSlot(adminSecret, (short) 0, (short) adminSecret.length,
                    adminSalt, adminWrapIv, wrappedMkByAdmin, tmpMk);
            tempKekKey.setKey(tmpMk, (short) 0);
            aesCipher.init(tempKekKey, Cipher.MODE_DECRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
            aesCipher.doFinal(encryptedPersonalInfo, (short) 0, encryptedInfoLen, decrypted, (short) 0);
            byte[] out = new byte[plainInfoLen];
            Util.arrayCopyNonAtomic(decrypted, (short) 0, out, (short) 0, plainInfoLen);
            return out;
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AES_BLOCK_SIZE, (byte) 0);
            Util.arrayFillNonAtomic(decrypted, (short) 0, (short) decrypted.length, (byte) 0);
            tempKekKey.clearKey();
        }
    }

    /**
     * Tang Quan tri Admin (jCardSim): Mo Khe 3 bang Admin Recovery Secret de giai ma anh dai dien.
     */
    public byte[] adminDecryptAvatar() {
        return adminDecryptAvatar(CardConstants.ADMIN_RECOVERY_SECRET);
    }

    public byte[] adminDecryptAvatar(byte[] adminSecret) {
        if (encryptedAvatarLen <= 0 || plainAvatarLen <= 0) {
            return new byte[0];
        }
        if (adminSecret == null || adminSecret.length == 0) {
            ISOException.throwIt(CardConstants.SW_KEY_UNWRAP_FAILED);
        }
        byte[] tmpMk = new byte[AES_BLOCK_SIZE];
        byte[] decrypted = new byte[encryptedAvatarLen];
        try {
            unwrapMasterKeyFromSlot(adminSecret, (short) 0, (short) adminSecret.length,
                    adminSalt, adminWrapIv, wrappedMkByAdmin, tmpMk);
            tempKekKey.setKey(tmpMk, (short) 0);
            aesCipher.init(tempKekKey, Cipher.MODE_DECRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
            aesCipher.doFinal(encryptedAvatar, (short) 0, encryptedAvatarLen, decrypted, (short) 0);
            byte[] out = new byte[plainAvatarLen];
            Util.arrayCopyNonAtomic(decrypted, (short) 0, out, (short) 0, plainAvatarLen);
            return out;
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AES_BLOCK_SIZE, (byte) 0);
            Util.arrayFillNonAtomic(decrypted, (short) 0, (short) decrypted.length, (byte) 0);
            tempKekKey.clearKey();
        }
    }

    /**
     * Tang Quan tri Admin (jCardSim): Mo Khe 3 bang Admin Recovery Secret de cap nhat ho so & anh ma hoa bang Master Key,
     * giu nguyen PIN, PUK, so du, diem, lich su giao dich va cap khoa RSA.
     */
    public void adminUpdateProfile(byte[] newCardIdBytes, byte[] plainInfoBytes,
                                   byte[] plainAvatarBytes, boolean updateAvatar) {
        adminUpdateProfile(CardConstants.ADMIN_RECOVERY_SECRET, newCardIdBytes, plainInfoBytes, plainAvatarBytes, updateAvatar);
    }

    public void adminUpdateProfile(byte[] adminSecret, byte[] newCardIdBytes, byte[] plainInfoBytes,
                                   byte[] plainAvatarBytes, boolean updateAvatar) {
        if (adminSecret == null || adminSecret.length == 0) {
            ISOException.throwIt(CardConstants.SW_KEY_UNWRAP_FAILED);
        }
        if (newCardIdBytes != null && newCardIdBytes.length > 0) {
            if (newCardIdBytes.length > MAX_CARD_ID_LEN) {
                ISOException.throwIt(CardConstants.SW_DATA_TOO_LARGE);
            }
            Util.arrayFillNonAtomic(cardId, (short) 0, MAX_CARD_ID_LEN, (byte) 0);
            Util.arrayCopyNonAtomic(newCardIdBytes, (short) 0, cardId, (short) 0, (short) newCardIdBytes.length);
            cardIdLen = (short) newCardIdBytes.length;
        }

        byte[] tmpMk = new byte[AES_BLOCK_SIZE];
        try {
            unwrapMasterKeyFromSlot(adminSecret, (short) 0, (short) adminSecret.length,
                    adminSalt, adminWrapIv, wrappedMkByAdmin, tmpMk);
            tempKekKey.setKey(tmpMk, (short) 0);

            if (plainInfoBytes != null && plainInfoBytes.length > 0) {
                if (plainInfoBytes.length > MAX_INFO_PLAIN_LEN) {
                    ISOException.throwIt(CardConstants.SW_DATA_TOO_LARGE);
                }
                short len = (short) plainInfoBytes.length;
                short paddedLen = (short) (((len + AES_BLOCK_SIZE - 1) / AES_BLOCK_SIZE) * AES_BLOCK_SIZE);
                byte[] padded = new byte[paddedLen];
                try {
                    Util.arrayCopyNonAtomic(plainInfoBytes, (short) 0, padded, (short) 0, len);
                    aesCipher.init(tempKekKey, Cipher.MODE_ENCRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
                    encryptedInfoLen = aesCipher.doFinal(padded, (short) 0, paddedLen, encryptedPersonalInfo, (short) 0);
                    plainInfoLen = len;
                } finally {
                    Util.arrayFillNonAtomic(padded, (short) 0, paddedLen, (byte) 0);
                }
            }
            if (updateAvatar) {
                Util.arrayFillNonAtomic(encryptedAvatar, (short) 0, (short) encryptedAvatar.length, (byte) 0);
                if (plainAvatarBytes == null || plainAvatarBytes.length == 0) {
                    encryptedAvatarLen = 0;
                    plainAvatarLen = 0;
                } else {
                    if (plainAvatarBytes.length > CardConstants.MAX_AVATAR_PLAIN_LEN) {
                        ISOException.throwIt(CardConstants.SW_DATA_TOO_LARGE);
                    }
                    short len = (short) plainAvatarBytes.length;
                    short paddedLen = (short) (((len + AES_BLOCK_SIZE - 1) / AES_BLOCK_SIZE) * AES_BLOCK_SIZE);
                    byte[] padded = new byte[paddedLen];
                    try {
                        Util.arrayCopyNonAtomic(plainAvatarBytes, (short) 0, padded, (short) 0, len);
                        aesCipher.init(tempKekKey, Cipher.MODE_ENCRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
                        encryptedAvatarLen = aesCipher.doFinal(padded, (short) 0, paddedLen, encryptedAvatar, (short) 0);
                        plainAvatarLen = len;
                    } finally {
                        Util.arrayFillNonAtomic(padded, (short) 0, paddedLen, (byte) 0);
                    }
                }
            }
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AES_BLOCK_SIZE, (byte) 0);
            tempKekKey.clearKey();
        }
    }

    /**
     * Khoi phuc khan cap bang Khe 3 (Admin Recovery Key) khi chu the quen CA PIN LAN PUK:
     * Mo Khe 3 lay lai Master Key goc -> dat lai PIN & PUK moi -> boc lai Khe 1 & Khe 2 -> giu nguyen toan bo du lieu!
     */
    public void adminRecoverPinAndPuk(byte[] adminSecret, byte[] newPin, byte[] newPuk) {
        if (adminSecret == null || adminSecret.length == 0) {
            ISOException.throwIt(CardConstants.SW_KEY_UNWRAP_FAILED);
        }
        if (newPin == null || newPin.length < 4 || newPin.length > CardConstants.PIN_MAX_SIZE
                || newPuk == null || newPuk.length < 4 || newPuk.length > CardConstants.PUK_MAX_SIZE) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        byte[] tmpMk = new byte[AES_BLOCK_SIZE];
        try {
            unwrapMasterKeyFromSlot(adminSecret, (short) 0, (short) adminSecret.length,
                    adminSalt, adminWrapIv, wrappedMkByAdmin, tmpMk);

            pin.update(newPin, (short) 0, (byte) newPin.length);
            Util.arrayFillNonAtomic(pinValue, (short) 0, CardConstants.PIN_MAX_SIZE, (byte) 0);
            Util.arrayCopyNonAtomic(newPin, (short) 0, pinValue, (short) 0, (short) newPin.length);
            pinLen = (byte) newPin.length;
            pin.resetAndUnblock();

            puk.update(newPuk, (short) 0, (byte) newPuk.length);
            Util.arrayFillNonAtomic(pukValue, (short) 0, CardConstants.PUK_MAX_SIZE, (byte) 0);
            Util.arrayCopyNonAtomic(newPuk, (short) 0, pukValue, (short) 0, (short) newPuk.length);
            pukLen = (byte) newPuk.length;
            puk.resetAndUnblock();

            wrapMasterKeyIntoSlot(tmpMk, newPin, (short) 0, (short) newPin.length, pinSalt, pinWrapIv, wrappedMkByPin);
            wrapMasterKeyIntoSlot(tmpMk, newPuk, (short) 0, (short) newPuk.length, pukSalt, pukWrapIv, wrappedMkByPuk);

            cardLocked = false;
            sessionMasterKey.clearKey();
            firstLoginFlags = (byte) (CardConstants.FLAG_MUST_CHANGE_PIN | CardConstants.FLAG_MUST_CHANGE_PUK);
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AES_BLOCK_SIZE, (byte) 0);
        }
    }

    /**
     * Tang Quan tri Admin (jCardSim): Nap tien truc tiep vao vi the cho thanh vien bang xac thuc Khe 3
     * (Admin Recovery Secret), ghi Ring Buffer TX_TOP_UP ma khong can PIN cua chu the.
     */
    public int adminTopUp(byte[] adminSecret, int amountVnd, int timestampSec) {
        if (adminSecret == null || adminSecret.length == 0) {
            ISOException.throwIt(CardConstants.SW_KEY_UNWRAP_FAILED);
        }
        checkNotLocked();
        if (amountVnd <= 0) {
            ISOException.throwIt(CardConstants.SW_INVALID_AMOUNT);
        }
        byte[] tmpMk = new byte[AES_BLOCK_SIZE];
        try {
            // Xac thuc quyen Admin bang cach mo thu Khe 3 (kiem chung KCV 16B) roi xoa ngay khoi RAM
            unwrapMasterKeyFromSlot(adminSecret, (short) 0, (short) adminSecret.length,
                    adminSalt, adminWrapIv, wrappedMkByAdmin, tmpMk);
            balance += amountVnd;
            appendTxHistory(CardConstants.TX_TOP_UP, amountVnd, 0, timestampSec);
            return balance;
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AES_BLOCK_SIZE, (byte) 0);
        }
    }

    // =========================================================================
    // HELPER DOC / GHI INT 4-BYTE BIG-ENDIAN
    // =========================================================================

    private static int getInt(byte[] buf, short off) {
        return ((buf[off] & 0xFF) << 24)
             | ((buf[(short) (off + 1)] & 0xFF) << 16)
             | ((buf[(short) (off + 2)] & 0xFF) << 8)
             | (buf[(short) (off + 3)] & 0xFF);
    }

    private static void setInt(byte[] buf, short off, int value) {
        buf[off]               = (byte) (value >>> 24);
        buf[(short) (off + 1)] = (byte) (value >>> 16);
        buf[(short) (off + 2)] = (byte) (value >>> 8);
        buf[(short) (off + 3)] = (byte) value;
    }
}
