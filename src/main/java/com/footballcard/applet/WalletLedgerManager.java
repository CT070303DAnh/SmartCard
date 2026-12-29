package com.footballcard.applet;

import javacard.framework.APDU;
import javacard.framework.ISO7816;
import javacard.framework.ISOException;
import javacard.framework.Util;

/**
 * Cum 4 (Applet): Quan ly vi the (so du, diem tich luy, tong chi tieu, phan hang tu dong),
 * Ring Buffer 5 giao dich gan nhat va nap tien truc tiep Admin qua Khe 3.
 */
final class WalletLedgerManager {

    static final byte MAX_TX_HISTORY = 5;
    static final short TX_RECORD_SIZE = 13; // 1B type + 4B amount + 4B pointsDelta + 4B timestampSec

    int balance;        // VND
    int loyaltyPoints;  // Diem tich luy
    int totalSpent;     // Tong chi tieu -> tinh hang thanh vien

    final byte[] txHistoryBuffer;
    byte txCount;
    byte txHeadIndex;

    private final PinAuthManager auth;
    private final AppletKeyVault keyVault;

    WalletLedgerManager(PinAuthManager auth, AppletKeyVault keyVault) {
        this.auth = auth;
        this.keyVault = keyVault;
        this.balance = 0;
        this.loyaltyPoints = 0;
        this.totalSpent = 0;
        this.txHistoryBuffer = new byte[(short) (MAX_TX_HISTORY * TX_RECORD_SIZE)];
        this.txCount = 0;
        this.txHeadIndex = 0;
    }

    // ===== APDU HANDLERS =====

    void topUp(APDU apdu) {
        auth.checkPinValidated();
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

    void pay(APDU apdu) {
        auth.checkPinValidated();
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

        setInt(buf, (short) 0, earnedPoints);
        setInt(buf, (short) 4, balance);
        apdu.setOutgoingAndSend((short) 0, (short) 8);
    }

    void redeemReward(APDU apdu) {
        auth.checkPinValidated();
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

    void getSummary(APDU apdu) {
        byte[] buf = apdu.getBuffer();
        setInt(buf, (short) 0, balance);
        setInt(buf, (short) 4, loyaltyPoints);
        setInt(buf, (short) 8, totalSpent);
        buf[12] = computeTier();
        buf[13] = (byte) (auth.cardLocked ? 1 : 0);
        buf[14] = auth.pin.getTriesRemaining();
        buf[15] = auth.puk.getTriesRemaining();
        buf[16] = auth.firstLoginFlags;
        apdu.setOutgoingAndSend((short) 0, (short) 17);
    }

    void getTxHistory(APDU apdu) {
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

    // ===== ADMIN OPERATIONS (JCARDSIM) =====

    void seedFinancialState(int initialBalance, int initialPoints, int initialTotalSpent) {
        this.balance = initialBalance < 0 ? 0 : initialBalance;
        this.loyaltyPoints = initialPoints < 0 ? 0 : initialPoints;
        this.totalSpent = initialTotalSpent < 0 ? 0 : initialTotalSpent;
    }

    int adminTopUp(byte[] adminSecret, int amountVnd, int timestampSec) {
        if (adminSecret == null || adminSecret.length == 0) {
            ISOException.throwIt(CardConstants.SW_KEY_UNWRAP_FAILED);
        }
        auth.checkNotLocked();
        if (amountVnd <= 0) {
            ISOException.throwIt(CardConstants.SW_INVALID_AMOUNT);
        }
        byte[] tmpMk = new byte[AppletKeyVault.AES_BLOCK_SIZE];
        try {
            keyVault.unwrapAdminSlot(adminSecret, tmpMk);
            balance += amountVnd;
            appendTxHistory(CardConstants.TX_TOP_UP, amountVnd, 0, timestampSec);
            return balance;
        } finally {
            Util.arrayFillNonAtomic(tmpMk, (short) 0, AppletKeyVault.AES_BLOCK_SIZE, (byte) 0);
        }
    }

    // ===== HELPERS =====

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

    static int getInt(byte[] buf, short off) {
        return ((buf[off] & 0xFF) << 24)
             | ((buf[(short) (off + 1)] & 0xFF) << 16)
             | ((buf[(short) (off + 2)] & 0xFF) << 8)
             | (buf[(short) (off + 3)] & 0xFF);
    }

    static void setInt(byte[] buf, short off, int value) {
        buf[off]               = (byte) (value >>> 24);
        buf[(short) (off + 1)] = (byte) (value >>> 16);
        buf[(short) (off + 2)] = (byte) (value >>> 8);
        buf[(short) (off + 3)] = (byte) value;
    }
}
