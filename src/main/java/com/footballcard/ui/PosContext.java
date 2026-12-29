package com.footballcard.ui;

import com.footballcard.card.CardModels;
import com.footballcard.card.SmartCardService;
import com.footballcard.firebase.FirebaseSyncService;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.NumberFormat;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Set;

/**
 * Ngu canh ung dung dung chung (Shared UI Context / Mediator) ket noi MainFrame,
 * cac Panel/Tab va cac Hop thoai Modal ma khong tao phu thuoc vong.
 */
public interface PosContext {

    Path ADMIN_CARDS_DIR = Paths.get("data", "cards");
    DateTimeFormatter RSA_TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    // ===== DICH VU & TRANG THAI DUNG CHUNG =====
    JFrame getOwnerFrame();
    SmartCardService getCardService();
    FirebaseSyncService getFirebaseService();
    NumberFormat getVndFormat();
    CardModels.MemberInfo getCurrentMember();
    void setCurrentMember(CardModels.MemberInfo member);
    boolean isAdminMode();
    String getActiveCardIdFallback();
    String getActiveFirebaseUidFallback();
    Set<Long> getCreditedPayOsOrders();

    // ===== DIEU PHOI VONG DOI THE & GIAO DIEN =====
    void onInsertCard();
    void onQuickVerifyPin();
    void onQuickVerifyPin(String dialogTitle);
    void doVerifyPin(String pin);
    void onEjectCard();
    void onManualRefreshCard();
    void onLockCard();
    void onReconnectFirebase();
    void onToggleAdminMode();
    boolean authenticateInsertedCardWithRsa();
    boolean ensureCardNotReportedLostOnCloud();
    void refreshCardSummary();
    void updateCardAndPinBadges();
    void syncCardStateToFirebase(boolean includePubKey);
    void syncAdminRowFromCurrentCard();
    void loadBookingsSilently();
    void selectTabByIndex(int index);
    void onHolderIdentityUpdated(String cardId, String fullName);
    void onAvatarVisualUpdated(byte[] avatarBytes);
    void syncPinPukFieldsAfterFirstLogin(String newPin, String newPuk);
    void onAdminEditedInsertedCardProfile(CardModels.MemberInfo updated, byte[] avatarBytes, boolean avatarModified);
    void loadAdminCardFileToPos(Path cardFile, String cardId);
    void clearTopUpAmountInput();

    default void showError(String msg) {
        JOptionPane.showMessageDialog(getOwnerFrame(), msg, "Thông báo", JOptionPane.ERROR_MESSAGE);
    }

    // ===== HAM TIEN ICH DUNG CHUNG =====

    static String safeFieldValue(String val, String fallback) {
        return (val != null && !val.trim().isEmpty()) ? val.trim() : fallback;
    }

    static int parseVndAmount(String raw) {
        if (raw == null) {
            throw new NumberFormatException("empty");
        }
        String cleaned = raw.trim().replace(".", "").replace(",", "").replace(" ", "");
        if (cleaned.isEmpty()) {
            throw new NumberFormatException("empty");
        }
        return Integer.parseInt(cleaned);
    }

    static void copyToClipboard(String text, JButton triggerBtn) {
        try {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            if (triggerBtn != null) {
                String old = triggerBtn.getText();
                triggerBtn.setText("Đã chép");
                Timer reset = new Timer(1200, e -> triggerBtn.setText(old));
                reset.setRepeats(false);
                reset.start();
            }
        } catch (Exception ignored) {
        }
    }

    static Path resolveLocalCardFile(String cardId) {
        if (cardId == null || cardId.trim().isEmpty()) {
            return null;
        }
        Path managed = SmartCardService.getCardFilePath(ADMIN_CARDS_DIR, cardId);
        if (Files.isRegularFile(managed)) {
            return managed;
        }
        Path defaultCard = Paths.get("data", "virtual_card.eeprom");
        if (Files.isRegularFile(defaultCard)) {
            String defaultId = SmartCardService.readCardIdFromDisk(defaultCard);
            if (defaultId != null && defaultId.equalsIgnoreCase(cardId.trim())) {
                return defaultCard;
            }
        }
        return managed;
    }

    static boolean isCardCurrentlyInserted(SmartCardService cardService, String cardId) {
        if (cardId == null || cardId.trim().isEmpty() || !cardService.isCardInserted()) {
            return false;
        }
        try {
            String activeId = cardService.getCardId();
            return activeId != null && activeId.equalsIgnoreCase(cardId.trim());
        } catch (Exception ignored) {
            return false;
        }
    }
}
