package com.footballcard.applet;

import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.Util;

/**
 * Cum 6 (Applet): Dong goi & khoi phuc snapshot EEPROM ao theo dinh dang nhi phan FBC4
 * (ho tro tuong thich nguoc FBC1/FBC2/FBC3 va tu dong nang cap the cu sang 3 khe boc khoa).
 */
final class AppletSnapshotCodec {

    private static final byte SNAPSHOT_MAGIC_0 = (byte) 'F';
    private static final byte SNAPSHOT_MAGIC_1 = (byte) 'B';
    private static final byte SNAPSHOT_MAGIC_2 = (byte) 'C';
    private static final byte SNAPSHOT_VER_1   = (byte) '1';
    private static final byte SNAPSHOT_VER_2   = (byte) '2';
    private static final byte SNAPSHOT_VER_3   = (byte) '3';
    private static final byte SNAPSHOT_VER_4   = (byte) '4';

    private AppletSnapshotCodec() {}

    /**
     * Xuat toan bo trang thai EEPROM theo dinh dang FBC4 (tuyet doi KHONG ghi Master Key ban ro).
     */
    static byte[] exportSnapshot(
            PinAuthManager auth,
            AppletKeyVault keyVault,
            EncryptedProfileStore profile,
            WalletLedgerManager wallet,
            RsaSignatureModule rsa) {

        byte[] rsaMod = new byte[128];
        short rsaModLen = rsa.rsaPublicKey.getModulus(rsaMod, (short) 0);
        byte[] rsaPubExp = new byte[16];
        short rsaPubExpLen = rsa.rsaPublicKey.getExponent(rsaPubExp, (short) 0);
        byte[] rsaPrivExp = new byte[128];
        short rsaPrivExpLen = rsa.rsaPrivateKey.getExponent(rsaPrivExp, (short) 0);

        short totalLen = (short) (
                4                                       // magic (FBC4)
                + 1 + auth.pinLen + 1                   // pinLen + pinValue + pinTries
                + 1 + auth.pukLen + 1                   // pukLen + pukValue + pukTries
                + 1                                     // cardLocked
                + 2 + profile.cardIdLen                 // cardIdLen + cardId
                + AppletKeyVault.KEY_SLOT_SIZE          // Khe 1: PIN Slot (64B)
                + AppletKeyVault.KEY_SLOT_SIZE          // Khe 2: PUK Slot (64B)
                + AppletKeyVault.KEY_SLOT_SIZE          // Khe 3: Admin Slot (64B)
                + AppletKeyVault.AES_BLOCK_SIZE         // aesIv (16B)
                + 2 + 2 + profile.encryptedInfoLen      // plainInfoLen + encryptedInfoLen + encryptedPersonalInfo
                + 4 + 4 + 4                             // balance + loyaltyPoints + totalSpent
                + 1 + 1 + wallet.txHistoryBuffer.length
                + 2 + rsaModLen
                + 2 + rsaPubExpLen
                + 2 + rsaPrivExpLen
                + 2 + 2 + profile.encryptedAvatarLen    // plainAvatarLen + encryptedAvatarLen + encryptedAvatar
                + 1                                     // firstLoginFlags
        );

        byte[] out = new byte[totalLen];
        short pos = 0;

        out[pos++] = SNAPSHOT_MAGIC_0;
        out[pos++] = SNAPSHOT_MAGIC_1;
        out[pos++] = SNAPSHOT_MAGIC_2;
        out[pos++] = SNAPSHOT_VER_4;

        out[pos++] = auth.pinLen;
        Util.arrayCopyNonAtomic(auth.pinValue, (short) 0, out, pos, auth.pinLen);
        pos += auth.pinLen;
        out[pos++] = auth.pin.getTriesRemaining();

        out[pos++] = auth.pukLen;
        Util.arrayCopyNonAtomic(auth.pukValue, (short) 0, out, pos, auth.pukLen);
        pos += auth.pukLen;
        out[pos++] = auth.puk.getTriesRemaining();

        out[pos++] = (byte) (auth.cardLocked ? 1 : 0);

        Util.setShort(out, pos, profile.cardIdLen);
        pos += 2;
        Util.arrayCopyNonAtomic(profile.cardId, (short) 0, out, pos, profile.cardIdLen);
        pos += profile.cardIdLen;

        pos = writeSlot(out, pos, keyVault.pinSalt, keyVault.pinWrapIv, keyVault.wrappedMkByPin);
        pos = writeSlot(out, pos, keyVault.pukSalt, keyVault.pukWrapIv, keyVault.wrappedMkByPuk);
        pos = writeSlot(out, pos, keyVault.adminSalt, keyVault.adminWrapIv, keyVault.wrappedMkByAdmin);
        Util.arrayCopyNonAtomic(keyVault.aesIv, (short) 0, out, pos, AppletKeyVault.AES_BLOCK_SIZE);
        pos += AppletKeyVault.AES_BLOCK_SIZE;

        Util.setShort(out, pos, profile.plainInfoLen);
        pos += 2;
        Util.setShort(out, pos, profile.encryptedInfoLen);
        pos += 2;
        Util.arrayCopyNonAtomic(profile.encryptedPersonalInfo, (short) 0, out, pos, profile.encryptedInfoLen);
        pos += profile.encryptedInfoLen;

        WalletLedgerManager.setInt(out, pos, wallet.balance);
        pos += 4;
        WalletLedgerManager.setInt(out, pos, wallet.loyaltyPoints);
        pos += 4;
        WalletLedgerManager.setInt(out, pos, wallet.totalSpent);
        pos += 4;

        out[pos++] = wallet.txCount;
        out[pos++] = wallet.txHeadIndex;
        Util.arrayCopyNonAtomic(wallet.txHistoryBuffer, (short) 0, out, pos, (short) wallet.txHistoryBuffer.length);
        pos += (short) wallet.txHistoryBuffer.length;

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

        Util.setShort(out, pos, profile.plainAvatarLen);
        pos += 2;
        Util.setShort(out, pos, profile.encryptedAvatarLen);
        pos += 2;
        if (profile.encryptedAvatarLen > 0) {
            Util.arrayCopyNonAtomic(profile.encryptedAvatar, (short) 0, out, pos, profile.encryptedAvatarLen);
            pos += profile.encryptedAvatarLen;
        }

        out[pos++] = auth.firstLoginFlags;

        Util.arrayFillNonAtomic(rsaPrivExp, (short) 0, (short) rsaPrivExp.length, (byte) 0);
        return out;
    }

    /**
     * Khoi phuc trang thai EEPROM tu mang byte (ho tro FBC1, FBC2, FBC3 va FBC4).
     */
    static void importSnapshot(
            byte[] data,
            PinAuthManager auth,
            AppletKeyVault keyVault,
            EncryptedProfileStore profile,
            WalletLedgerManager wallet,
            RsaSignatureModule rsa) {

        if (data == null || data.length < 32
                || data[0] != SNAPSHOT_MAGIC_0
                || data[1] != SNAPSHOT_MAGIC_1
                || data[2] != SNAPSHOT_MAGIC_2
                || (data[3] != SNAPSHOT_VER_1 && data[3] != SNAPSHOT_VER_2
                    && data[3] != SNAPSHOT_VER_3 && data[3] != SNAPSHOT_VER_4)) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        keyVault.clearSessionKey();
        byte version = data[3];
        short pos = 4;

        // 1. PIN
        byte savedPinLen = data[pos++];
        if (savedPinLen < 4 || savedPinLen > CardConstants.PIN_MAX_SIZE) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        Util.arrayFillNonAtomic(auth.pinValue, (short) 0, CardConstants.PIN_MAX_SIZE, (byte) 0);
        Util.arrayCopyNonAtomic(data, pos, auth.pinValue, (short) 0, savedPinLen);
        auth.pinLen = savedPinLen;
        pos += savedPinLen;
        byte savedPinTries = data[pos++];

        auth.pin.update(auth.pinValue, (short) 0, auth.pinLen);
        auth.pin.resetAndUnblock();
        byte[] wrongPin = new byte[CardConstants.PIN_MAX_SIZE];
        wrongPin[0] = (byte) (auth.pinValue[0] ^ 0xFF);
        while (auth.pin.getTriesRemaining() > savedPinTries && auth.pin.getTriesRemaining() > 0) {
            auth.pin.check(wrongPin, (short) 0, auth.pinLen);
        }
        auth.pin.reset();

        // 2. PUK
        byte savedPukLen = data[pos++];
        if (savedPukLen < 4 || savedPukLen > CardConstants.PUK_MAX_SIZE) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        Util.arrayFillNonAtomic(auth.pukValue, (short) 0, CardConstants.PUK_MAX_SIZE, (byte) 0);
        Util.arrayCopyNonAtomic(data, pos, auth.pukValue, (short) 0, savedPukLen);
        auth.pukLen = savedPukLen;
        pos += savedPukLen;
        byte savedPukTries = data[pos++];

        auth.puk.update(auth.pukValue, (short) 0, auth.pukLen);
        auth.puk.resetAndUnblock();
        byte[] wrongPuk = new byte[CardConstants.PUK_MAX_SIZE];
        wrongPuk[0] = (byte) (auth.pukValue[0] ^ 0xFF);
        while (auth.puk.getTriesRemaining() > savedPukTries && auth.puk.getTriesRemaining() > 0) {
            auth.puk.check(wrongPuk, (short) 0, auth.pukLen);
        }
        auth.puk.reset();

        // 3. Trang thai khoa the
        auth.cardLocked = data[pos++] != 0;

        // 4. Card ID
        short savedCardIdLen = Util.getShort(data, pos);
        pos += 2;
        if (savedCardIdLen < 0 || savedCardIdLen > EncryptedProfileStore.MAX_CARD_ID_LEN) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        Util.arrayFillNonAtomic(profile.cardId, (short) 0, EncryptedProfileStore.MAX_CARD_ID_LEN, (byte) 0);
        Util.arrayCopyNonAtomic(data, pos, profile.cardId, (short) 0, savedCardIdLen);
        profile.cardIdLen = savedCardIdLen;
        pos += savedCardIdLen;

        // 5. Khe boc Master Key (FBC4) hoac nang cap tu FBC1/2/3 + IV du lieu
        if (version == SNAPSHOT_VER_4) {
            pos = readSlot(data, pos, keyVault.pinSalt, keyVault.pinWrapIv, keyVault.wrappedMkByPin);
            pos = readSlot(data, pos, keyVault.pukSalt, keyVault.pukWrapIv, keyVault.wrappedMkByPuk);
            pos = readSlot(data, pos, keyVault.adminSalt, keyVault.adminWrapIv, keyVault.wrappedMkByAdmin);
        } else {
            byte[] legacyRawMk = new byte[AppletKeyVault.AES_BLOCK_SIZE];
            Util.arrayCopyNonAtomic(data, pos, legacyRawMk, (short) 0, AppletKeyVault.AES_BLOCK_SIZE);
            pos += AppletKeyVault.AES_BLOCK_SIZE;
            keyVault.wrapMasterKeyIntoAllSlots(
                    legacyRawMk, auth.pinValue, (short) 0, auth.pinLen, auth.pukValue, (short) 0, auth.pukLen);
            Util.arrayFillNonAtomic(legacyRawMk, (short) 0, AppletKeyVault.AES_BLOCK_SIZE, (byte) 0);
        }
        Util.arrayCopyNonAtomic(data, pos, keyVault.aesIv, (short) 0, AppletKeyVault.AES_BLOCK_SIZE);
        pos += AppletKeyVault.AES_BLOCK_SIZE;

        profile.plainInfoLen = Util.getShort(data, pos);
        pos += 2;
        short savedEncLen = Util.getShort(data, pos);
        pos += 2;
        if (savedEncLen < 0 || savedEncLen > EncryptedProfileStore.MAX_INFO_CIPHER_LEN) {
            ISOException.throwIt(ISO7816.SW_DATA_INVALID);
        }
        Util.arrayFillNonAtomic(profile.encryptedPersonalInfo, (short) 0, EncryptedProfileStore.MAX_INFO_CIPHER_LEN, (byte) 0);
        Util.arrayCopyNonAtomic(data, pos, profile.encryptedPersonalInfo, (short) 0, savedEncLen);
        profile.encryptedInfoLen = savedEncLen;
        pos += savedEncLen;

        // 6. Tai chinh & Tich diem
        wallet.balance = WalletLedgerManager.getInt(data, pos);
        pos += 4;
        wallet.loyaltyPoints = WalletLedgerManager.getInt(data, pos);
        pos += 4;
        wallet.totalSpent = WalletLedgerManager.getInt(data, pos);
        pos += 4;

        // 7. Lich su giao dich
        wallet.txCount = data[pos++];
        wallet.txHeadIndex = data[pos++];
        Util.arrayCopyNonAtomic(data, pos, wallet.txHistoryBuffer, (short) 0, (short) wallet.txHistoryBuffer.length);
        pos += (short) wallet.txHistoryBuffer.length;

        // 8. Cap khoa RSA-1024
        short rsaModLen = Util.getShort(data, pos);
        pos += 2;
        rsa.rsaPublicKey.setModulus(data, pos, rsaModLen);
        rsa.rsaPrivateKey.setModulus(data, pos, rsaModLen);
        pos += rsaModLen;

        short rsaPubExpLen = Util.getShort(data, pos);
        pos += 2;
        rsa.rsaPublicKey.setExponent(data, pos, rsaPubExpLen);
        pos += rsaPubExpLen;

        short rsaPrivExpLen = Util.getShort(data, pos);
        pos += 2;
        rsa.rsaPrivateKey.setExponent(data, pos, rsaPrivExpLen);
        pos += rsaPrivExpLen;

        // 9. Anh dai dien da ma hoa (FBC2/3/4)
        Util.arrayFillNonAtomic(profile.encryptedAvatar, (short) 0, (short) profile.encryptedAvatar.length, (byte) 0);
        profile.encryptedAvatarLen = 0;
        profile.plainAvatarLen = 0;
        profile.stagingAvatarLen = 0;
        if ((version == SNAPSHOT_VER_2 || version == SNAPSHOT_VER_3 || version == SNAPSHOT_VER_4)
                && (short) (pos + 4) <= data.length) {
            profile.plainAvatarLen = Util.getShort(data, pos);
            pos += 2;
            short savedAvEncLen = Util.getShort(data, pos);
            pos += 2;
            if (savedAvEncLen < 0 || savedAvEncLen > CardConstants.MAX_AVATAR_CIPHER_LEN
                    || (short) (pos + savedAvEncLen) > data.length) {
                ISOException.throwIt(ISO7816.SW_DATA_INVALID);
            }
            if (savedAvEncLen > 0) {
                Util.arrayCopyNonAtomic(data, pos, profile.encryptedAvatar, (short) 0, savedAvEncLen);
                profile.encryptedAvatarLen = savedAvEncLen;
                pos += savedAvEncLen;
            }
        }

        // 10. Co bat buoc doi PIN/PUK lan dau (FBC3/4)
        if ((version == SNAPSHOT_VER_3 || version == SNAPSHOT_VER_4) && pos < data.length) {
            auth.firstLoginFlags = data[pos++];
        } else {
            auth.firstLoginFlags = 0;
        }
    }

    private static short writeSlot(byte[] out, short pos, byte[] salt16, byte[] iv16, byte[] wrapped32) {
        Util.arrayCopyNonAtomic(salt16, (short) 0, out, pos, AppletKeyVault.SALT_LEN);
        pos += AppletKeyVault.SALT_LEN;
        Util.arrayCopyNonAtomic(iv16, (short) 0, out, pos, AppletKeyVault.AES_BLOCK_SIZE);
        pos += AppletKeyVault.AES_BLOCK_SIZE;
        Util.arrayCopyNonAtomic(wrapped32, (short) 0, out, pos, AppletKeyVault.WRAPPED_MK_LEN);
        pos += AppletKeyVault.WRAPPED_MK_LEN;
        return pos;
    }

    private static short readSlot(byte[] in, short pos, byte[] salt16, byte[] iv16, byte[] wrapped32) {
        Util.arrayCopyNonAtomic(in, pos, salt16, (short) 0, AppletKeyVault.SALT_LEN);
        pos += AppletKeyVault.SALT_LEN;
        Util.arrayCopyNonAtomic(in, pos, iv16, (short) 0, AppletKeyVault.AES_BLOCK_SIZE);
        pos += AppletKeyVault.AES_BLOCK_SIZE;
        Util.arrayCopyNonAtomic(in, pos, wrapped32, (short) 0, AppletKeyVault.WRAPPED_MK_LEN);
        pos += AppletKeyVault.WRAPPED_MK_LEN;
        return pos;
    }
}
