package com.footballcard.card;

import com.footballcard.config.EnvConfig;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dich vu nap tien QR tu dong qua PayOS API v2 (dong bo luong thanh toan cua AndroidAdvance):
 * - Chi cho phep tao phien nap tien QR khi da cau hinh day du 3 khoa PayOS trong file moi truong .env.
 * - Tuyet doi KHONG co co che tu xac nhan phia nguoi dung: tien CHI duoc cong vao the sau khi
 *   PayOS xac nhan trang thai "PAID", khop orderCode, amountPaid >= so tien yeu cau va amountRemaining == 0.
 */
public final class TopUpQrService {

    public static final int QR_EXPIRE_MINUTES = 15;
    public static final int MIN_PAYOS_AMOUNT_VND = 2000;
    private static final String PAYOS_API_BASE = "https://api-merchant.payos.vn/v2/payment-requests";
    private static final Path LOCAL_CONFIG_PATH = Paths.get("data", "admin_payment.properties");
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    public static final Map<String, String> SUPPORTED_BANKS = new LinkedHashMap<>();
    static {
        SUPPORTED_BANKS.put("MB", "MB Bank");
        SUPPORTED_BANKS.put("VCB", "Vietcombank");
        SUPPORTED_BANKS.put("TCB", "Techcombank");
        SUPPORTED_BANKS.put("BIDV", "BIDV");
        SUPPORTED_BANKS.put("ICB", "VietinBank");
        SUPPORTED_BANKS.put("ACB", "ACB");
        SUPPORTED_BANKS.put("VPB", "VPBank");
        SUPPORTED_BANKS.put("TPB", "TPBank");
        SUPPORTED_BANKS.put("STB", "Sacombank");
        SUPPORTED_BANKS.put("VIB", "VIB");
    }

    private static final Map<String, String> BIN_TO_BANK_NAME = new LinkedHashMap<>();
    static {
        BIN_TO_BANK_NAME.put("970422", "MB Bank");
        BIN_TO_BANK_NAME.put("970436", "Vietcombank");
        BIN_TO_BANK_NAME.put("970407", "Techcombank");
        BIN_TO_BANK_NAME.put("970418", "BIDV");
        BIN_TO_BANK_NAME.put("970415", "VietinBank");
        BIN_TO_BANK_NAME.put("970416", "ACB");
        BIN_TO_BANK_NAME.put("970432", "VPBank");
        BIN_TO_BANK_NAME.put("970423", "TPBank");
        BIN_TO_BANK_NAME.put("970403", "Sacombank");
        BIN_TO_BANK_NAME.put("970441", "VIB");
        BIN_TO_BANK_NAME.put("970405", "Agribank");
        BIN_TO_BANK_NAME.put("970448", "OCB");
        BIN_TO_BANK_NAME.put("970426", "MSB");
        BIN_TO_BANK_NAME.put("970437", "HDBank");
        BIN_TO_BANK_NAME.put("970443", "SHB");
    }

    private TopUpQrService() {}

    public static class TopUpQrException extends Exception {
        public TopUpQrException(String message) {
            super(message);
        }

        public TopUpQrException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    public static class AdminPaymentConfig {
        public String bankId = "MB";
        public String bankName = "MB Bank";
        public String accountNumber = "0912345678";
        public String accountName = "ADMIN SAN BONG";
        public String payosClientId = "";
        public String payosApiKey = "";
        public String payosChecksumKey = "";
        public String payosReturnUrl = "https://pay.payos.vn/web/return";
        public String payosCancelUrl = "https://pay.payos.vn/web/cancel";

        public boolean hasPayOsCredentials() {
            return notBlank(payosClientId) && notBlank(payosApiKey) && notBlank(payosChecksumKey);
        }
    }

    public static class TopUpQrSession {
        public boolean payosLiveMode;
        public long orderCode;
        public String paymentLinkId;
        public String transferRef;
        public String description;
        public int amountVnd;
        public String bankId;
        public String bankName;
        public String accountNumber;
        public String accountName;
        public String qrImageUrl;
        public String qrRawData;
        public String checkoutUrl;
        public long expiresAtMs;
        public String status; // PENDING, PAID, CANCELLED, EXPIRED
    }

    /**
     * Ket qua doi soat giao dich truc tiep tu may chu PayOS (GET /v2/payment-requests/{orderCode}).
     */
    public static class PaymentVerificationResult {
        public String apiCode = "";
        public String status = "UNKNOWN"; // PENDING, PROCESSING, PAID, CANCELLED, EXPIRED, UNKNOWN
        public long orderCode = -1L;
        public int amount = 0;
        public int amountPaid = 0;
        public int amountRemaining = 0;
        public String transactionRef = "";
        public String transactionDateTime = "";
        public String message = "";

        /**
         * Chi tra ve true khi PayOS xac nhan thanh cong ("00"), trang thai PAID,
         * khop dung orderCode, so tien da nhan >= so tien yeu cau va khong con so tien thieu.
         */
        public boolean isBankConfirmedPaid(long expectedOrderCode, int expectedAmountVnd) {
            return "00".equals(apiCode)
                    && "PAID".equalsIgnoreCase(status)
                    && orderCode == expectedOrderCode
                    && expectedAmountVnd > 0
                    && amountPaid >= expectedAmountVnd
                    && amountRemaining <= 0;
        }
    }

    public static AdminPaymentConfig loadConfig(Map<String, String> cloudBankInfo) {
        EnvConfig.reload();
        AdminPaymentConfig cfg = new AdminPaymentConfig();

        // 1. Lay gia tri mac dinh tai khoan ngan hang tu file moi truong .env (neu co)
        cfg.bankId = EnvConfig.get(EnvConfig.KEY_ADMIN_BANK_ID, cfg.bankId);
        cfg.bankName = EnvConfig.get(EnvConfig.KEY_ADMIN_BANK_NAME, cfg.bankName);
        cfg.accountNumber = EnvConfig.get(EnvConfig.KEY_ADMIN_BANK_ACCOUNT_NUMBER, cfg.accountNumber);
        cfg.accountName = EnvConfig.get(EnvConfig.KEY_ADMIN_BANK_ACCOUNT_NAME, cfg.accountName);

        // 2. Lay gia tri tai khoan ngan hang tu Firestore (neu co)
        if (cloudBankInfo != null && !cloudBankInfo.isEmpty()) {
            if (notBlank(cloudBankInfo.get("bankName"))) {
                cfg.bankName = cloudBankInfo.get("bankName").trim();
                cfg.bankId = resolveBankId(cloudBankInfo.get("bankId"), cfg.bankName);
            } else if (notBlank(cloudBankInfo.get("bankId"))) {
                cfg.bankId = cloudBankInfo.get("bankId").trim();
                cfg.bankName = SUPPORTED_BANKS.getOrDefault(cfg.bankId, cfg.bankId);
            }
            if (notBlank(cloudBankInfo.get("accountNumber"))) {
                cfg.accountNumber = cloudBankInfo.get("accountNumber").trim();
            }
            if (notBlank(cloudBankInfo.get("accountName"))) {
                cfg.accountName = cloudBankInfo.get("accountName").trim();
            }
        }

        // 3. Doc thong tin ngan hang (khong bao gom khoa bi mat) tu file cau hinh cuc bo
        if (Files.isRegularFile(LOCAL_CONFIG_PATH)) {
            Properties props = new Properties();
            try (InputStream in = Files.newInputStream(LOCAL_CONFIG_PATH)) {
                props.load(in);
                if (notBlank(props.getProperty("bankId"))) cfg.bankId = props.getProperty("bankId").trim();
                if (notBlank(props.getProperty("bankName"))) cfg.bankName = props.getProperty("bankName").trim();
                if (notBlank(props.getProperty("accountNumber"))) cfg.accountNumber = props.getProperty("accountNumber").trim();
                if (notBlank(props.getProperty("accountName"))) cfg.accountName = props.getProperty("accountName").trim();
            } catch (Exception ignored) {
            }
        }

        // 4. Khoa PayOS CHI doc tu file moi truong (.env / OS env) — khong luu trong properties/Firestore
        cfg.payosClientId = EnvConfig.get(EnvConfig.KEY_PAYOS_CLIENT_ID, "");
        cfg.payosApiKey = EnvConfig.get(EnvConfig.KEY_PAYOS_API_KEY, "");
        cfg.payosChecksumKey = EnvConfig.get(EnvConfig.KEY_PAYOS_CHECKSUM_KEY, "");
        cfg.payosReturnUrl = EnvConfig.get(EnvConfig.KEY_PAYOS_RETURN_URL, cfg.payosReturnUrl);
        cfg.payosCancelUrl = EnvConfig.get(EnvConfig.KEY_PAYOS_CANCEL_URL, cfg.payosCancelUrl);

        cfg.bankId = resolveBankId(cfg.bankId, cfg.bankName);
        return cfg;
    }

    public static void saveLocalConfig(AdminPaymentConfig cfg) throws IOException {
        if (cfg == null) return;
        Path parent = LOCAL_CONFIG_PATH.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        // Chi luu thong tin ngan hang cong khai vao data/admin_payment.properties
        Properties props = new Properties();
        props.setProperty("bankId", safe(cfg.bankId, "MB"));
        props.setProperty("bankName", safe(cfg.bankName, "MB Bank"));
        props.setProperty("accountNumber", safe(cfg.accountNumber, ""));
        props.setProperty("accountName", safe(cfg.accountName, ""));
        try (OutputStream out = Files.newOutputStream(LOCAL_CONFIG_PATH)) {
            props.store(out, "Admin Payment Bank Configuration (PayOS secrets are stored in .env)");
        }

        // Luu khoa PayOS va thong tin ngan hang mac dinh vao file moi truong .env
        Map<String, String> envUpdates = new LinkedHashMap<>();
        envUpdates.put(EnvConfig.KEY_PAYOS_CLIENT_ID, cfg.payosClientId == null ? "" : cfg.payosClientId.trim());
        envUpdates.put(EnvConfig.KEY_PAYOS_API_KEY, cfg.payosApiKey == null ? "" : cfg.payosApiKey.trim());
        envUpdates.put(EnvConfig.KEY_PAYOS_CHECKSUM_KEY, cfg.payosChecksumKey == null ? "" : cfg.payosChecksumKey.trim());
        envUpdates.put(EnvConfig.KEY_ADMIN_BANK_ID, safe(cfg.bankId, "MB"));
        envUpdates.put(EnvConfig.KEY_ADMIN_BANK_NAME, safe(cfg.bankName, "MB Bank"));
        envUpdates.put(EnvConfig.KEY_ADMIN_BANK_ACCOUNT_NUMBER, safe(cfg.accountNumber, ""));
        envUpdates.put(EnvConfig.KEY_ADMIN_BANK_ACCOUNT_NAME, safe(cfg.accountName, ""));
        EnvConfig.updateKeys(envUpdates);
    }

    /**
     * Tao phien nap tien QR qua PayOS API v2 (BAT BUOC doi soat giao dich ngan hang that):
     * - Tu choi neu chua cau hinh du 3 khoa PayOS trong .env (khong fallback sang QR tu xac nhan).
     * - Tu choi neu so tien < 2.000 VND (gioi han toi thieu cua PayOS).
     * - Kiem tra khop orderCode, amount va ma qrCode tra ve tu PayOS.
     */
    public static TopUpQrSession createVerifiedPayOsSession(
            AdminPaymentConfig cfg, String cardId, int amountVnd) throws TopUpQrException {
        if (cfg == null || !cfg.hasPayOsCredentials()) {
            throw new TopUpQrException(
                    "Chưa cấu hình đầy đủ 3 khóa PayOS (PAYOS_CLIENT_ID, PAYOS_API_KEY, PAYOS_CHECKSUM_KEY) trong file .env!\n"
                    + "Để chống gian lận (chỉ cộng tiền sau khi ngân hàng Admin thực nhận tiền), chức năng quét QR yêu cầu bật PayOS Live.\n"
                    + "Đường dẫn file .env: " + EnvConfig.getActiveEnvFilePath().toAbsolutePath() + "\n"
                    + "Hoặc vui lòng nhờ Admin nạp tiền trực tiếp ở Tab Quản trị.");
        }
        if (amountVnd < MIN_PAYOS_AMOUNT_VND) {
            throw new TopUpQrException("Số tiền nạp qua mã QR PayOS tối thiểu là "
                    + String.format("%,d", MIN_PAYOS_AMOUNT_VND).replace(',', '.') + " VND!");
        }

        String safeCard = sanitizeAscii(cardId == null || cardId.trim().isEmpty() ? "CARD" : cardId);
        String randomCode = randomRef6();
        String ref = "NAP" + randomCode;
        // PayOS gioi han description <= 25 ky tu
        String desc = ("NAP " + safeCard + " " + randomCode);
        if (desc.length() > 25) {
            desc = ("NAP " + randomCode + " " + safeCard);
            if (desc.length() > 25) {
                desc = desc.substring(0, 25);
            }
        }

        long nowMs = System.currentTimeMillis();
        long expiresAtMs = nowMs + (QR_EXPIRE_MINUTES * 60_000L);
        long orderCode = Long.parseLong(String.valueOf(nowMs / 1000L) + String.format("%03d", RANDOM.nextInt(1000)));

        try {
            String returnUrl = safe(cfg.payosReturnUrl, "https://pay.payos.vn/web/return");
            String cancelUrl = safe(cfg.payosCancelUrl, "https://pay.payos.vn/web/cancel");
            String sigData = "amount=" + amountVnd
                    + "&cancelUrl=" + cancelUrl
                    + "&description=" + desc
                    + "&orderCode=" + orderCode
                    + "&returnUrl=" + returnUrl;
            String signature = hmacSha256Hex(cfg.payosChecksumKey, sigData);

            String body = "{"
                    + "\"orderCode\":" + orderCode + ","
                    + "\"amount\":" + amountVnd + ","
                    + "\"description\":\"" + jsonEscape(desc) + "\","
                    + "\"returnUrl\":\"" + jsonEscape(returnUrl) + "\","
                    + "\"cancelUrl\":\"" + jsonEscape(cancelUrl) + "\","
                    + "\"expiredAt\":" + (expiresAtMs / 1000L) + ","
                    + "\"signature\":\"" + signature + "\""
                    + "}";

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(PAYOS_API_BASE))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .header("x-client-id", cfg.payosClientId)
                    .header("x-api-key", cfg.payosApiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            String json = resp.body() == null ? "" : resp.body();
            if (resp.statusCode() < 200 || resp.statusCode() >= 300) {
                String apiDesc = extractJsonString(json, "desc");
                throw new TopUpQrException("PayOS từ chối tạo mã QR (HTTP " + resp.statusCode()
                        + (notBlank(apiDesc) ? " — " + apiDesc : "") + "). Kiểm tra lại khóa PayOS trong file .env!");
            }

            String code = extractJsonString(json, "code");
            if (!"00".equals(code)) {
                String apiDesc = extractJsonString(json, "desc");
                throw new TopUpQrException("Không thể tạo mã QR PayOS (mã " + safe(code, "?")
                        + (notBlank(apiDesc) ? ": " + apiDesc : "") + ").");
            }

            long respOrderCode = extractJsonLong(json, "orderCode", -1L);
            int respAmount = extractJsonInt(json, "amount", -1);
            String qrRaw = extractJsonString(json, "qrCode");
            if (respOrderCode != orderCode || respAmount != amountVnd || !notBlank(qrRaw)) {
                throw new TopUpQrException("Dữ liệu mã QR trả về từ PayOS không khớp hoặc không hợp lệ!");
            }

            TopUpQrSession s = new TopUpQrSession();
            s.payosLiveMode = true;
            s.orderCode = orderCode;
            s.paymentLinkId = extractJsonString(json, "paymentLinkId");
            s.transferRef = ref;
            s.description = safe(extractJsonString(json, "description"), desc);
            s.amountVnd = amountVnd;
            s.accountNumber = safe(extractJsonString(json, "accountNumber"), cfg.accountNumber);
            s.accountName = safe(extractJsonString(json, "accountName"), cfg.accountName);
            String bin = extractJsonString(json, "bin");
            s.bankId = notBlank(bin) ? bin : resolveBankId(cfg.bankId, cfg.bankName);
            s.bankName = resolveBankNameByBin(bin, cfg.bankName);
            s.qrRawData = qrRaw;
            s.checkoutUrl = extractJsonString(json, "checkoutUrl");
            s.qrImageUrl = buildVietQrUrl(s.bankId, s.accountNumber, s.amountVnd, s.description, s.accountName);
            s.expiresAtMs = expiresAtMs;
            s.status = safe(extractJsonString(json, "status"), "PENDING").toUpperCase(Locale.ROOT);
            return s;
        } catch (TopUpQrException e) {
            throw e;
        } catch (Exception e) {
            throw new TopUpQrException("Không kết nối được tới máy chủ PayOS: " + e.getMessage(), e);
        }
    }

    /**
     * Doi soat truc tiep trang thai giao dich tu may chu PayOS API v2 (GET /v2/payment-requests/{orderCode}).
     * Dung de xac nhan tien that da vao tai khoan ngan hang cua Admin truoc khi cong vao the.
     */
    public static PaymentVerificationResult verifyPayOsPayment(AdminPaymentConfig cfg, long orderCode) {
        PaymentVerificationResult fallback = new PaymentVerificationResult();
        fallback.orderCode = orderCode;
        fallback.status = "UNKNOWN";
        if (cfg == null || !cfg.hasPayOsCredentials()) {
            fallback.message = "Thiếu cấu hình khóa PayOS";
            return fallback;
        }
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(PAYOS_API_BASE + "/" + orderCode))
                    .timeout(Duration.ofSeconds(8))
                    .header("x-client-id", cfg.payosClientId)
                    .header("x-api-key", cfg.payosApiKey)
                    .GET()
                    .build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                return parsePayOsStatusResponse(resp.body());
            }
            fallback.message = "PayOS HTTP " + resp.statusCode();
        } catch (Exception ex) {
            fallback.message = "Lỗi kết nối PayOS: " + ex.getMessage();
        }
        return fallback;
    }

    /**
     * Phan tich JSON phan hoi tu PayOS GET /v2/payment-requests/{orderCode}.
     */
    public static PaymentVerificationResult parsePayOsStatusResponse(String json) {
        PaymentVerificationResult res = new PaymentVerificationResult();
        if (json == null || json.trim().isEmpty()) {
            res.status = "UNKNOWN";
            res.message = "Phản hồi rỗng từ PayOS";
            return res;
        }
        res.apiCode = extractJsonString(json, "code");
        res.message = extractJsonString(json, "desc");
        if (!"00".equals(res.apiCode)) {
            res.status = "ERROR";
            return res;
        }
        res.status = safe(extractJsonString(json, "status"), "UNKNOWN").toUpperCase(Locale.ROOT);
        res.orderCode = extractJsonLong(json, "orderCode", -1L);
        res.amount = extractJsonInt(json, "amount", 0);
        res.amountPaid = extractJsonInt(json, "amountPaid", 0);
        res.amountRemaining = extractJsonInt(json, "amountRemaining", Math.max(0, res.amount - res.amountPaid));
        res.transactionRef = extractJsonString(json, "reference");
        res.transactionDateTime = extractJsonString(json, "transactionDateTime");
        return res;
    }

    /**
     * Huy ma thanh toan PayOS dang cho khi nguoi dung dong/huy hop thoai QR (tranh thanh toan nham sau khi huy).
     */
    public static boolean cancelPayOsOrder(AdminPaymentConfig cfg, long orderCode, String reason) {
        if (cfg == null || !cfg.hasPayOsCredentials() || orderCode <= 0) {
            return false;
        }
        try {
            String safeReason = safe(reason, "Nguoi dung huy giao dich nap the tai quay POS");
            String body = "{\"cancellationReason\":\"" + jsonEscape(safeReason) + "\"}";
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(PAYOS_API_BASE + "/" + orderCode + "/cancel"))
                    .timeout(Duration.ofSeconds(6))
                    .header("Content-Type", "application/json")
                    .header("x-client-id", cfg.payosClientId)
                    .header("x-api-key", cfg.payosApiKey)
                    .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            return resp.statusCode() >= 200 && resp.statusCode() < 300
                    && "00".equals(extractJsonString(resp.body(), "code"));
        } catch (Exception ignored) {
            return false;
        }
    }

    public static String buildVietQrUrl(
            String bankId, String accountNumber, int amountVnd, String description, String accountName) {
        String b = urlEncode(safe(bankId, "MB"));
        String acc = urlEncode(safe(accountNumber, "0912345678"));
        String info = urlEncode(safe(description, "NAP THE"));
        String name = urlEncode(safe(accountName, "ADMIN SAN BONG"));
        return "https://img.vietqr.io/image/" + b + "-" + acc + "-compact2.png"
                + "?amount=" + amountVnd + "&addInfo=" + info + "&accountName=" + name;
    }

    /**
     * Tai anh QR chinh xac tu chuoi EMVCo PayOS (uu tien 1: qrRawData cua PayOS de khop tuyet doi giao dich).
     * Tra ve null neu khong tai duoc anh QR that (tuyet doi KHONG ve ma QR gia mo phong).
     */
    public static BufferedImage fetchScannablePayOsQrImage(TopUpQrSession session, int size) {
        if (session == null) {
            return null;
        }
        int dim = Math.max(220, size);
        // Uu tien 1: Ma hoa truc tiep chuoi EMVCo qrCode chinh thuc do PayOS cap
        if (notBlank(session.qrRawData)) {
            String qrServerUrl = "https://api.qrserver.com/v1/create-qr-code/?size=" + dim + "x" + dim
                    + "&ecc=M&margin=8&data=" + urlEncode(session.qrRawData);
            BufferedImage img = downloadImage(qrServerUrl);
            if (img != null) {
                return img;
            }
            String quickChartUrl = "https://quickchart.io/qr?size=" + dim
                    + "&ecLevel=M&margin=2&text=" + urlEncode(session.qrRawData);
            img = downloadImage(quickChartUrl);
            if (img != null) {
                return img;
            }
        }
        // Uu tien 2: Anh VietQR theo dung BIN, STK, so tien va noi dung PayOS cap
        if (notBlank(session.qrImageUrl)) {
            return downloadImage(session.qrImageUrl);
        }
        return null;
    }

    private static BufferedImage downloadImage(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(8))
                    .header("User-Agent", "FootballMemberSmartCard/1.0")
                    .GET()
                    .build();
            HttpResponse<InputStream> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                try (InputStream in = resp.body()) {
                    return ImageIO.read(in);
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static String resolveBankNameByBin(String bin, String fallbackName) {
        if (notBlank(bin)) {
            String matched = BIN_TO_BANK_NAME.get(bin.trim());
            if (matched != null) {
                return matched;
            }
        }
        return safe(fallbackName, "Ngân hàng liên kết PayOS");
    }

    public static String resolveBankId(String bankId, String bankName) {
        if (notBlank(bankId) && SUPPORTED_BANKS.containsKey(bankId.trim().toUpperCase(Locale.ROOT))) {
            return bankId.trim().toUpperCase(Locale.ROOT);
        }
        String bn = (bankName == null ? "" : bankName).toLowerCase(Locale.ROOT);
        if (bn.contains("vietcombank") || bn.contains("vcb")) return "VCB";
        if (bn.contains("techcombank") || bn.contains("tcb")) return "TCB";
        if (bn.contains("bidv")) return "BIDV";
        if (bn.contains("vietin") || bn.contains("icb")) return "ICB";
        if (bn.contains("acb")) return "ACB";
        if (bn.contains("vpbank") || bn.contains("vpb")) return "VPB";
        if (bn.contains("tpbank") || bn.contains("tpb")) return "TPB";
        if (bn.contains("sacom") || bn.contains("stb")) return "STB";
        if (bn.contains("vib")) return "VIB";
        return "MB";
    }

    public static String hmacSha256Hex(String key, String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        byte[] hash = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static String extractJsonString(String json, String field) {
        if (json == null || field == null) return "";
        Pattern p = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"");
        Matcher m = p.matcher(json);
        if (m.find()) {
            return m.group(1).replace("\\\"", "\"").replace("\\\\", "\\").replace("\\/", "/");
        }
        return "";
    }

    private static long extractJsonLong(String json, String field, long defaultValue) {
        if (json == null || field == null) return defaultValue;
        Pattern p = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*(-?\\d+)");
        Matcher m = p.matcher(json);
        if (m.find()) {
            try {
                return Long.parseLong(m.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return defaultValue;
    }

    private static int extractJsonInt(String json, String field, int defaultValue) {
        long val = extractJsonLong(json, field, defaultValue);
        if (val < Integer.MIN_VALUE || val > Integer.MAX_VALUE) {
            return defaultValue;
        }
        return (int) val;
    }

    private static String sanitizeAscii(String input) {
        if (input == null) return "";
        String norm = Normalizer.normalize(input, Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "")
                .replace('đ', 'd').replace('Đ', 'D');
        return norm.replaceAll("[^A-Za-z0-9\\s-]", "").trim().replaceAll("\\s+", " ");
    }

    private static String randomRef6() {
        String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        StringBuilder sb = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            sb.append(chars.charAt(RANDOM.nextInt(chars.length())));
        }
        return sb.toString();
    }

    private static String urlEncode(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static String jsonEscape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static boolean notBlank(String s) {
        return s != null && !s.trim().isEmpty();
    }

    private static String safe(String s, String fallback) {
        return notBlank(s) ? s.trim() : fallback;
    }
}
