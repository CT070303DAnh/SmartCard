package com.footballcard.applet;

import javacard.framework.APDU;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.OwnerPIN;
import javacard.framework.Util;

/**
 * Cum 2 (Applet): Quan ly xac thuc PIN / PUK (OwnerPIN), co bat buoc doi lan dau,
 * khoa the khan cap va khoi phuc khan cap qua Khe 3 Admin.
 */
final class PinAuthManager {

    final OwnerPIN pin;
    final OwnerPIN puk;
    final byte[] pinValue;
    byte pinLen;
    final byte[] pukValue;
    byte pukLen;
    boolean cardLocked;
    byte firstLoginFlags;

    private AppletKeyVault keyVault;

    PinAuthManager() {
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
    }

    void bindKeyVault(AppletKeyVault keyVault) {
        this.keyVault = keyVault;
    }

    void checkNotLocked() {
        if (cardLocked || pin.getTriesRemaining() == 0) {
            cardLocked = true;
            ISOException.throwIt(CardConstants.SW_CARD_LOCKED);
        }
    }

    void checkPinValidated() {
        checkNotLocked();
        if (!pin.isValidated() || !keyVault.isSessionMasterKeyLoaded()) {
            ISOException.throwIt(CardConstants.SW_PIN_VERIFICATION_REQUIRED);
        }
    }

    void verifyPin(APDU apdu) {
        checkNotLocked();
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (len < 4 || len > CardConstants.PIN_MAX_SIZE) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        if (!pin.check(buf, ISO7816.OFFSET_CDATA, (byte) len)) {
            keyVault.clearSessionKey();
            byte tries = pin.getTriesRemaining();
            if (tries == 0) {
                cardLocked = true;
                ISOException.throwIt(CardConstants.SW_CARD_LOCKED);
            }
            // Tra ve 0x63C<tries> theo chuan ISO 7816-4
            ISOException.throwIt((short) (0x63C0 | (tries & 0x0F)));
        }
        // PIN dung -> dan xuat KEK_PIN qua KDF va mo khoa Master Key tu Khe 1 nap vao RAM tam
        keyVault.openSessionWithPin(buf, ISO7816.OFFSET_CDATA, len);
    }

    void changePin(APDU apdu) {
        checkPinValidated();
        byte[] buf = apdu.getBuffer();
        short len = apdu.setIncomingAndReceive();
        if (len < 4 || len > CardConstants.PIN_MAX_SIZE) {
            ISOException.throwIt(ISO7816.SW_WRONG_LENGTH);
        }
        // Lay Master Key dang mo trong RAM de boc lai Khe 1 bang KEK_PIN moi (khong ma hoa lai du lieu)
        byte[] tmpMk = new byte[AppletKeyVault.AES_BLOCK_SIZE];
        try {
            keyVault.copySessionMasterKey(tmpMk);
            pin.update(buf, ISO7816.OFFSET_CDATA, (byte) len);
            Util.arrayFillNonAtomic(pinValue, (short) 0, CardConstants.PIN_MAX_SIZE, (byte) 0);
            Util.arrayCopyNonAtomic(buf, ISO7816.OFFSET_CDATA, pinValue, (short) 0, len);
            pinLen = (byte) len;
            keyVault.wrapPinSlot(tmpMk, buf, ISO7816.OFFSET_CDATA, len);
            pin.resetAndUnblock();
            keyVault.clearSessionKey();
            firstLoginFlags = (byte) (firstLoginFlags & ~CardConstants.FLAG_MUST_CHANGE_PIN);
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AppletKeyVault.AES_BLOCK_SIZE, (byte) 0);
        }
    }

    /**
     * Data format: [1 byte pukLen][pukBytes...][1 byte newPinLen][newPinBytes...]
     * Khi quen PIN: dung PUK -> KDF -> giai ma Khe 2 lay lai Master Key goc -> boc lai Khe 1 bang PIN moi.
     */
    void unblockPin(APDU apdu) {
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
        if (newPinLen < 4 || newPinLen > CardConstants.PIN_MAX_SIZE
                || (short) (offset - ISO7816.OFFSET_CDATA + newPinLen) != len) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        short newPinOffset = offset;

        byte[] tmpMk = new byte[AppletKeyVault.AES_BLOCK_SIZE];
        try {
            keyVault.unwrapPukSlot(buf, pukOffset, inputPukLen, tmpMk);
            pin.update(buf, newPinOffset, newPinLen);
            Util.arrayFillNonAtomic(pinValue, (short) 0, CardConstants.PIN_MAX_SIZE, (byte) 0);
            Util.arrayCopyNonAtomic(buf, newPinOffset, pinValue, (short) 0, newPinLen);
            pinLen = newPinLen;
            keyVault.wrapPinSlot(tmpMk, buf, newPinOffset, newPinLen);
            pin.resetAndUnblock();
            keyVault.clearSessionKey();
            cardLocked = false;
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AppletKeyVault.AES_BLOCK_SIZE, (byte) 0);
        }
    }

    /**
     * Data format: [1 byte oldPukLen][oldPukBytes...][1 byte newPukLen][newPukBytes...]
     * Giai ma Khe 2 bang PUK cu lay tam Master Key -> boc lai Khe 2 bang KEK_PUK moi.
     */
    void changePuk(APDU apdu) {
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
        if (newPukLen < 4 || newPukLen > CardConstants.PUK_MAX_SIZE
                || (short) (offset - ISO7816.OFFSET_CDATA + newPukLen) != len) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        short newPukOffset = offset;

        byte[] tmpMk = new byte[AppletKeyVault.AES_BLOCK_SIZE];
        try {
            keyVault.unwrapPukSlot(buf, oldPukOffset, oldPukLen, tmpMk);
            puk.update(buf, newPukOffset, newPukLen);
            Util.arrayFillNonAtomic(pukValue, (short) 0, CardConstants.PUK_MAX_SIZE, (byte) 0);
            Util.arrayCopyNonAtomic(buf, newPukOffset, pukValue, (short) 0, newPukLen);
            pukLen = newPukLen;
            keyVault.wrapPukSlot(tmpMk, buf, newPukOffset, newPukLen);
            puk.resetAndUnblock();
            firstLoginFlags = (byte) (firstLoginFlags & ~CardConstants.FLAG_MUST_CHANGE_PUK);
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AppletKeyVault.AES_BLOCK_SIZE, (byte) 0);
        }
    }

    void lockCard() {
        cardLocked = true;
        pin.reset();
        keyVault.clearSessionKey();
    }

    void resetPinValidation() {
        pin.reset();
        keyVault.clearSessionKey();
    }

    void setFirstLoginFlags(byte flags) {
        this.firstLoginFlags = flags;
    }

    /**
     * Khoi phuc khan cap bang Khe 3 (Admin Recovery Key) khi chu the quen CA PIN LAN PUK.
     */
    void adminRecoverPinAndPuk(byte[] adminSecret, byte[] newPin, byte[] newPuk) {
        if (adminSecret == null || adminSecret.length == 0) {
            ISOException.throwIt(CardConstants.SW_KEY_UNWRAP_FAILED);
        }
        if (newPin == null || newPin.length < 4 || newPin.length > CardConstants.PIN_MAX_SIZE
                || newPuk == null || newPuk.length < 4 || newPuk.length > CardConstants.PUK_MAX_SIZE) {
            ISOException.throwIt(ISO7816.SW_WRONG_DATA);
        }
        byte[] tmpMk = new byte[AppletKeyVault.AES_BLOCK_SIZE];
        try {
            keyVault.unwrapAdminSlot(adminSecret, tmpMk);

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

            keyVault.wrapPinSlot(tmpMk, newPin, (short) 0, (short) newPin.length);
            keyVault.wrapPukSlot(tmpMk, newPuk, (short) 0, (short) newPuk.length);

            cardLocked = false;
            keyVault.clearSessionKey();
            firstLoginFlags = (byte) (CardConstants.FLAG_MUST_CHANGE_PIN | CardConstants.FLAG_MUST_CHANGE_PUK);
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AppletKeyVault.AES_BLOCK_SIZE, (byte) 0);
        }
    }
}
