package com.footballcard.card;

import com.footballcard.applet.CardConstants;

import javax.smartcardio.ResponseAPDU;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.spec.RSAPublicKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.function.Consumer;

/**
 * Cum 3 (POS Card): Xac thuc chu ky so RSA-1024 khi cam the & truoc moi thao tac
 * (Challenge-Response voi SecureRandom nonce, doi chieu cardPublicKey Cloud chong gia mao).
 */
public class CardRsaSecurityService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final CardTransportSession transport;

    private PublicKey trustedSessionPublicKey;
    private boolean verifiedWithServerKey;
    private boolean rsaAuthenticatedSession;
    private String lastVerifiedAction = "";
    private String lastVerifiedSignatureBase64 = "";
    private String lastVerifiedFingerprint = "";
    private long lastVerifiedTimestampMs = 0L;
    private int verifiedOperationCount = 0;
    private Consumer<SmartCardService.SignatureVerificationRecord> signatureAuditListener;

    public CardRsaSecurityService(CardTransportSession transport) {
        this.transport = transport;
    }

    public void setSignatureAuditListener(Consumer<SmartCardService.SignatureVerificationRecord> listener) {
        this.signatureAuditListener = listener;
    }

    public boolean isRsaAuthenticatedSession() {
        return rsaAuthenticatedSession;
    }

    public boolean isVerifiedWithServerKey() {
        return verifiedWithServerKey;
    }

    public String getLastVerifiedAction() {
        return lastVerifiedAction;
    }

    public String getLastVerifiedSignatureBase64() {
        return lastVerifiedSignatureBase64;
    }

    public String getLastVerifiedFingerprint() {
        return lastVerifiedFingerprint;
    }

    public long getLastVerifiedTimestampMs() {
        return lastVerifiedTimestampMs;
    }

    public int getVerifiedOperationCount() {
        return verifiedOperationCount;
    }

    public void resetSessionState() {
        trustedSessionPublicKey = null;
        verifiedWithServerKey = false;
        rsaAuthenticatedSession = false;
        lastVerifiedAction = "";
        lastVerifiedSignatureBase64 = "";
        lastVerifiedFingerprint = "";
        lastVerifiedTimestampMs = 0L;
        verifiedOperationCount = 0;
    }

    public PublicKey getCardRsaPublicKey() throws SmartCardService.CardException {
        transport.requireCard();
        ResponseAPDU modResp = transport.send(CardConstants.INS_GET_PUBLIC_KEY, 0x00, 0x00, null);
        transport.checkSW(modResp, "Doc RSA Modulus that bai");
        ResponseAPDU expResp = transport.send(CardConstants.INS_GET_PUBLIC_KEY, 0x01, 0x00, null);
        transport.checkSW(expResp, "Doc RSA Exponent that bai");
        try {
            BigInteger modulus = new BigInteger(1, modResp.getData());
            BigInteger exponent = new BigInteger(1, expResp.getData());
            KeyFactory kf = KeyFactory.getInstance("RSA");
            return kf.generatePublic(new RSAPublicKeySpec(modulus, exponent));
        } catch (Exception e) {
            throw new SmartCardService.CardException("Khong the tai tao RSA Public Key: " + e.getMessage(), 0x6F00);
        }
    }

    public String getCardRsaPublicKeyBase64() throws SmartCardService.CardException {
        return Base64.getEncoder().encodeToString(getCardRsaPublicKey().getEncoded());
    }

    public byte[] signChallenge(byte[] challenge) throws SmartCardService.CardException {
        transport.requireCard();
        ResponseAPDU resp = transport.send(CardConstants.INS_SIGN_CHALLENGE, 0x00, 0x00, challenge);
        transport.checkSW(resp, "Ky so RSA that bai");
        return resp.getData();
    }

    public static PublicKey decodePublicKeyBase64(String base64X509) throws SmartCardService.CardException {
        if (base64X509 == null || base64X509.trim().isEmpty()) {
            throw new SmartCardService.CardException("Khóa công khai RSA rỗng!", SmartCardService.SW_RSA_AUTH_FAILED);
        }
        try {
            byte[] encoded = Base64.getDecoder().decode(base64X509.trim());
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(encoded));
        } catch (Exception e) {
            throw new SmartCardService.CardException(
                    "Khóa công khai RSA đăng ký trên hệ thống không hợp lệ: " + e.getMessage(),
                    SmartCardService.SW_RSA_AUTH_FAILED);
        }
    }

    /**
     * Xac thuc ky so RSA-1024 ngay khi cam the (doi chieu voi cardPublicKey may chu neu co).
     */
    public SmartCardService.SignatureVerificationRecord authenticateCardOnInsert(String expectedServerPubKeyBase64)
            throws SmartCardService.CardException {
        transport.requireCard();
        PublicKey cardPubKey = getCardRsaPublicKey();
        PublicKey verifyKey = cardPubKey;
        boolean withServerKey = false;

        if (expectedServerPubKeyBase64 != null && !expectedServerPubKeyBase64.trim().isEmpty()) {
            PublicKey serverPubKey = decodePublicKeyBase64(expectedServerPubKeyBase64);
            if (!Arrays.equals(cardPubKey.getEncoded(), serverPubKey.getEncoded())) {
                rsaAuthenticatedSession = false;
                trustedSessionPublicKey = null;
                throw new SmartCardService.CardException(
                        "CẢNH BÁO GIẢ MẠO THẺ: Khóa công khai RSA trên thẻ KHÔNG khớp với khóa đã đăng ký trên hệ thống!",
                        SmartCardService.SW_RSA_AUTH_FAILED);
            }
            verifyKey = serverPubKey;
            withServerKey = true;
        }

        String cid = "";
        try {
            ResponseAPDU cidResp = transport.send(CardConstants.INS_GET_CARD_ID, 0x00, 0x00, null);
            if (cidResp.getSW() == 0x9000) {
                cid = new String(cidResp.getData(), StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {
        }
        SmartCardService.SignatureVerificationRecord rec = executeSignedChallenge(
                verifyKey, "CARD_INSERT", "Xác thực thẻ khi cắm", cid, withServerKey);
        this.trustedSessionPublicKey = verifyKey;
        this.verifiedWithServerKey = withServerKey;
        this.rsaAuthenticatedSession = true;
        return rec;
    }

    /**
     * Doi chieu & ghim khoa cong khai tu may chu (goi sau khi biet UID cua chu the).
     */
    public SmartCardService.SignatureVerificationRecord pinTrustedServerPublicKey(String expectedServerPubKeyBase64)
            throws SmartCardService.CardException {
        if (expectedServerPubKeyBase64 == null || expectedServerPubKeyBase64.trim().isEmpty()) {
            return null;
        }
        return authenticateCardOnInsert(expectedServerPubKeyBase64);
    }

    /**
     * Xac thuc ky so RSA-1024 truoc moi thao tac tren the (chong trau the & dam bao toan ven thao tac).
     */
    public SmartCardService.SignatureVerificationRecord verifyOperationSignature(
            String actionCode, String actionLabel, String payloadDetail) throws SmartCardService.CardException {
        transport.requireCard();
        PublicKey cardPubKey = getCardRsaPublicKey();
        PublicKey verifyKey = cardPubKey;

        if (trustedSessionPublicKey != null) {
            if (!Arrays.equals(cardPubKey.getEncoded(), trustedSessionPublicKey.getEncoded())) {
                rsaAuthenticatedSession = false;
                throw new SmartCardService.CardException(
                        "CẢNH BÁO GIẢ MẠO: Khóa công khai RSA của thẻ không khớp với phiên đã xác thực! Thao tác '"
                                + actionLabel + "' đã bị chặn.",
                        SmartCardService.SW_RSA_AUTH_FAILED);
            }
            verifyKey = trustedSessionPublicKey;
        } else {
            trustedSessionPublicKey = cardPubKey;
        }

        return executeSignedChallenge(verifyKey, actionCode, actionLabel, payloadDetail, verifiedWithServerKey);
    }

    public boolean verifyCardAuthenticity() throws SmartCardService.CardException {
        return authenticateCardOnInsert(null) != null;
    }

    private SmartCardService.SignatureVerificationRecord executeSignedChallenge(
            PublicKey verifyKey, String actionCode, String actionLabel, String payloadDetail, boolean withServerKey)
            throws SmartCardService.CardException {
        byte[] nonce = new byte[16];
        SECURE_RANDOM.nextBytes(nonce);
        String detail = (payloadDetail == null) ? "" : payloadDetail.trim();
        if (detail.length() > 36) {
            detail = detail.substring(0, 36);
        }
        String rawChallenge = "OP|" + actionCode + "|" + detail + "|" + (System.currentTimeMillis() / 1000L)
                + "|" + toCompactHex(nonce);
        byte[] challengeBytes = rawChallenge.getBytes(StandardCharsets.UTF_8);
        if (challengeBytes.length > 120) {
            challengeBytes = Arrays.copyOf(challengeBytes, 120);
        }

        byte[] sigBytes = signChallenge(challengeBytes);
        boolean valid;
        try {
            Signature verifier = Signature.getInstance("SHA1withRSA");
            verifier.initVerify(verifyKey);
            verifier.update(challengeBytes);
            valid = verifier.verify(sigBytes);
        } catch (Exception e) {
            rsaAuthenticatedSession = false;
            throw new SmartCardService.CardException(
                    "Lỗi xác minh chữ ký số RSA: " + e.getMessage(), SmartCardService.SW_RSA_AUTH_FAILED);
        }

        if (!valid) {
            rsaAuthenticatedSession = false;
            throw new SmartCardService.CardException(
                    "Xác thực chữ ký số RSA THẤT BẠI cho thao tác '" + actionLabel + "'! Thẻ có dấu hiệu bị giả mạo.",
                    SmartCardService.SW_RSA_AUTH_FAILED);
        }

        String sigBase64 = Base64.getEncoder().encodeToString(sigBytes);
        String fp = formatSignatureFingerprint(sigBytes);
        long nowMs = System.currentTimeMillis();

        this.rsaAuthenticatedSession = true;
        this.lastVerifiedAction = actionLabel;
        this.lastVerifiedSignatureBase64 = sigBase64;
        this.lastVerifiedFingerprint = fp;
        this.lastVerifiedTimestampMs = nowMs;
        this.verifiedOperationCount++;

        SmartCardService.SignatureVerificationRecord rec = new SmartCardService.SignatureVerificationRecord(
                actionCode, actionLabel, sigBase64, fp, withServerKey, nowMs, this.verifiedOperationCount);
        transport.log("[RSA VERIFIED #" + this.verifiedOperationCount + "] " + actionLabel + " | sig=" + fp);
        if (signatureAuditListener != null) {
            signatureAuditListener.accept(rec);
        }
        return rec;
    }

    private static String toCompactHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02X", b));
        }
        return sb.toString();
    }

    private static String formatSignatureFingerprint(byte[] sigBytes) {
        if (sigBytes == null || sigBytes.length < 6) {
            return "";
        }
        return String.format("%02X%02X%02X%02X...%02X%02X",
                sigBytes[0], sigBytes[1], sigBytes[2], sigBytes[3],
                sigBytes[sigBytes.length - 2], sigBytes[sigBytes.length - 1]);
    }
}
