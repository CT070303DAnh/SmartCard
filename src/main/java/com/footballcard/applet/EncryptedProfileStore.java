package com.footballcard.applet;

import javacard.framework.APDU;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.Util;

/**
 * Cum 3 (Applet): Luu tru Card ID cong khai, ho so ca nhan va anh dai dien
 * ma hoa AES-128-CBC (ho tro APDU Chunking 200B/goi & doc/sua qua Khe 3 Admin).
 */
final class EncryptedProfileStore {

    static final short MAX_CARD_ID_LEN     = 32;
    static final short MAX_INFO_PLAIN_LEN  = 208; // < 224 (boi so 16 cho AES)
    static final short MAX_INFO_CIPHER_LEN = 224;

    final byte[] cardId;
    short cardIdLen;

    final byte[] encryptedPersonalInfo;
    short encryptedInfoLen;
    short plainInfoLen;

    final byte[] encryptedAvatar;
    final byte[] avatarWorkBuffer;
    short encryptedAvatarLen;
    short plainAvatarLen;
    short stagingAvatarLen;

    private final PinAuthManager auth;
    private final AppletKeyVault keyVault;

    EncryptedProfileStore(PinAuthManager auth, AppletKeyVault keyVault) {
        this.auth = auth;
        this.keyVault = keyVault;

        cardId = new byte[MAX_CARD_ID_LEN];
        cardIdLen = 0;

        encryptedPersonalInfo = new byte[MAX_INFO_CIPHER_LEN];
        encryptedInfoLen = 0;
        plainInfoLen = 0;

        encryptedAvatar = new byte[CardConstants.MAX_AVATAR_CIPHER_LEN];
        avatarWorkBuffer = new byte[CardConstants.MAX_AVATAR_CIPHER_LEN];
        encryptedAvatarLen = 0;
        plainAvatarLen = 0;
        stagingAvatarLen = 0;
    }

    // ===== APDU HANDLERS =====

    void setCardId(APDU apdu) {
        auth.checkPinValidated();
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (len <= 0 || len > MAX_CARD_ID_LEN) {
            ISOException.throwIt(CardConstants.SW_DATA_TOO_LARGE);
        }
        Util.arrayCopyNonAtomic(buf, ISO7816.OFFSET_CDATA, cardId, (short) 0, len);
        cardIdLen = len;
    }

    void getCardId(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        Util.arrayCopyNonAtomic(cardId, (short) 0, buf, (short) 0, cardIdLen);
        apdu.setOutgoingAndSend((short) 0, cardIdLen);
    }

    void setPersonalInfo(APDU apdu) {
        auth.checkPinValidated();
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (len <= 0 || len > MAX_INFO_PLAIN_LEN) {
            ISOException.throwIt(CardConstants.SW_DATA_TOO_LARGE);
        }

        short paddedLen = padToAesBlock(len);
        byte[] padded = new byte[paddedLen];
        try {
            Util.arrayCopyNonAtomic(buf, ISO7816.OFFSET_CDATA, padded, (short) 0, len);
            encryptedInfoLen = keyVault.encryptWithSessionKey(padded, (short) 0, paddedLen, encryptedPersonalInfo, (short) 0);
            plainInfoLen = len;
        } finally {
            Util.arrayFillNonAtomic(padded, (short) 0, paddedLen, (byte) 0);
        }
    }

    void getPersonalInfo(APDU apdu) {
        auth.checkPinValidated();
        if (encryptedInfoLen == 0) {
            apdu.setOutgoingAndSend((short) 0, (short) 0);
            return;
        }
        byte[] buf = apdu.getBuffer();
        keyVault.decryptWithSessionKey(encryptedPersonalInfo, (short) 0, encryptedInfoLen, buf, (short) 0);
        apdu.setOutgoingAndSend((short) 0, plainInfoLen);
    }

    void getEncryptedDump(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        Util.arrayCopyNonAtomic(encryptedPersonalInfo, (short) 0, buf, (short) 0, encryptedInfoLen);
        apdu.setOutgoingAndSend((short) 0, encryptedInfoLen);
    }

    /**
     * Ghi anh dai dien chu the theo tung goi nho (P1 = chunkIndex, P2 = 0x01 neu la goi cuoi).
     */
    void setAvatarChunk(APDU apdu) {
        auth.checkPinValidated();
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
            short paddedLen = padToAesBlock(stagingAvatarLen);
            if (paddedLen > stagingAvatarLen) {
                Util.arrayFillNonAtomic(avatarWorkBuffer, stagingAvatarLen, (short) (paddedLen - stagingAvatarLen), (byte) 0);
            }
            encryptedAvatarLen = keyVault.encryptWithSessionKey(avatarWorkBuffer, (short) 0, paddedLen, encryptedAvatar, (short) 0);
            plainAvatarLen = stagingAvatarLen;
            stagingAvatarLen = 0;
            Util.arrayFillNonAtomic(avatarWorkBuffer, (short) 0, paddedLen, (byte) 0);
        }
    }

    /**
     * Doc tung goi anh dai dien chu the (bat buoc da xac thuc PIN, P1 = chunkIndex).
     */
    void getAvatarChunk(APDU apdu) {
        auth.checkPinValidated();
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

        keyVault.decryptWithSessionKey(encryptedAvatar, (short) 0, encryptedAvatarLen, avatarWorkBuffer, (short) 0);

        short remain = (short) (plainAvatarLen - offset);
        short sendLen = remain > CardConstants.AVATAR_CHUNK_SIZE ? CardConstants.AVATAR_CHUNK_SIZE : remain;
        Util.arrayCopyNonAtomic(avatarWorkBuffer, offset, buf, (short) 0, sendLen);
        Util.arrayFillNonAtomic(avatarWorkBuffer, (short) 0, encryptedAvatarLen, (byte) 0);
        apdu.setOutgoingAndSend((short) 0, sendLen);
    }

    // ===== ADMIN SLOT 3 PROFILE OPERATIONS (JCARDSIM) =====

    byte[] adminDecryptPersonalInfo(byte[] adminSecret) {
        if (encryptedInfoLen <= 0 || plainInfoLen <= 0) {
            return new byte[0];
        }
        byte[] tmpMk = new byte[AppletKeyVault.AES_BLOCK_SIZE];
        byte[] decrypted = new byte[encryptedInfoLen];
        try {
            keyVault.unwrapAdminSlot(adminSecret, tmpMk);
            keyVault.decryptWithRawKey(tmpMk, encryptedPersonalInfo, (short) 0, encryptedInfoLen, decrypted, (short) 0);
            byte[] out = new byte[plainInfoLen];
            Util.arrayCopyNonAtomic(decrypted, (short) 0, out, (short) 0, plainInfoLen);
            return out;
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AppletKeyVault.AES_BLOCK_SIZE, (byte) 0);
            Util.arrayFillNonAtomic(decrypted, (short) 0, (short) decrypted.length, (byte) 0);
        }
    }

    byte[] adminDecryptAvatar(byte[] adminSecret) {
        if (encryptedAvatarLen <= 0 || plainAvatarLen <= 0) {
            return new byte[0];
        }
        byte[] tmpMk = new byte[AppletKeyVault.AES_BLOCK_SIZE];
        byte[] decrypted = new byte[encryptedAvatarLen];
        try {
            keyVault.unwrapAdminSlot(adminSecret, tmpMk);
            keyVault.decryptWithRawKey(tmpMk, encryptedAvatar, (short) 0, encryptedAvatarLen, decrypted, (short) 0);
            byte[] out = new byte[plainAvatarLen];
            Util.arrayCopyNonAtomic(decrypted, (short) 0, out, (short) 0, plainAvatarLen);
            return out;
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AppletKeyVault.AES_BLOCK_SIZE, (byte) 0);
            Util.arrayFillNonAtomic(decrypted, (short) 0, (short) decrypted.length, (byte) 0);
        }
    }

    void adminUpdateProfile(byte[] adminSecret, byte[] newCardIdBytes, byte[] plainInfoBytes,
                            byte[] plainAvatarBytes, boolean updateAvatar) {
        if (newCardIdBytes != null && newCardIdBytes.length > 0) {
            if (newCardIdBytes.length > MAX_CARD_ID_LEN) {
                ISOException.throwIt(CardConstants.SW_DATA_TOO_LARGE);
            }
            Util.arrayFillNonAtomic(cardId, (short) 0, MAX_CARD_ID_LEN, (byte) 0);
            Util.arrayCopyNonAtomic(newCardIdBytes, (short) 0, cardId, (short) 0, (short) newCardIdBytes.length);
            cardIdLen = (short) newCardIdBytes.length;
        }

        byte[] tmpMk = new byte[AppletKeyVault.AES_BLOCK_SIZE];
        try {
            keyVault.unwrapAdminSlot(adminSecret, tmpMk);

            if (plainInfoBytes != null && plainInfoBytes.length > 0) {
                if (plainInfoBytes.length > MAX_INFO_PLAIN_LEN) {
                    ISOException.throwIt(CardConstants.SW_DATA_TOO_LARGE);
                }
                short len = (short) plainInfoBytes.length;
                short paddedLen = padToAesBlock(len);
                byte[] padded = new byte[paddedLen];
                try {
                    Util.arrayCopyNonAtomic(plainInfoBytes, (short) 0, padded, (short) 0, len);
                    encryptedInfoLen = keyVault.encryptWithRawKey(tmpMk, padded, (short) 0, paddedLen, encryptedPersonalInfo, (short) 0);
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
                    short paddedLen = padToAesBlock(len);
                    byte[] padded = new byte[paddedLen];
                    try {
                        Util.arrayCopyNonAtomic(plainAvatarBytes, (short) 0, padded, (short) 0, len);
                        encryptedAvatarLen = keyVault.encryptWithRawKey(tmpMk, padded, (short) 0, paddedLen, encryptedAvatar, (short) 0);
                        plainAvatarLen = len;
                    } finally {
                        Util.arrayFillNonAtomic(padded, (short) 0, paddedLen, (byte) 0);
                    }
                }
            }
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AppletKeyVault.AES_BLOCK_SIZE, (byte) 0);
        }
    }

    private static short padToAesBlock(short len) {
        return (short) (((len + AppletKeyVault.AES_BLOCK_SIZE - 1) / AppletKeyVault.AES_BLOCK_SIZE)
                * AppletKeyVault.AES_BLOCK_SIZE);
    }
}
