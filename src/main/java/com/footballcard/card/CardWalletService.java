package com.footballcard.card;

import com.footballcard.applet.CardConstants;

import javax.smartcardio.ResponseAPDU;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/**
 * Cum 7 (POS Card): Nghiep vu tai chinh, thanh toan san/dich vu, tich diem,
 * doi qua, doc trang thai tom tat va lich su 5 giao dich gan nhat tren the.
 */
public class CardWalletService {

    private final CardTransportSession transport;
    private final CardRsaSecurityService rsa;

    public CardWalletService(CardTransportSession transport, CardRsaSecurityService rsa) {
        this.transport = transport;
        this.rsa = rsa;
    }

    public void topUp(int amountVnd) throws SmartCardService.CardException {
        transport.requireCard();
        if (transport.isPinVerifiedSession()) {
            rsa.verifyOperationSignature("TOP_UP", "Nạp tiền (" + amountVnd + " VND)", String.valueOf(amountVnd));
        }
        byte[] payload = CardTransportSession.packAmountAndNow(amountVnd);
        ResponseAPDU resp = transport.send(CardConstants.INS_TOP_UP, 0x00, 0x00, payload);
        transport.checkSW(resp, "Nap tien that bai");
    }

    public CardModels.PayResult pay(int amountVnd, byte txType, String referenceId) throws SmartCardService.CardException {
        transport.requireCard();
        String opCode = (txType == CardConstants.TX_PAY_BOOKING) ? "PAY_BOOKING" : "PAY_SERVICE";
        String opLabel = (txType == CardConstants.TX_PAY_BOOKING) ? "Thanh toán đặt sân" : "Thanh toán dịch vụ";
        SmartCardService.SignatureVerificationRecord sigRec = null;
        if (transport.isPinVerifiedSession()) {
            sigRec = rsa.verifyOperationSignature(opCode, opLabel, (referenceId == null ? "" : referenceId) + "|" + amountVnd);
        }
        byte[] payload = CardTransportSession.packAmountAndNow(amountVnd);
        ResponseAPDU resp = transport.send(CardConstants.INS_PAY, txType & 0xFF, 0x00, payload);
        transport.checkSW(resp, "Thanh toan that bai");

        ByteBuffer bb = ByteBuffer.wrap(resp.getData());
        CardModels.PayResult result = new CardModels.PayResult();
        result.earnedPoints = bb.getInt();
        result.newBalance = bb.getInt();
        if (sigRec == null) {
            sigRec = rsa.verifyOperationSignature(opCode, opLabel, (referenceId == null ? "" : referenceId) + "|" + amountVnd);
        }
        result.rsaSignatureBase64 = sigRec.signatureBase64;
        return result;
    }

    public int redeemReward(int pointsCost) throws SmartCardService.CardException {
        transport.requireCard();
        if (transport.isPinVerifiedSession()) {
            rsa.verifyOperationSignature("REDEEM_REWARD", "Đổi quà (" + pointsCost + " điểm)", String.valueOf(pointsCost));
        }
        byte[] payload = CardTransportSession.packAmountAndNow(pointsCost);
        ResponseAPDU resp = transport.send(CardConstants.INS_REDEEM_REWARD, 0x00, 0x00, payload);
        transport.checkSW(resp, "Doi qua that bai");
        return ByteBuffer.wrap(resp.getData()).getInt();
    }

    public CardModels.CardSummary getSummary() throws SmartCardService.CardException {
        transport.requireCard();
        ResponseAPDU resp = transport.send(CardConstants.INS_GET_SUMMARY, 0x00, 0x00, null);
        transport.checkSW(resp, "Doc trang thai the that bai");
        ByteBuffer bb = ByteBuffer.wrap(resp.getData());
        CardModels.CardSummary summary = new CardModels.CardSummary();
        summary.balance = bb.getInt();
        summary.loyaltyPoints = bb.getInt();
        summary.totalSpent = bb.getInt();
        summary.tierCode = bb.get();
        summary.locked = bb.get() == 1;
        summary.pinTriesRemaining = bb.get() & 0xFF;
        summary.pukTriesRemaining = bb.hasRemaining() ? (bb.get() & 0xFF) : CardConstants.PUK_TRY_LIMIT;
        byte flags = bb.hasRemaining() ? bb.get() : 0;
        summary.mustChangePin = (flags & CardConstants.FLAG_MUST_CHANGE_PIN) != 0;
        summary.mustChangePuk = (flags & CardConstants.FLAG_MUST_CHANGE_PUK) != 0;
        return summary;
    }

    public List<CardModels.CardTxRecord> getOnCardTxHistory() throws SmartCardService.CardException {
        transport.requireCard();
        ResponseAPDU resp = transport.send(CardConstants.INS_GET_TX_HISTORY, 0x00, 0x00, null);
        transport.checkSW(resp, "Doc lich su giao dich tren the that bai");
        byte[] data = resp.getData();
        List<CardModels.CardTxRecord> list = new ArrayList<>();
        if (data.length == 0) {
            return list;
        }
        int count = data[0] & 0xFF;
        ByteBuffer bb = ByteBuffer.wrap(data, 1, data.length - 1);
        for (int i = 0; i < count && bb.remaining() >= 13; i++) {
            CardModels.CardTxRecord r = new CardModels.CardTxRecord();
            r.type = bb.get();
            r.amount = bb.getInt();
            r.pointsDelta = bb.getInt();
            r.timestampSec = bb.getInt();
            list.add(r);
        }
        return list;
    }
}
