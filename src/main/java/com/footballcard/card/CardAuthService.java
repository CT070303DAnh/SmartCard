package com.footballcard.card;

import com.footballcard.applet.CardConstants;
import com.footballcard.applet.FootballMemberApplet;

import javax.smartcardio.ResponseAPDU;
import java.nio.charset.StandardCharsets;

/**
 * Cum 4 (POS Card): Nghiep vu xac thuc PIN / PUK, bat buoc doi PIN & PUK lan dau,
 * mo khoa bang PUK, khoa the khan cap va kiem tra Master Key trong RAM.
 */
public class CardAuthService {

    private final CardTransportSession transport;
    private final CardRsaSecurityService rsa;
    private final CardWalletService wallet;

    public CardAuthService(CardTransportSession transport, CardRsaSecurityService rsa, CardWalletService wallet) {
        this.transport = transport;
        this.rsa = rsa;
        this.wallet = wallet;
    }

    public boolean isSessionMasterKeyLoaded() {
        if (!transport.isCardInserted()) {
            return false;
        }
        FootballMemberApplet app = transport.resolveMemberApplet();
        return app != null && app.isSessionMasterKeyLoaded();
    }

    public void resetPinSession() {
        transport.setPinVerifiedSession(false);
        try {
            FootballMemberApplet app = transport.resolveMemberApplet();
            if (app != null) {
                app.resetPinValidation();
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * Hoan tat bat buoc doi ma PIN va PUK o lan dang nhap dau tien (doi PUK truoc, doi PIN sau).
     */
    public void completeFirstLoginChange(
            String currentPin, String newPin, String currentPuk, String newPuk) throws SmartCardService.CardException {
        transport.requireCard();
        CardModels.CardSummary sum = wallet.getSummary();
        if (!sum.requiresFirstLoginChange()) {
            return;
        }
        if (sum.mustChangePin) {
            if (currentPin == null || currentPin.isEmpty()) {
                throw new SmartCardService.CardException("Vui lòng nhập mã PIN hiện tại!", 0x6A80);
            }
            validatePinFormat(newPin, "Mã PIN mới");
            if (newPin.equals(currentPin)) {
                throw new SmartCardService.CardException("Mã PIN mới phải khác mã PIN mặc định/hiện tại!", 0x6A80);
            }
        }
        if (sum.mustChangePuk) {
            if (currentPuk == null || currentPuk.isEmpty() || currentPuk.length() > CardConstants.PUK_MAX_SIZE) {
                throw new SmartCardService.CardException("Vui lòng nhập mã PUK hiện tại hợp lệ (mặc định: 888888)!", 0x6A80);
            }
            validatePukFormat(newPuk, "Mã PUK mới");
            if (newPuk.equals(currentPuk)) {
                throw new SmartCardService.CardException("Mã PUK mới phải khác mã PUK mặc định/hiện tại!", 0x6A80);
            }
            if (sum.mustChangePin && newPuk.equals(newPin)) {
                throw new SmartCardService.CardException("Mã PUK mới phải khác mã PIN mới để đảm bảo bảo mật!", 0x6A80);
            }
        }

        if (sum.mustChangePuk) {
            changePuk(currentPuk, newPuk);
        }
        if (sum.mustChangePin) {
            changePin(currentPin, newPin);
        }
    }

    public void verifyPin(String pin) throws SmartCardService.CardException {
        transport.requireCard();
        byte[] data = pin.getBytes(StandardCharsets.US_ASCII);
        ResponseAPDU resp = transport.send(CardConstants.INS_VERIFY_PIN, 0x00, 0x00, data);
        int sw = resp.getSW();
        if (sw == 0x9000) {
            transport.setPinVerifiedSession(true);
            return;
        }
        transport.setPinVerifiedSession(false);
        if (sw == (CardConstants.SW_CARD_LOCKED & 0xFFFF)) {
            throw new SmartCardService.CardException(
                    "Thẻ đã bị KHÓA do nhập sai PIN quá 3 lần! Vui lòng dùng mã PUK để mở khóa.", sw);
        }
        if ((sw & 0xFFF0) == 0x63C0) {
            int remaining = sw & 0x0F;
            throw new SmartCardService.CardException("Sai mã PIN! Còn lại " + remaining + " lần thử.", sw);
        }
        throw new SmartCardService.CardException("Xác thực PIN thất bại (SW=" + CardTransportSession.hexSW(sw) + ")", sw);
    }

    public void changePin(String newPin) throws SmartCardService.CardException {
        transport.requireCard();
        validatePinFormat(newPin, "Mã PIN mới");
        if (transport.isPinVerifiedSession()) {
            rsa.verifyOperationSignature("CHANGE_PIN", "Đổi mã PIN", "");
        }
        byte[] data = newPin.getBytes(StandardCharsets.US_ASCII);
        ResponseAPDU resp = transport.send(CardConstants.INS_CHANGE_PIN, 0x00, 0x00, data);
        transport.checkSW(resp, "Đổi mã PIN thất bại");
        verifyPin(newPin);
    }

    public void changePin(String oldPin, String newPin) throws SmartCardService.CardException {
        transport.requireCard();
        if (oldPin == null || oldPin.isEmpty()) {
            throw new SmartCardService.CardException("Vui lòng nhập mã PIN hiện tại!", 0x6A80);
        }
        validatePinFormat(newPin, "Mã PIN mới");
        if (newPin.equals(oldPin)) {
            throw new SmartCardService.CardException("Mã PIN mới phải khác mã PIN hiện tại!", 0x6A80);
        }
        verifyPin(oldPin);
        changePin(newPin);
    }

    public void changePuk(String oldPuk, String newPuk) throws SmartCardService.CardException {
        transport.requireCard();
        if (oldPuk == null || oldPuk.isEmpty() || oldPuk.length() > CardConstants.PUK_MAX_SIZE) {
            throw new SmartCardService.CardException("Mã PUK hiện tại không hợp lệ!", 0x6A80);
        }
        validatePukFormat(newPuk, "Mã PUK mới");
        if (newPuk.equals(oldPuk)) {
            throw new SmartCardService.CardException("Mã PUK mới phải khác mã PUK hiện tại!", 0x6A80);
        }
        if (!wallet.getSummary().locked) {
            rsa.verifyOperationSignature("CHANGE_PUK", "Đổi mã PUK", "");
        }
        byte[] oldPukBytes = oldPuk.getBytes(StandardCharsets.US_ASCII);
        byte[] newPukBytes = newPuk.getBytes(StandardCharsets.US_ASCII);
        byte[] payload = new byte[1 + oldPukBytes.length + 1 + newPukBytes.length];
        payload[0] = (byte) oldPukBytes.length;
        System.arraycopy(oldPukBytes, 0, payload, 1, oldPukBytes.length);
        payload[1 + oldPukBytes.length] = (byte) newPukBytes.length;
        System.arraycopy(newPukBytes, 0, payload, 2 + oldPukBytes.length, newPukBytes.length);

        ResponseAPDU resp = transport.send(CardConstants.INS_CHANGE_PUK, 0x00, 0x00, payload);
        if (resp.getSW() == (CardConstants.SW_PUK_LOCKED & 0xFFFF)) {
            throw new SmartCardService.CardException("Mã PUK đã bị KHÓA do nhập sai quá 5 lần!", resp.getSW());
        }
        if (resp.getSW() == (CardConstants.SW_WRONG_PUK & 0xFFFF)) {
            throw new SmartCardService.CardException("Mã PUK hiện tại không chính xác!", resp.getSW());
        }
        transport.checkSW(resp, "Đổi mã PUK thất bại");
    }

    public void unblockPinWithPuk(String puk, String newPin) throws SmartCardService.CardException {
        transport.requireCard();
        if (puk == null || puk.isEmpty() || puk.length() > CardConstants.PUK_MAX_SIZE) {
            throw new SmartCardService.CardException("Mã PUK không hợp lệ!", 0x6A80);
        }
        validatePinFormat(newPin, "Mã PIN đặt lại");
        byte[] pukBytes = puk.getBytes(StandardCharsets.US_ASCII);
        byte[] pinBytes = newPin.getBytes(StandardCharsets.US_ASCII);
        byte[] payload = new byte[1 + pukBytes.length + 1 + pinBytes.length];
        payload[0] = (byte) pukBytes.length;
        System.arraycopy(pukBytes, 0, payload, 1, pukBytes.length);
        payload[1 + pukBytes.length] = (byte) pinBytes.length;
        System.arraycopy(pinBytes, 0, payload, 2 + pukBytes.length, pinBytes.length);

        ResponseAPDU resp = transport.send(CardConstants.INS_UNBLOCK_PIN, 0x00, 0x00, payload);
        if (resp.getSW() == (CardConstants.SW_PUK_LOCKED & 0xFFFF)) {
            throw new SmartCardService.CardException("Mã PUK đã bị KHÓA do nhập sai quá 5 lần!", resp.getSW());
        }
        if (resp.getSW() == (CardConstants.SW_WRONG_PUK & 0xFFFF)) {
            throw new SmartCardService.CardException("Mã PUK không chính xác!", resp.getSW());
        }
        transport.checkSW(resp, "Mở khóa thẻ bằng PUK thất bại");
        transport.setPinVerifiedSession(false);
    }

    public void lockCardEmergency() throws SmartCardService.CardException {
        transport.requireCard();
        ResponseAPDU resp = transport.send(CardConstants.INS_LOCK_CARD, 0x00, 0x00, null);
        transport.checkSW(resp, "Khóa thẻ thất bại");
        transport.setPinVerifiedSession(false);
    }

    static void validatePinFormat(String pin, String label) throws SmartCardService.CardException {
        if (pin == null || pin.length() < 4 || pin.length() > CardConstants.PIN_MAX_SIZE) {
            throw new SmartCardService.CardException(
                    label + " phải có từ 4 đến " + CardConstants.PIN_MAX_SIZE + " ký tự!", 0x6700);
        }
    }

    static void validatePukFormat(String puk, String label) throws SmartCardService.CardException {
        if (puk == null || puk.length() < 4 || puk.length() > CardConstants.PUK_MAX_SIZE) {
            throw new SmartCardService.CardException(
                    label + " phải có từ 4 đến " + CardConstants.PUK_MAX_SIZE + " ký tự!", 0x6700);
        }
    }
}
