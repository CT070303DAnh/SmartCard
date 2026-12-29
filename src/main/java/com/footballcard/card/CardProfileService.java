package com.footballcard.card;

import com.footballcard.applet.CardConstants;

import javax.smartcardio.ResponseAPDU;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.regex.Pattern;

/**
 * Cum 5 (POS Card): Quan ly Card ID, doc/ghi ho so ca nhan ma hoa AES-128
 * va kiem tra tinh hop le cua So dien thoai Viet Nam / Ngay sinh (dd/MM/yyyy STRICT).
 */
public class CardProfileService {

    private static final Pattern VN_PHONE_PATTERN = Pattern.compile("^(0|\\+84)[35789]\\d{8}$");
    private static final DateTimeFormatter STRICT_DOB_FORMATTER = DateTimeFormatter
            .ofPattern("dd/MM/uuuu")
            .withResolverStyle(ResolverStyle.STRICT);

    private final CardTransportSession transport;
    private final CardRsaSecurityService rsa;

    public CardProfileService(CardTransportSession transport, CardRsaSecurityService rsa) {
        this.transport = transport;
        this.rsa = rsa;
    }

    public void setCardId(String cardId) throws SmartCardService.CardException {
        transport.requireCard();
        byte[] data = cardId.getBytes(StandardCharsets.UTF_8);
        ResponseAPDU resp = transport.send(CardConstants.INS_SET_CARD_ID, 0x00, 0x00, data);
        transport.checkSW(resp, "Ghi Card ID that bai");
    }

    public String getCardId() throws SmartCardService.CardException {
        transport.requireCard();
        ResponseAPDU resp = transport.send(CardConstants.INS_GET_CARD_ID, 0x00, 0x00, null);
        transport.checkSW(resp, "Doc Card ID that bai");
        return new String(resp.getData(), StandardCharsets.UTF_8);
    }

    public void savePersonalInfo(CardModels.MemberInfo info) throws SmartCardService.CardException {
        transport.requireCard();
        validatePersonalInfo(info);
        if (transport.isPinVerifiedSession()) {
            rsa.verifyOperationSignature("SAVE_INFO", "Lưu thông tin chủ thẻ", info.cardId);
        }
        writePersonalInfoPayload(info);
    }

    void writePersonalInfoPayload(CardModels.MemberInfo info) throws SmartCardService.CardException {
        transport.requireCard();
        if (info.cardId != null && !info.cardId.isEmpty()) {
            setCardId(info.cardId);
        }
        byte[] data = info.serialize().getBytes(StandardCharsets.UTF_8);
        ResponseAPDU resp = transport.send(CardConstants.INS_SET_PERSONAL_INFO, 0x00, 0x00, data);
        transport.checkSW(resp, "Luu & ma hoa thong tin ca nhan that bai");
    }

    public CardModels.MemberInfo readPersonalInfo() throws SmartCardService.CardException {
        transport.requireCard();
        if (transport.isPinVerifiedSession()) {
            rsa.verifyOperationSignature("READ_INFO", "Đọc thông tin từ thẻ", "");
        }
        ResponseAPDU resp = transport.send(CardConstants.INS_GET_PERSONAL_INFO, 0x00, 0x00, null);
        transport.checkSW(resp, "Doc & giai ma thong tin ca nhan that bai");
        String raw = new String(resp.getData(), StandardCharsets.UTF_8);
        return CardModels.MemberInfo.deserialize(raw);
    }

    public String readEncryptedPersonalInfoHex() throws SmartCardService.CardException {
        transport.requireCard();
        ResponseAPDU resp = transport.send(CardConstants.INS_GET_ENCRYPTED_DUMP, 0x00, 0x00, null);
        transport.checkSW(resp, "Doc du lieu ma hoa that bai");
        return CardTransportSession.toHex(resp.getData());
    }

    // ===== VALIDATION =====

    public static void validatePersonalInfo(CardModels.MemberInfo info) throws SmartCardService.CardException {
        if (info == null) {
            throw new SmartCardService.CardException("Thông tin chủ thẻ không được để trống!", 0x6A80);
        }
        validatePhoneNumber(info.phoneNumber);
        validateDateOfBirth(info.dateOfBirth);
    }

    public static void validatePhoneNumber(String phone) throws SmartCardService.CardException {
        String trimmed = phone == null ? "" : phone.trim();
        if (trimmed.isEmpty()) {
            throw new SmartCardService.CardException("Vui lòng nhập số điện thoại!", 0x6A80);
        }
        if (!VN_PHONE_PATTERN.matcher(trimmed).matches()) {
            throw new SmartCardService.CardException(
                    "Số điện thoại không hợp lệ! Vui lòng nhập 10 chữ số bắt đầu bằng 03, 05, 07, 08, 09 (hoặc +84).",
                    0x6A80);
        }
    }

    public static void validateDateOfBirth(String dob) throws SmartCardService.CardException {
        String trimmed = dob == null ? "" : dob.trim();
        if (trimmed.isEmpty()) {
            throw new SmartCardService.CardException("Vui lòng nhập ngày sinh (định dạng dd/MM/yyyy)!", 0x6A80);
        }
        LocalDate parsed;
        try {
            parsed = LocalDate.parse(trimmed, STRICT_DOB_FORMATTER);
        } catch (DateTimeParseException ex) {
            throw new SmartCardService.CardException(
                    "Ngày sinh không hợp lệ! Vui lòng nhập đúng định dạng dd/MM/yyyy và ngày có thực (ví dụ: 15/08/2002).",
                    0x6A80);
        }
        LocalDate today = LocalDate.now();
        if (parsed.isAfter(today)) {
            throw new SmartCardService.CardException("Ngày sinh không được lớn hơn ngày hiện tại!", 0x6A80);
        }
        if (parsed.isBefore(today.minusYears(120))) {
            throw new SmartCardService.CardException("Ngày sinh không hợp lệ (tuổi vượt quá 120)!", 0x6A80);
        }
    }
}
