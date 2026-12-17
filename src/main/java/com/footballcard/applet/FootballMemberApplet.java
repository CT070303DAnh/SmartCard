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
    private static final short MAX_CARD_ID_LEN    = 32;
    private static final short MAX_INFO_PLAIN_LEN = 208; // < 224 (boi so 16 cho AES)
    private static final short MAX_INFO_CIPHER_LEN = 224;
    private static final short AES_BLOCK_SIZE     = 16;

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

    // Thong tin ca nhan duoc ma hoa AES-128-CBC
    private final AESKey aesKey;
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

        // 3. Sinh khoa AES-128 & IV ngau nhien ngay tren the
        RandomData random = RandomData.getInstance(RandomData.ALG_SECURE_RANDOM);
        byte[] rawKey = new byte[AES_BLOCK_SIZE];
        random.generateData(rawKey, (short) 0, AES_BLOCK_SIZE);

        aesKey = (AESKey) KeyBuilder.buildKey(KeyBuilder.TYPE_AES, KeyBuilder.LENGTH_AES_128, false);
        aesKey.setKey(rawKey, (short) 0);
        Util.arrayFillNonAtomic(rawKey, (short) 0, AES_BLOCK_SIZE, (byte) 0); // Xoa key tam

        aesIv = new byte[AES_BLOCK_SIZE];
        random.generateData(aesIv, (short) 0, AES_BLOCK_SIZE);

        aesCipher = Cipher.getInstance(Cipher.ALG_AES_BLOCK_128_CBC_NOPAD, false);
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
        if (!pin.isValidated()) {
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
            byte tries = pin.getTriesRemaining();
            if (tries == 0) {
                cardLocked = true;
                ISOException.throwIt(CardConstants.SW_CARD_LOCKED);
            }
            // Tra ve 0x63C<tries> theo chuan ISO 7816-4
            ISOException.throwIt((short) (0x63C0 | (tries & 0x0F)));
        }
    }

    private void changePin(APDU apdu) {
        checkPinValidated();
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (len < 4 || len > CardConstants.PIN_MAX_SIZE) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        pin.update(buf, ISO7816.OFFSET_CDATA, (byte) len);
        Util.arrayFillNonAtomic(pinValue, (short) 0, CardConstants.PIN_MAX_SIZE, (byte) 0);
        Util.arrayCopyNonAtomic(buf, ISO7816.OFFSET_CDATA, pinValue, (short) 0, len);
        pinLen = (byte) len;
        pin.resetAndUnblock();
        firstLoginFlags = (byte) (firstLoginFlags & ~CardConstants.FLAG_MUST_CHANGE_PIN);
    }

    /**
     * Data format: [1 byte pukLen][pukBytes...][1 byte newPinLen][newPinBytes...]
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
        byte pukLen = buf[offset++];
        if (pukLen <= 0 || pukLen > CardConstants.PUK_MAX_SIZE || (short) (1 + pukLen + 1) > len) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        if (!puk.check(buf, offset, pukLen)) {
            if (puk.getTriesRemaining() == 0) {
                ISOException.throwIt(CardConstants.SW_PUK_LOCKED);
            }
            ISOException.throwIt(CardConstants.SW_WRONG_PUK);
        }
        offset += pukLen;
        byte newPinLen = buf[offset++];
        if (newPinLen < 4 || newPinLen > CardConstants.PIN_MAX_SIZE || (short) (offset - ISO7816.OFFSET_CDATA + newPinLen) != len) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        pin.update(buf, offset, newPinLen);
        Util.arrayFillNonAtomic(pinValue, (short) 0, CardConstants.PIN_MAX_SIZE, (byte) 0);
        Util.arrayCopyNonAtomic(buf, offset, pinValue, (short) 0, newPinLen);
        pinLen = newPinLen;
        pin.resetAndUnblock();
        cardLocked = false;
        firstLoginFlags = (byte) (CardConstants.FLAG_MUST_CHANGE_PIN | CardConstants.FLAG_MUST_CHANGE_PUK);
    }

    /**
     * Data format: [1 byte oldPukLen][oldPukBytes...][1 byte newPukLen][newPukBytes...]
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
        if (!puk.check(buf, offset, oldPukLen)) {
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
        puk.update(buf, offset, newPukLen);
        Util.arrayFillNonAtomic(pukValue, (short) 0, CardConstants.PUK_MAX_SIZE, (byte) 0);
        Util.arrayCopyNonAtomic(buf, offset, pukValue, (short) 0, newPukLen);
        pukLen = newPukLen;
        puk.resetAndUnblock();
        firstLoginFlags = (byte) (firstLoginFlags & ~CardConstants.FLAG_MUST_CHANGE_PUK);
    }

    private void lockCard() {
        cardLocked = true;
        pin.reset();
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

        aesCipher.init(aesKey, Cipher.MODE_ENCRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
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
        aesCipher.init(aesKey, Cipher.MODE_DECRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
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
            aesCipher.init(aesKey, Cipher.MODE_ENCRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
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

        aesCipher.init(aesKey, Cipher.MODE_DECRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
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

    /**
     * Xuat toan bo trang thai EEPROM cua the ao (PIN, PUK, cardId, AES key/IV/ciphertext,
     * so du, diem, tong chi tieu, lich su 5 giao dich, cap khoa RSA-1024, anh dai dien ma hoa, co kich hoat) ra mang byte.
     * Ham nay khong the goi qua APDU, chi dung boi tang luu tru jCardSim.
     */
    public byte[] exportEepromSnapshot() {
        byte[] aesRaw = new byte[AES_BLOCK_SIZE];
        aesKey.getKey(aesRaw, (short) 0);

        byte[] rsaMod = new byte[128];
        short rsaModLen = rsaPublicKey.getModulus(rsaMod, (short) 0);
        byte[] rsaPubExp = new byte[16];
        short rsaPubExpLen = rsaPublicKey.getExponent(rsaPubExp, (short) 0);
        byte[] rsaPrivExp = new byte[128];
        short rsaPrivExpLen = rsaPrivateKey.getExponent(rsaPrivExp, (short) 0);

        short totalLen = (short) (
                4                           // magic (FBC3)
                + 1 + pinLen + 1            // pinLen + pinValue + pinTries
                + 1 + pukLen + 1            // pukLen + pukValue + pukTries
                + 1                         // cardLocked
                + 2 + cardIdLen             // cardIdLen + cardId
                + AES_BLOCK_SIZE            // aesRaw
                + AES_BLOCK_SIZE            // aesIv
                + 2 + 2 + encryptedInfoLen  // plainInfoLen + encryptedInfoLen + encryptedPersonalInfo
                + 4 + 4 + 4                 // balance + loyaltyPoints + totalSpent
                + 1 + 1 + txHistoryBuffer.length
                + 2 + rsaModLen
                + 2 + rsaPubExpLen
                + 2 + rsaPrivExpLen
                + 2 + 2 + encryptedAvatarLen // plainAvatarLen + encryptedAvatarLen + encryptedAvatar
                + 1                         // firstLoginFlags (FBC3)
        );

        byte[] out = new byte[totalLen];
        short pos = 0;

        out[pos++] = SNAPSHOT_MAGIC_0;
        out[pos++] = SNAPSHOT_MAGIC_1;
        out[pos++] = SNAPSHOT_MAGIC_2;
        out[pos++] = SNAPSHOT_VER_3;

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

        Util.arrayCopyNonAtomic(aesRaw, (short) 0, out, pos, AES_BLOCK_SIZE);
        pos += AES_BLOCK_SIZE;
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

        // 10. Co bat buoc doi PIN/PUK lan dau (FBC3)
        out[pos++] = firstLoginFlags;

        // Xoa key tam trong RAM
        Util.arrayFillNonAtomic(aesRaw, (short) 0, AES_BLOCK_SIZE, (byte) 0);
        Util.arrayFillNonAtomic(rsaPrivExp, (short) 0, (short) rsaPrivExp.length, (byte) 0);
        return out;
    }

    /**
     * Khoi phuc toan bo trang thai EEPROM tu mang byte da luu (ho tro FBC1, FBC2 va FBC3).
     * Luon reset phien xac thuc PIN (yeu cau nhap PIN khi su dung).
     */
    public void importEepromSnapshot(byte[] data) {
        if (data == null || data.length < 32
                || data[0] != SNAPSHOT_MAGIC_0
                || data[1] != SNAPSHOT_MAGIC_1
                || data[2] != SNAPSHOT_MAGIC_2
                || (data[3] != SNAPSHOT_VER_1 && data[3] != SNAPSHOT_VER_2 && data[3] != SNAPSHOT_VER_3)) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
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

        // 5. AES Key, IV & Thong tin ca nhan da ma hoa
        aesKey.setKey(data, pos);
        pos += AES_BLOCK_SIZE;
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

        // 9. Anh dai dien da ma hoa (co o FBC2 va FBC3)
        Util.arrayFillNonAtomic(encryptedAvatar, (short) 0, (short) encryptedAvatar.length, (byte) 0);
        encryptedAvatarLen = 0;
        plainAvatarLen = 0;
        stagingAvatarLen = 0;
        if ((version == SNAPSHOT_VER_2 || version == SNAPSHOT_VER_3) && (short) (pos + 4) <= data.length) {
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

        // 10. Co bat buoc doi PIN/PUK lan dau (FBC3; cac the cu FBC1/FBC2 mac dinh = 0)
        if (version == SNAPSHOT_VER_3 && pos < data.length) {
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
     * Huy trang thai da xac thuc PIN hien tai (khi nguoi dung huy doi PIN/PUK lan dau).
     */
    public void resetPinValidation() {
        pin.reset();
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
     * Tang Quan tri Admin (jCardSim): Giai ma thong tin ca nhan tren EEPROM ma khong lam thay doi trang thai PIN/PUK.
     */
    public byte[] adminDecryptPersonalInfo() {
        if (encryptedInfoLen <= 0 || plainInfoLen <= 0) {
            return new byte[0];
        }
        byte[] decrypted = new byte[encryptedInfoLen];
        aesCipher.init(aesKey, Cipher.MODE_DECRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
        aesCipher.doFinal(encryptedPersonalInfo, (short) 0, encryptedInfoLen, decrypted, (short) 0);
        byte[] out = new byte[plainInfoLen];
        Util.arrayCopyNonAtomic(decrypted, (short) 0, out, (short) 0, plainInfoLen);
        Util.arrayFillNonAtomic(decrypted, (short) 0, (short) decrypted.length, (byte) 0);
        return out;
    }

    /**
     * Tang Quan tri Admin (jCardSim): Giai ma anh dai dien tren EEPROM ma khong lam thay doi trang thai PIN/PUK.
     */
    public byte[] adminDecryptAvatar() {
        if (encryptedAvatarLen <= 0 || plainAvatarLen <= 0) {
            return new byte[0];
        }
        byte[] decrypted = new byte[encryptedAvatarLen];
        aesCipher.init(aesKey, Cipher.MODE_DECRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
        aesCipher.doFinal(encryptedAvatar, (short) 0, encryptedAvatarLen, decrypted, (short) 0);
        byte[] out = new byte[plainAvatarLen];
        Util.arrayCopyNonAtomic(decrypted, (short) 0, out, (short) 0, plainAvatarLen);
        Util.arrayFillNonAtomic(decrypted, (short) 0, (short) decrypted.length, (byte) 0);
        return out;
    }

    /**
     * Tang Quan tri Admin (jCardSim): Cap nhat thong tin ca nhan (va tuy chon anh dai dien) ma hoa bang khoa AES cua chinh the,
     * giu nguyen PIN, PUK, so du, diem, lich su giao dich va cap khoa RSA.
     */
    public void adminUpdateProfile(byte[] newCardIdBytes, byte[] plainInfoBytes,
                                   byte[] plainAvatarBytes, boolean updateAvatar) {
        if (newCardIdBytes != null && newCardIdBytes.length > 0) {
            if (newCardIdBytes.length > MAX_CARD_ID_LEN) {
                ISOException.throwIt(CardConstants.SW_DATA_TOO_LARGE);
            }
            Util.arrayFillNonAtomic(cardId, (short) 0, MAX_CARD_ID_LEN, (byte) 0);
            Util.arrayCopyNonAtomic(newCardIdBytes, (short) 0, cardId, (short) 0, (short) newCardIdBytes.length);
            cardIdLen = (short) newCardIdBytes.length;
        }
        if (plainInfoBytes != null && plainInfoBytes.length > 0) {
            if (plainInfoBytes.length > MAX_INFO_PLAIN_LEN) {
                ISOException.throwIt(CardConstants.SW_DATA_TOO_LARGE);
            }
            short len = (short) plainInfoBytes.length;
            short paddedLen = (short) (((len + AES_BLOCK_SIZE - 1) / AES_BLOCK_SIZE) * AES_BLOCK_SIZE);
            byte[] padded = new byte[paddedLen];
            Util.arrayCopyNonAtomic(plainInfoBytes, (short) 0, padded, (short) 0, len);
            aesCipher.init(aesKey, Cipher.MODE_ENCRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
            encryptedInfoLen = aesCipher.doFinal(padded, (short) 0, paddedLen, encryptedPersonalInfo, (short) 0);
            plainInfoLen = len;
            Util.arrayFillNonAtomic(padded, (short) 0, paddedLen, (byte) 0);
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
                Util.arrayCopyNonAtomic(plainAvatarBytes, (short) 0, padded, (short) 0, len);
                aesCipher.init(aesKey, Cipher.MODE_ENCRYPT, aesIv, (short) 0, AES_BLOCK_SIZE);
                encryptedAvatarLen = aesCipher.doFinal(padded, (short) 0, paddedLen, encryptedAvatar, (short) 0);
                plainAvatarLen = len;
                Util.arrayFillNonAtomic(padded, (short) 0, paddedLen, (byte) 0);
            }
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
