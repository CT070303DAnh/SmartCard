package com.footballcard.ui;

import com.footballcard.card.CardModels;
import com.footballcard.card.SmartCardService;
import com.footballcard.card.TopUpQrService;
import com.footballcard.config.EnvConfig;
import com.footballcard.firebase.FirebaseSyncService;
import com.footballcard.ui.components.CardVisualPanel;
import com.footballcard.ui.components.TopBarPanel;
import com.footballcard.ui.dialogs.FirstLoginPinPukDialog;
import com.footballcard.ui.dialogs.TopUpQrPayOsDialog;
import com.footballcard.ui.tabs.AdminTab;
import com.footballcard.ui.tabs.BookingsTab;
import com.footballcard.ui.tabs.FinanceTab;
import com.footballcard.ui.tabs.MemberProfileTab;
import com.footballcard.ui.tabs.RewardsTab;
import com.footballcard.ui.tabs.SecurityTab;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.event.AncestorEvent;
import javax.swing.event.AncestorListener;
import java.awt.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Cua so chinh (App Shell) cua ung dung POS Quan Ly The Thanh Vien San Bong.
 *
 * Lap ghep cac module giao dien doc lap:
 * - {@link TopBarPanel}      & {@link CardVisualPanel} (ui/components)
 * - {@link MemberProfileTab}, {@link FinanceTab}, {@link BookingsTab},
 *   {@link RewardsTab}, {@link SecurityTab}, {@link AdminTab} (ui/tabs)
 * - {@link FirstLoginPinPukDialog}, {@link TopUpQrPayOsDialog},
 *   AdminMemberDetailDialog & AdminQrConfigDialog (ui/dialogs)
 */
public class MainFrame extends JFrame implements PosContext {

    private final SmartCardService cardService = new SmartCardService();
    private final FirebaseSyncService firebaseService = new FirebaseSyncService();
    private final NumberFormat vndFormat = NumberFormat.getNumberInstance(new Locale("vi", "VN"));
    private final Set<Long> creditedPayOsOrders = ConcurrentHashMap.newKeySet();

    private boolean isAdminMode = false;
    private CardModels.MemberInfo currentMember = new CardModels.MemberInfo();

    private TopBarPanel topBarPanel;
    private CardVisualPanel cardVisualPanel;
    private JTabbedPane mainTabs;
    private MemberProfileTab memberProfileTab;
    private FinanceTab financeTab;
    private BookingsTab bookingsTab;
    private RewardsTab rewardsTab;
    private SecurityTab securityTab;
    private AdminTab adminTab;

    public MainFrame() {
        super("Sân Bóng Member POS — Quản Lý Thẻ Thành Viên");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1200, 740);
        setMinimumSize(new Dimension(1060, 660));
        setLocationRelativeTo(null);
        getContentPane().setBackground(UiTheme.BG_CANVAS);

        cardService.setStoragePath(Paths.get("data", "virtual_card.eeprom"));
        initUI();
        initServices();
    }

    private void initUI() {
        setLayout(new MigLayout("fill, insets 14, gap 14", "[310!, fill][grow, fill]", "[][grow, fill]"));

        topBarPanel = new TopBarPanel(this);
        cardVisualPanel = new CardVisualPanel(this);
        memberProfileTab = new MemberProfileTab(this);
        financeTab = new FinanceTab(this);
        bookingsTab = new BookingsTab(this);
        rewardsTab = new RewardsTab(this);
        securityTab = new SecurityTab(this);
        adminTab = new AdminTab(this);

        mainTabs = new JTabbedPane();
        mainTabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        mainTabs.setFont(UiTheme.uiFont(Font.BOLD, 12));
        mainTabs.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        mainTabs.addTab("Chủ thẻ",
                new UiTheme.VectorIcon(UiTheme.IconType.USER, 14, UiTheme.BRAND_NAVY),
                memberProfileTab);
        mainTabs.addTab("Nạp & Dịch vụ",
                new UiTheme.VectorIcon(UiTheme.IconType.WALLET, 14, UiTheme.BRAND_NAVY),
                financeTab);
        mainTabs.addTab("Đặt sân",
                new UiTheme.VectorIcon(UiTheme.IconType.CALENDAR, 14, UiTheme.BRAND_NAVY),
                bookingsTab);
        mainTabs.addTab("Đổi quà",
                new UiTheme.VectorIcon(UiTheme.IconType.GIFT, 14, UiTheme.BRAND_NAVY),
                rewardsTab);
        mainTabs.addTab("Bảo mật",
                new UiTheme.VectorIcon(UiTheme.IconType.SHIELD, 14, UiTheme.BRAND_NAVY),
                securityTab);

        add(topBarPanel, "span 2, growx, wrap");
        add(cardVisualPanel, "growy, h 0::");
        add(mainTabs, "grow, h 0::");
    }

    private void initServices() {
        cardService.setSignatureAuditListener(rec -> {
            if (SwingUtilities.isEventDispatchThread()) {
                cardVisualPanel.updateRsaSecurityBadge(rec);
            } else {
                SwingUtilities.invokeLater(() -> cardVisualPanel.updateRsaSecurityBadge(rec));
            }
        });
        firebaseService.tryConnect();
        topBarPanel.updateFirebaseBadge(firebaseService.isConnected());
        reloadServicesAndRewards();
        adminTab.loadUsers(true);
    }

    // =========================================================================
    // POSCONTEXT GETTERS
    // =========================================================================

    @Override public JFrame getOwnerFrame()                       { return this; }
    @Override public SmartCardService getCardService()            { return cardService; }
    @Override public FirebaseSyncService getFirebaseService()     { return firebaseService; }
    @Override public NumberFormat getVndFormat()                  { return vndFormat; }
    @Override public CardModels.MemberInfo getCurrentMember()     { return currentMember; }
    @Override public void setCurrentMember(CardModels.MemberInfo m) { this.currentMember = (m != null) ? m : new CardModels.MemberInfo(); }
    @Override public boolean isAdminMode()                        { return isAdminMode; }
    @Override public Set<Long> getCreditedPayOsOrders()           { return creditedPayOsOrders; }

    @Override
    public String getActiveCardIdFallback() {
        if (currentMember != null && currentMember.cardId != null && !currentMember.cardId.trim().isEmpty()) {
            return currentMember.cardId.trim();
        }
        return memberProfileTab.getCardIdText();
    }

    @Override
    public String getActiveFirebaseUidFallback() {
        if (currentMember != null && currentMember.firebaseUid != null && !currentMember.firebaseUid.trim().isEmpty()) {
            return currentMember.firebaseUid.trim();
        }
        return memberProfileTab.getFirebaseUidText();
    }

    // =========================================================================
    // VÒNG ĐỜI PHIÊN THẺ (QUẸT THẺ, XÁC THỰC RSA, NHẬP PIN, RÚT THẺ, KHÓA)
    // =========================================================================

    private static class CardPickerOption {
        final Path filePath;
        final boolean createNewBlank;
        final String displayText;

        CardPickerOption(Path filePath, boolean createNewBlank, String displayText) {
            this.filePath = filePath;
            this.createNewBlank = createNewBlank;
            this.displayText = displayText;
        }

        @Override
        public String toString() {
            return displayText;
        }
    }

    private List<CardPickerOption> collectAvailableVirtualCards() {
        List<CardPickerOption> options = new ArrayList<>();
        Path defaultCard = Paths.get("data", "virtual_card.eeprom");
        if (Files.isRegularFile(defaultCard)) {
            options.add(buildCardOption(defaultCard, "Thẻ mặc định"));
        }
        if (Files.isDirectory(ADMIN_CARDS_DIR)) {
            try (java.util.stream.Stream<Path> stream = Files.list(ADMIN_CARDS_DIR)) {
                stream.filter(p -> p.getFileName().toString().endsWith(".eeprom"))
                        .sorted()
                        .forEach(p -> options.add(buildCardOption(p, null)));
            } catch (Exception ignored) {
            }
        }
        options.add(new CardPickerOption(defaultCard, true, "+ Tạo thẻ trắng mới (PIN mặc định: 123456)"));
        return options;
    }

    private CardPickerOption buildCardOption(Path eepromPath, String fallbackTag) {
        String cid = SmartCardService.readCardIdFromDisk(eepromPath);
        CardModels.CardSummary sum = SmartCardService.readSummaryFromDisk(eepromPath);
        StringBuilder label = new StringBuilder();
        if (cid != null && !cid.isEmpty()) {
            label.append("Thẻ ").append(cid);
        } else if (fallbackTag != null) {
            label.append(fallbackTag);
        } else {
            label.append(eepromPath.getFileName().toString().replace(".eeprom", ""));
        }
        if (sum != null && sum.locked) {
            label.append(" (ĐÃ KHÓA)");
        }
        return new CardPickerOption(eepromPath, false, label.toString());
    }

    @Override
    public void onInsertCard() {
        List<CardPickerOption> options = collectAvailableVirtualCards();

        if (options.size() == 1 && options.get(0).createNewBlank) {
            cardService.setStoragePath(Paths.get("data", "virtual_card.eeprom"));
            cardService.insertNewSimulatedCard();
            resetVisualCardDisplay();
            updateCardAndPinBadges();
            refreshCardSummary();
            refreshPublicCardId();
            if (!authenticateInsertedCardWithRsa()) return;
            JOptionPane.showMessageDialog(this,
                    "Đã khởi tạo & xác thực ký số RSA cho thẻ thành viên mới!\n"
                            + "- Mã PIN mặc định: 123456\n"
                            + "- Mã PUK mặc định: 888888\n"
                            + "Lưu ý: Lần đăng nhập đầu tiên sẽ bắt buộc đổi mã PIN và mã PUK mới.",
                    "Quẹt thẻ thành công", JOptionPane.INFORMATION_MESSAGE);
            onQuickVerifyPin("Xác thực PIN lần đầu — PIN mặc định: 123456");
            return;
        }

        JPanel pickerPanel = new JPanel(new MigLayout("wrap 1, insets 6 4 4 4, gapy 8", "[400!, fill]"));
        pickerPanel.setBackground(Color.WHITE);
        JLabel lblPrompt = UiTheme.formLabel("Chọn thẻ thành viên muốn đưa vào đầu đọc:");
        JComboBox<CardPickerOption> cboCards = new JComboBox<>(options.toArray(new CardPickerOption[0]));
        cboCards.setFont(UiTheme.uiFont(Font.PLAIN, 13));

        Path currentPath = cardService.getStoragePath();
        if (currentPath != null) {
            for (int i = 0; i < options.size(); i++) {
                CardPickerOption opt = options.get(i);
                if (!opt.createNewBlank && opt.filePath.toAbsolutePath().equals(currentPath.toAbsolutePath())) {
                    cboCards.setSelectedIndex(i);
                    break;
                }
            }
        }
        pickerPanel.add(lblPrompt);
        pickerPanel.add(cboCards, "h 34!");

        int ok = JOptionPane.showConfirmDialog(this, pickerPanel, "Quẹt thẻ thành viên",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (ok != JOptionPane.OK_OPTION) return;

        CardPickerOption chosen = (CardPickerOption) cboCards.getSelectedItem();
        if (chosen == null)
            return;

        if (chosen.createNewBlank) {
            cardService.setStoragePath(chosen.filePath);
            cardService.insertNewSimulatedCard();
            resetVisualCardDisplay();
            securityTab.clearPinVerifyField();
            updateCardAndPinBadges();
            refreshCardSummary();
            refreshPublicCardId();
            if (!authenticateInsertedCardWithRsa()) return;
            onQuickVerifyPin("Thẻ trắng mới (PIN mặc định: 123456)");
            return;
        }

        boolean sameFile = currentPath != null && chosen.filePath.toAbsolutePath().equals(currentPath.toAbsolutePath());
        if (sameFile && cardService.hasCreatedCard()) {
            cardService.insertOrReinsertCard();
        } else {
            cardService.switchCardFile(chosen.filePath);
        }
        resetVisualCardDisplay();
        securityTab.clearPinVerifyField();
        updateCardAndPinBadges();
        refreshCardSummary();
        refreshPublicCardId();

        if (!authenticateInsertedCardWithRsa()) return;

        try {
            if (cardService.getSummary().locked) {
                showError("Thẻ này hiện ĐANG BỊ KHÓA!\nVui lòng sang Tab 'Bảo mật' dùng mã PUK để mở khóa.");
            } else {
                onQuickVerifyPin("Xác thực PIN — " + chosen.displayText);
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public boolean authenticateInsertedCardWithRsa() {
        if (!cardService.isCardInserted()) return false;
        try {
            if (cardService.getSummary().locked) {
                cardVisualPanel.updateRsaBadgeState("Thẻ đã khóa", "Mở khóa PUK để xác thực ký số RSA",
                        UiTheme.RED_BG, UiTheme.RED, UiTheme.RED_TEXT, null);
                return true;
            }
            String cid = "";
            try {
                cid = cardService.getCardId();
            } catch (Exception ignored) {
            }
            String serverPubKey = (firebaseService.isConnected() && cid != null && !cid.isEmpty())
                    ? firebaseService.fetchRegisteredPublicKeyByCardId(cid)
                    : null;
            SmartCardService.SignatureVerificationRecord rec = cardService.authenticateCardOnInsert(serverPubKey);
            cardVisualPanel.updateRsaSecurityBadge(rec);
            return true;
        } catch (Exception ex) {
            cardService.ejectCard();
            resetVisualCardDisplay();
            updateCardAndPinBadges();
            cardVisualPanel.updateRsaBadgeState("Giả mạo!", "Từ chối thẻ — Chữ ký số RSA không hợp lệ",
                    UiTheme.RED_BG, UiTheme.RED, UiTheme.RED_TEXT, ex.getMessage());
            showError("CẢNH BÁO BẢO MẬT — XÁC THỰC KÝ SỐ THẤT BẠI!\n" + ex.getMessage()
                    + "\n\nHệ thống đã tự động từ chối và ngắt kết nối thẻ này.");
            return false;
        }
    }

    @Override
    public void onQuickVerifyPin() {
        onQuickVerifyPin("Xác thực mã PIN");
    }

    @Override
    public void onQuickVerifyPin(String dialogTitle) {
        if (!cardService.isCardInserted()) {
            showError("Chưa cắm thẻ! Hãy bấm 'Quẹt thẻ' trước.");
            return;
        }
        JPanel dialogPanel = new JPanel(new MigLayout("wrap 1, insets 6 4 4 4, gapy 6", "[280!, fill]"));
        dialogPanel.setBackground(Color.WHITE);
        JPasswordField pf = UiTheme.passwordField("", "Nhập mã PIN (4-8 ký tự)");
        pf.addAncestorListener(new AncestorListener() {
            @Override
            public void ancestorAdded(AncestorEvent e) {
                SwingUtilities.invokeLater(pf::requestFocusInWindow);
            }

            @Override
            public void ancestorRemoved(AncestorEvent e) {
            }

            @Override
            public void ancestorMoved(AncestorEvent e) {
            }
        });
        dialogPanel.add(UiTheme.formLabel("Mã PIN của thẻ:"));
        dialogPanel.add(pf, "h 34!");
        int ok = JOptionPane.showConfirmDialog(this, dialogPanel, dialogTitle,
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (ok == JOptionPane.OK_OPTION) {
            doVerifyPin(new String(pf.getPassword()));
        }
    }

    @Override
    public void doVerifyPin(String pin) {
        try {
            cardService.verifyPin(pin);

            try {
                CardModels.MemberInfo preInfo = cardService.readPersonalInfo();
                if (preInfo != null) {
                    currentMember = preInfo;
                }
            } catch (SmartCardService.CardException rsaEx) {
                if (rsaEx.sw == SmartCardService.SW_RSA_AUTH_FAILED) {
                    cardService.resetPinSession();
                    cardService.ejectCard();
                    resetVisualCardDisplay();
                    updateCardAndPinBadges();
                    cardVisualPanel.updateRsaBadgeState("Giả mạo!", "Từ chối thẻ — Chữ ký số RSA không hợp lệ",
                            UiTheme.RED_BG, UiTheme.RED, UiTheme.RED_TEXT, rsaEx.getMessage());
                    showError(rsaEx.getMessage());
                    return;
                }
            } catch (Exception ignored) {
            }
            if (!ensureCardNotReportedLostOnCloud()) return;

            if (firebaseService.isConnected() && currentMember.firebaseUid != null
                    && !currentMember.firebaseUid.isEmpty() && !cardService.isVerifiedWithServerKey()) {
                String uidPubKey = firebaseService.fetchRegisteredPublicKeyByUid(currentMember.firebaseUid);
                if (uidPubKey != null && !uidPubKey.isEmpty()) {
                    try {
                        cardService.pinTrustedServerPublicKey(uidPubKey);
                    } catch (SmartCardService.CardException rsaEx) {
                        cardService.resetPinSession();
                        cardService.ejectCard();
                        resetVisualCardDisplay();
                        updateCardAndPinBadges();
                        cardVisualPanel.updateRsaBadgeState("Giả mạo!", "Khóa RSA thẻ không khớp máy chủ",
                                UiTheme.RED_BG, UiTheme.RED, UiTheme.RED_TEXT, rsaEx.getMessage());
                        showError(rsaEx.getMessage() + "\nHệ thống đã tự động ngắt kết nối thẻ!");
                        return;
                    }
                }
            }

            CardModels.CardSummary sumCheck = cardService.getSummary();
            if (sumCheck.requiresFirstLoginChange()) {
                boolean activated = FirstLoginPinPukDialog.showAndPrompt(this, pin, sumCheck);
                if (!activated) {
                    cardService.resetPinSession();
                    currentMember = new CardModels.MemberInfo();
                    securityTab.clearPinVerifyField();
                    updateCardAndPinBadges();
                    refreshCardSummary();
                    showError("Bạn bắt buộc phải đổi mã PIN và mã PUK ở lần đăng nhập đầu tiên!\n"
                            + "Phiên đăng nhập đã bị hủy — vui lòng nhập PIN và hoàn tất đổi mã để sử dụng thẻ.");
                    return;
                }
            }

            memberProfileTab.setMemberTableLoaded(false);
            updateCardAndPinBadges();
            refreshPublicCardId();
            tryLoadPersonalInfoSilently();
            refreshCardSummary();
            memberProfileTab.updateViewTableStatus();
            memberProfileTab.showState(MemberProfileTab.STATE_VIEW);
            loadBookingsSilently();
        } catch (SmartCardService.CardException ex) {
            updateCardAndPinBadges();
            refreshCardSummary();
            showError(ex.getMessage());
        }
    }

    @Override
    public void onEjectCard() {
        cardService.ejectCard();
        securityTab.clearPinVerifyField();
        resetVisualCardDisplay();
        updateCardAndPinBadges();
    }

    @Override
    public void onManualRefreshCard() {
        if (!cardService.isCardInserted()) {
            showError("Chưa cắm thẻ vào đầu đọc! Hãy bấm 'Quẹt thẻ' trước.");
            return;
        }
        try {
            if (!cardService.getSummary().locked) {
                cardService.verifyOperationSignature("REFRESH_CARD", "Làm mới & kiểm tra thẻ", "");
            }
            refreshCardSummary();
        } catch (Exception ex) {
            showError(ex.getMessage());
        }
    }

    @Override
    public void onLockCard() {
        if (!cardService.isCardInserted()) {
            showError("Chưa cắm thẻ vào đầu đọc!");
            return;
        }
        int confirm = JOptionPane.showConfirmDialog(this,
                "Bạn có chắc muốn KHÓA KHẨN CẤP thẻ này?\nSau khi khóa, thẻ sẽ không thể giao dịch cho đến khi mở khóa bằng mã PUK.",
                "Xác nhận khóa thẻ khẩn cấp", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (confirm != JOptionPane.YES_OPTION)
            return;
        try {
            cardService.lockCardEmergency();
            updateCardAndPinBadges();
            refreshCardSummary();
            syncCardStateToFirebase(false);
            syncAdminRowFromCurrentCard();
            JOptionPane.showMessageDialog(this, "Đã KHÓA thẻ khẩn cấp thành công!");
        } catch (Exception ex) {
            showError(ex.getMessage());
        }
    }

    @Override
    public void onReconnectFirebase() {
        firebaseService.tryConnect();
        topBarPanel.updateFirebaseBadge(firebaseService.isConnected());
        reloadServicesAndRewards();
        adminTab.loadUsers(true);
        JOptionPane.showMessageDialog(this, firebaseService.getStatusMessage());
    }

    @Override
    public void onToggleAdminMode() {
        if (isAdminMode) {
            setAdminMode(false);
            return;
        }
        EnvConfig.reload();
        if (!EnvConfig.isAdminPasscodeConfigured()) {
            showError("Chưa cấu hình mật khẩu Admin (ADMIN_PASSCODE) trong file môi trường!\n"
                    + "Vui lòng cấu hình khóa ADMIN_PASSCODE trong file:\n"
                    + EnvConfig.getActiveEnvFilePath().toAbsolutePath()
                    + "\n(Tham khảo mẫu tại file .env.example)");
            return;
        }
        JPanel dlg = new JPanel(new MigLayout("wrap 1, insets 6 4 4 4, gapy 6", "[290!, fill]"));
        dlg.setBackground(Color.WHITE);
        JPasswordField pf = UiTheme.passwordField("", "Nhập mật khẩu Admin (cấu hình trong .env)");
        pf.addAncestorListener(new AncestorListener() {
            @Override
            public void ancestorAdded(AncestorEvent e) {
                SwingUtilities.invokeLater(pf::requestFocusInWindow);
            }

            @Override
            public void ancestorRemoved(AncestorEvent e) {
            }

            @Override
            public void ancestorMoved(AncestorEvent e) {
            }
        });
        dlg.add(UiTheme.formLabel("Mật khẩu Quản trị viên:"));
        dlg.add(pf, "h 34!");

        int ok = JOptionPane.showConfirmDialog(this, dlg, "Đăng nhập chế độ Quản trị Admin",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (ok != JOptionPane.OK_OPTION)
            return;

        String entered = new String(pf.getPassword());
        if (!EnvConfig.verifyAdminPasscode(entered)) {
            showError("Mật khẩu Quản trị viên không chính xác!");
            return;
        }
        setAdminMode(true);
    }

    public void setAdminMode(boolean enableAdmin) {
        this.isAdminMode = enableAdmin;
        int adminIdx = mainTabs.indexOfComponent(adminTab);
        memberProfileTab.setAdminMode(enableAdmin);
        topBarPanel.setAdminButtonActive(enableAdmin);
        if (enableAdmin) {
            if (adminIdx < 0) {
                mainTabs.addTab("Quản trị",
                        new UiTheme.VectorIcon(UiTheme.IconType.USERS, 14, UiTheme.BRAND_NAVY),
                        adminTab);
            }
            mainTabs.setSelectedComponent(adminTab);
            securityTab.setChangePukVisible(true);
            adminTab.loadUsers(true);
        } else if (adminIdx >= 0) {
            mainTabs.removeTabAt(adminIdx);
        }
        revalidate();
        repaint();
    }

    // =========================================================================
    // ĐỒNG BỘ TRẠNG THÁI CHÉO GIỮA CÁC TAB & PANEL
    // =========================================================================

    @Override
    public boolean ensureCardNotReportedLostOnCloud() {
        if (!firebaseService.isConnected()) return true;
        String uid = getActiveFirebaseUidFallback();
        if (uid.isEmpty()) return true;
        try {
            String cloudStatus = firebaseService.checkCardStatusOnCloud(uid);
            if ("lost".equalsIgnoreCase(cloudStatus) || "locked".equalsIgnoreCase(cloudStatus)) {
                cardService.lockCardEmergency();
                updateCardAndPinBadges();
                refreshCardSummary();
                syncAdminRowFromCurrentCard();
                String reason = "lost".equalsIgnoreCase(cloudStatus) ? "BÁO MẤT trên App Android" : "KHÓA bởi Quản trị viên";
                showError("CẢNH BÁO BẢO MẬT: Thẻ này đã bị " + reason + "!\nHệ thống đã tự động KHÓA thẻ để bảo vệ số dư.");
                return false;
            }
        } catch (Exception ignored) {
        }
        return true;
    }

    @Override
    public void refreshCardSummary() {
        if (!cardService.isCardInserted()) return;
        try {
            CardModels.CardSummary s = cardService.getSummary();
            if (s.locked) {
                topBarPanel.showPinLockedBadge();
            }
            if (!cardService.isPinVerifiedSession()) {
                cardVisualPanel.showMaskedSummary(s);
                financeTab.clearTxHistory();
                bookingsTab.clearBookings();
                memberProfileTab.clearOnMaskedOrReset(false);
                return;
            }
            cardVisualPanel.showUnlockedSummary(s);
            memberProfileTab.refreshMemberInfoTable();
            financeTab.setTxHistory(cardService.getOnCardTxHistory());
        } catch (Exception ignored) {
        }
    }

    @Override
    public void updateCardAndPinBadges() {
        topBarPanel.updateCardAndPinBadges(cardService.isCardInserted(), cardService.isPinVerifiedSession());
        memberProfileTab.updateLockedStatePrompt();
    }

    @Override
    public void syncCardStateToFirebase(boolean includePubKey) {
        if (!firebaseService.isConnected()) return;
        String uid = getActiveFirebaseUidFallback();
        if (uid.isEmpty()) return;
        try {
            CardModels.CardSummary summary = cardService.getSummary();
            String pub = includePubKey ? cardService.getCardRsaPublicKeyBase64() : null;
            firebaseService.syncCardToUser(uid, getActiveCardIdFallback(), summary, pub);
        } catch (Exception ignored) {
        }
    }

    @Override public void syncAdminRowFromCurrentCard() { adminTab.syncRowFromCurrentCard(); }
    @Override public void loadBookingsSilently()        { bookingsTab.loadBookingsSilently(); }
    @Override public void clearTopUpAmountInput()       { financeTab.clearTopUpInput(); }

    @Override
    public void selectTabByIndex(int index) {
        if (mainTabs != null && index >= 0 && index < mainTabs.getTabCount()) {
            mainTabs.setSelectedIndex(index);
        }
    }

    @Override
    public void onHolderIdentityUpdated(String cardId, String fullName) {
        cardVisualPanel.setHolderIdentity(cardId, fullName);
    }

    @Override
    public void onAvatarVisualUpdated(byte[] avatarBytes) {
        cardVisualPanel.setAvatarBytes(avatarBytes);
    }

    @Override
    public void syncPinPukFieldsAfterFirstLogin(String newPin, String newPuk) {
        securityTab.syncPinPukFields(newPin, newPuk);
    }

    @Override
    public void onAdminEditedInsertedCardProfile(CardModels.MemberInfo updated, byte[] avatarBytes, boolean avatarModified) {
        currentMember = updated;
        if (cardService.isPinVerifiedSession()) {
            memberProfileTab.syncEditFieldsFromCurrentMember();
            cardVisualPanel.setHolderIdentity(updated.cardId, updated.fullName);
            if (avatarModified) {
                memberProfileTab.applyLoadedAvatarToViews(avatarBytes);
            }
            refreshCardSummary();
            memberProfileTab.refreshMemberInfoTable();
        }
    }

    @Override
    public void loadAdminCardFileToPos(Path cardFile, String cardId) {
        cardService.switchCardFile(cardFile);
        resetVisualCardDisplay();
        securityTab.clearPinVerifyField();
        updateCardAndPinBadges();
        refreshCardSummary();
        refreshPublicCardId();
        if (!authenticateInsertedCardWithRsa()) return;
        try {
            if (cardService.getSummary().locked) {
                showError("Thẻ " + cardId + " hiện ĐANG BỊ KHÓA!\nVui lòng mở khóa trước khi sử dụng.");
            } else {
                onQuickVerifyPin("Xác thực PIN — Thẻ " + cardId);
            }
        } catch (Exception ignored) {
        }
    }

    private void refreshPublicCardId() {
        if (!cardService.isCardInserted()) return;
        if (!cardService.isPinVerifiedSession()) {
            cardVisualPanel.setCardIdText("ID: ••••••••");
            return;
        }
        try {
            String cid = cardService.getCardId();
            if (cid != null && !cid.isEmpty()) {
                cardVisualPanel.setCardIdText("ID: " + cid);
            } else {
                cardVisualPanel.setBlankCardIdentity();
            }
        } catch (Exception ignored) {
        }
    }

    private void tryLoadPersonalInfoSilently() {
        try {
            CardModels.MemberInfo info = cardService.readPersonalInfo();
            if (info != null && ((info.cardId != null && !info.cardId.isEmpty())
                    || (info.fullName != null && !info.fullName.isEmpty()))) {
                currentMember = info;
                memberProfileTab.syncEditFieldsFromCurrentMember();
                cardVisualPanel.setHolderIdentity(info.cardId, info.fullName);
            } else {
                currentMember = new CardModels.MemberInfo();
                memberProfileTab.syncEditFieldsFromCurrentMember();
            }
            byte[] avatar = cardService.readAvatar();
            memberProfileTab.applyLoadedAvatarToViews(avatar);
            memberProfileTab.refreshMemberInfoTable();
        } catch (Exception ignored) {
        }
    }

    private void resetVisualCardDisplay() {
        currentMember = new CardModels.MemberInfo();
        cardVisualPanel.resetDisplay(!cardService.isCardInserted());
        financeTab.clearTxHistory();
        bookingsTab.clearBookings();
        memberProfileTab.clearOnMaskedOrReset(true);
    }

    private void reloadServicesAndRewards() {
        financeTab.reloadServices(firebaseService.fetchServices());
        rewardsTab.reloadRewards(firebaseService.fetchRewards());
    }

    // Helper factory giu tuong thich cho kich ban kiem thu giao dien
    JDialog createTopUpQrDialog(int amount, TopUpQrService.TopUpQrSession session, TopUpQrService.AdminPaymentConfig cfg) {
        return TopUpQrPayOsDialog.create(this, amount, session, cfg);
    }

    JDialog createAdminMemberDetailDialog(CardModels.AdminUserCardRow row, String initialCard) {
        return adminTab.createMemberDetailDialog(row, initialCard);
    }

    public static void main(String[] args) {
        try {
            UiTheme.setupLookAndFeel();
        } catch (Exception ignored) {
        }
        SwingUtilities.invokeLater(() -> new MainFrame().setVisible(true));
    }
}
