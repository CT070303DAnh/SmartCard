package com.footballcard.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Quan ly bien moi truong tu file .env va bien moi truong he dieu hanh (OS env)
 * cho SmartCard POS (mat khau Admin, khoa PayOS, tai khoan ngan hang mac dinh).
 *
 * Thu tu uu tien doc gia tri:
 * 1. Gia tri khong rong trong file .env (co the reload truc tiep khong can khoi dong lai)
 * 2. Bien moi truong he dieu hanh (System.getenv)
 * 3. Java System Property (-DKEY=VALUE)
 * 4. Gia tri mac dinh (defaultValue)
 */
public final class EnvConfig {

    public static final String KEY_ADMIN_PASSCODE = "ADMIN_PASSCODE";
    public static final String KEY_PAYOS_CLIENT_ID = "PAYOS_CLIENT_ID";
    public static final String KEY_PAYOS_API_KEY = "PAYOS_API_KEY";
    public static final String KEY_PAYOS_CHECKSUM_KEY = "PAYOS_CHECKSUM_KEY";
    public static final String KEY_PAYOS_RETURN_URL = "PAYOS_RETURN_URL";
    public static final String KEY_PAYOS_CANCEL_URL = "PAYOS_CANCEL_URL";
    public static final String KEY_ADMIN_BANK_ID = "ADMIN_BANK_ID";
    public static final String KEY_ADMIN_BANK_NAME = "ADMIN_BANK_NAME";
    public static final String KEY_ADMIN_BANK_ACCOUNT_NUMBER = "ADMIN_BANK_ACCOUNT_NUMBER";
    public static final String KEY_ADMIN_BANK_ACCOUNT_NAME = "ADMIN_BANK_ACCOUNT_NAME";

    private static volatile Path customEnvPath = null;
    private static volatile Map<String, String> cachedValues = null;
    private static volatile Path cachedSourcePath = null;
    private static volatile long cachedLastModified = -1L;

    private EnvConfig() {}

    /**
     * Chi dinh duong dan file .env tuy chinh (chu yeu dung cho unit test hoac chay da moi truong).
     * Truyen null de quay ve che do tu dong tim file .env.
     */
    public static synchronized void setCustomEnvPath(Path path) {
        customEnvPath = path;
        cachedValues = null;
        cachedSourcePath = null;
        cachedLastModified = -1L;
    }

    /**
     * Buoc doc lai file .env o lan truy van ke tiep.
     */
    public static synchronized void reload() {
        cachedValues = null;
        cachedLastModified = -1L;
    }

    /**
     * Xac dinh duong dan file .env dang hoat dong.
     */
    public static Path getActiveEnvFilePath() {
        if (customEnvPath != null) {
            return customEnvPath;
        }
        String propPath = System.getProperty("smartcard.env.path");
        if (notBlank(propPath)) {
            return Paths.get(propPath.trim());
        }
        String envPath = System.getenv("SMARTCARD_ENV_PATH");
        if (notBlank(envPath)) {
            return Paths.get(envPath.trim());
        }

        // Tu dong tim .env o thu muc hien tai hoac thu muc SmartCard/
        Path direct = Paths.get(".env");
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        Path subSmartCard = Paths.get("SmartCard", ".env");
        if (Files.isRegularFile(subSmartCard)) {
            return subSmartCard;
        }
        // Neu chua ton tai .env: uu tien tao trong SmartCard/.env neu dang chay tu thu muc cha
        if (Files.isDirectory(Paths.get("SmartCard")) && Files.isRegularFile(Paths.get("SmartCard", "pom.xml"))) {
            return subSmartCard;
        }
        return direct;
    }

    /**
     * Doc gia tri cau hinh theo key (uu tien .env -> OS env -> System property -> defaultValue).
     */
    public static String get(String key, String defaultValue) {
        if (key == null || key.trim().isEmpty()) {
            return defaultValue;
        }
        String k = key.trim();
        Map<String, String> fileMap = loadEnvFileCached();
        String fromFile = fileMap.get(k);
        if (notBlank(fromFile)) {
            return fromFile.trim();
        }
        // Khi dang chay voi customEnvPath (unit test co lap), khong roi xuong OS env neu test muon kiem tra file trong
        if (customEnvPath == null) {
            String fromOs = System.getenv(k);
            if (notBlank(fromOs)) {
                return fromOs.trim();
            }
            String fromProp = System.getProperty(k);
            if (notBlank(fromProp)) {
                return fromProp.trim();
            }
        }
        return defaultValue;
    }

    public static String get(String key) {
        return get(key, "");
    }

    /**
     * Kiem tra mat khau Admin (ADMIN_PASSCODE) da duoc cau hinh hay chua.
     */
    public static boolean isAdminPasscodeConfigured() {
        return notBlank(get(KEY_ADMIN_PASSCODE, ""));
    }

    /**
     * Xac minh mat khau Admin nhap vao bang so sanh hang so thoi gian (chong timing attack).
     */
    public static boolean verifyAdminPasscode(String enteredPasscode) {
        String expected = get(KEY_ADMIN_PASSCODE, "");
        if (!notBlank(expected) || enteredPasscode == null) {
            return false;
        }
        byte[] a = expected.getBytes(StandardCharsets.UTF_8);
        byte[] b = enteredPasscode.getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(a, b);
    }

    /**
     * Cap nhat cac khoa vao file .env hien tai (giu nguyen comment va cac dong khac).
     */
    public static synchronized void updateKeys(Map<String, String> updates) throws IOException {
        updateKeys(getActiveEnvFilePath(), updates);
    }

    public static synchronized void updateKeys(Path envPath, Map<String, String> updates) throws IOException {
        if (envPath == null || updates == null || updates.isEmpty()) {
            return;
        }
        Path absPath = envPath.toAbsolutePath();
        Path parent = absPath.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        List<String> lines = new ArrayList<>();
        if (Files.isRegularFile(absPath)) {
            lines.addAll(Files.readAllLines(absPath, StandardCharsets.UTF_8));
        } else {
            lines.add("# Football Member SmartCard POS — File cau hinh moi truong (.env)");
            lines.add("# Khong commit file nay len Git (da duoc bo qua trong .gitignore)");
            lines.add("");
        }

        Set<String> updatedKeys = new LinkedHashSet<>();
        for (int i = 0; i < lines.size(); i++) {
            String rawLine = lines.get(i);
            String parsedKey = extractKeyFromLine(rawLine);
            if (parsedKey != null && updates.containsKey(parsedKey)) {
                String newVal = updates.get(parsedKey);
                lines.set(i, parsedKey + "=" + formatEnvValue(newVal));
                updatedKeys.add(parsedKey);
            }
        }

        for (Map.Entry<String, String> entry : updates.entrySet()) {
            if (!updatedKeys.contains(entry.getKey())) {
                lines.add(entry.getKey() + "=" + formatEnvValue(entry.getValue()));
            }
        }

        String content = String.join(System.lineSeparator(), lines) + System.lineSeparator();
        Files.writeString(absPath, content, StandardCharsets.UTF_8);
        reload();
    }

    private static synchronized Map<String, String> loadEnvFileCached() {
        Path path = getActiveEnvFilePath();
        if (path == null || !Files.isRegularFile(path)) {
            cachedValues = Collections.emptyMap();
            cachedSourcePath = path;
            cachedLastModified = -1L;
            return cachedValues;
        }
        try {
            long mtime = Files.getLastModifiedTime(path).toMillis();
            if (cachedValues != null && path.equals(cachedSourcePath) && mtime == cachedLastModified) {
                return cachedValues;
            }
            Map<String, String> parsed = parseEnvFile(path);
            cachedValues = parsed;
            cachedSourcePath = path;
            cachedLastModified = mtime;
            return parsed;
        } catch (IOException e) {
            return cachedValues != null ? cachedValues : Collections.emptyMap();
        }
    }

    public static Map<String, String> parseEnvFile(Path path) throws IOException {
        Map<String, String> map = new LinkedHashMap<>();
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        for (String line : lines) {
            if (line == null) continue;
            String trimmed = stripBom(line).trim();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            if (trimmed.startsWith("export ")) {
                trimmed = trimmed.substring(7).trim();
            }
            int eq = trimmed.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = trimmed.substring(0, eq).trim();
            String rawVal = trimmed.substring(eq + 1).trim();
            map.put(key, unquoteEnvValue(rawVal));
        }
        return map;
    }

    private static String extractKeyFromLine(String line) {
        if (line == null) return null;
        String trimmed = stripBom(line).trim();
        if (trimmed.isEmpty() || trimmed.startsWith("#")) {
            return null;
        }
        if (trimmed.startsWith("export ")) {
            trimmed = trimmed.substring(7).trim();
        }
        int eq = trimmed.indexOf('=');
        if (eq <= 0) {
            return null;
        }
        return trimmed.substring(0, eq).trim();
    }

    private static String unquoteEnvValue(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        if (raw.length() >= 2 && raw.startsWith("\"") && raw.endsWith("\"")) {
            String inner = raw.substring(1, raw.length() - 1);
            return inner.replace("\\\"", "\"").replace("\\n", "\n").replace("\\\\", "\\");
        }
        if (raw.length() >= 2 && raw.startsWith("'") && raw.endsWith("'")) {
            return raw.substring(1, raw.length() - 1);
        }
        // Cat inline comment "VALUE # comment" neu khong nam trong ngoac kep
        int commentIdx = raw.indexOf(" #");
        if (commentIdx >= 0) {
            return raw.substring(0, commentIdx).trim();
        }
        return raw;
    }

    private static String formatEnvValue(String val) {
        if (val == null || val.isEmpty()) {
            return "";
        }
        if (val.contains(" ") || val.contains("#") || val.contains("\"") || val.contains("'")) {
            return "\"" + val.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        }
        return val;
    }

    private static String stripBom(String s) {
        if (s != null && !s.isEmpty() && s.charAt(0) == '\uFEFF') {
            return s.substring(1);
        }
        return s;
    }

    private static boolean notBlank(String s) {
        return s != null && !s.trim().isEmpty();
    }
}
