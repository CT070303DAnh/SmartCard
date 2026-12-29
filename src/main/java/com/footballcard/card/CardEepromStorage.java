package com.footballcard.card;

import com.footballcard.applet.FootballMemberApplet;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Cum 2 (POS Card): Luu tru ben vung file EEPROM ao (.eeprom dinh dang FBC4)
 * bang co che ghi atomic (*.tmp -> ATOMIC_MOVE) va doc nhanh thong tin cong khai tu dia.
 */
public final class CardEepromStorage {

    private CardEepromStorage() {}

    /**
     * Luu trang thai EEPROM hien tai cua the ao ra o cung (ghi atomic qua file tam).
     */
    public static void persistEeprom(CardTransportSession transport) {
        Path storagePath = transport.getStoragePath();
        if (storagePath == null) {
            return;
        }
        FootballMemberApplet app = transport.resolveMemberApplet();
        if (app == null) {
            return;
        }
        try {
            byte[] snapshot = app.exportEepromSnapshot();
            Path parent = storagePath.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tmp = storagePath.resolveSibling(storagePath.getFileName().toString() + ".tmp");
            Files.write(tmp, snapshot);
            Files.move(tmp, storagePath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ex) {
            // Fallback neu he thong file khong ho tro ATOMIC_MOVE
            try {
                byte[] snapshot = app.exportEepromSnapshot();
                Files.write(storagePath, snapshot);
            } catch (Exception ignored) {
                transport.log("[CẢNH BÁO] Không thể lưu EEPROM thẻ ra ổ cứng: " + ex.getMessage());
            }
        }
    }

    /**
     * Chuyen file luu tru cua the dang cam sang duong dan moi (thong nhat kho data/cards/<cardId>.eeprom).
     */
    public static void migrateStoragePath(CardTransportSession transport, Path newStoragePath, boolean deleteOldFile) {
        if (newStoragePath == null) {
            return;
        }
        Path oldPath = transport.getStoragePath();
        transport.setStoragePath(newStoragePath);
        persistEeprom(transport);
        if (deleteOldFile && oldPath != null
                && !oldPath.toAbsolutePath().equals(newStoragePath.toAbsolutePath())) {
            try {
                Files.deleteIfExists(oldPath);
            } catch (IOException ignored) {
            }
        }
    }

    public static Path getCardFilePath(Path cardsDir, String cardId) {
        String safe = (cardId == null ? "card" : cardId.trim().replaceAll("[^A-Za-z0-9_-]", "_"));
        if (safe.isEmpty()) {
            safe = "card";
        }
        return cardsDir.resolve(safe + ".eeprom");
    }

    /**
     * Doc nhanh Card ID cong khai (khong can PIN) tu 1 file EEPROM tren o cung.
     */
    public static String readCardIdFromDisk(Path eepromPath) {
        if (eepromPath == null || !Files.isRegularFile(eepromPath)) {
            return "";
        }
        try {
            SmartCardService svc = new SmartCardService();
            svc.setStoragePath(eepromPath);
            svc.insertOrReinsertCard();
            String id = svc.getCardId();
            return id == null ? "" : id.trim();
        } catch (Exception ignored) {
            return "";
        }
    }

    /**
     * Doc nhanh thong tin tom tat (so du, diem, trang thai khoa) tu 1 file EEPROM tren o cung.
     */
    public static CardModels.CardSummary readSummaryFromDisk(Path eepromPath) {
        if (eepromPath == null || !Files.isRegularFile(eepromPath)) {
            return null;
        }
        try {
            SmartCardService svc = new SmartCardService();
            svc.setStoragePath(eepromPath);
            svc.insertOrReinsertCard();
            return svc.getSummary();
        } catch (Exception ignored) {
            return null;
        }
    }
}
