package com.footballcard.ui.tabs;

import com.footballcard.applet.CardConstants;
import com.footballcard.card.CardModels;
import com.footballcard.card.SmartCardService;
import com.footballcard.ui.PosContext;
import com.footballcard.ui.UiTheme;
import com.footballcard.ui.dialogs.AdminMemberDetailDialog;
import com.footballcard.ui.dialogs.AdminQrConfigDialog;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.BufferedWriter;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * Tab 6 — Quan tri Admin:
 * 4 the KPI, loc/tim kiem, bang danh sach nguoi dung checkbox, cap the hang loat,
 * nap tien thanh vien (Cach 2), khoa/mo khoa/khoi phuc Slot 3, cap lai the mat,
 * cau hinh QR/PayOS, dua the vao POS va xuat CSV UTF-8 BOM.
 */
public class AdminTab extends JPanel {

    private final PosContext ctx;

    private final List<CardModels.AdminUserCardRow> adminAllUsers = new ArrayList<>();
    private final List<CardModels.AdminUserCardRow> adminFilteredUsers = new ArrayList<>();

    private final JLabel lblAdminTotalUsers;
    private final JLabel lblAdminActiveCards;
    private final JLabel lblAdminUnissued;
    private final JLabel lblAdminLockedCards;
    private final JTextField txtAdminSearch;
    private final JComboBox<String> cboAdminFilter;
    private final DefaultTableModel adminTableModel;
    private final JTable tblAdminUsers;

    private final JTextField txtBatchPrefix;
    private final JSpinner spnBatchStartNum;
    private final JPasswordField txtBatchInitPin;
    private final JTextField txtBatchInitBalance;
    private final JProgressBar prgBatchIssue;
    private final JButton btnBatchIssue;
    private final JButton btnAdminTopUpSelected;
    private final JButton btnAdminLockSelected;
    private final JButton btnAdminUnlockSelected;
    private final JButton btnAdminReplaceCard;
    private final JButton btnAdminQrConfig;

    public AdminTab(PosContext ctx) {
        super(new MigLayout("fill, insets 12, gapy 10", "[grow, fill]", "[][][grow, fill][]"));
        this.ctx = ctx;
        setBackground(UiTheme.BG_CANVAS);

        // Hàng 1: 4 thẻ KPI
        JPanel kpiRow = new JPanel(new MigLayout("fillx, insets 0, gap 10",
                "[grow, fill, sg kpi][grow, fill, sg kpi][grow, fill, sg kpi][grow, fill, sg kpi]"));
        kpiRow.setOpaque(false);

        lblAdminTotalUsers = new JLabel("0");
        lblAdminActiveCards = new JLabel("0");
        lblAdminUnissued = new JLabel("0");
        lblAdminLockedCards = new JLabel("0");

        kpiRow.add(createAdminKpiCard("Tổng người dùng", lblAdminTotalUsers, UiTheme.BRAND_NAVY, UiTheme.BG_SURFACE));
        kpiRow.add(createAdminKpiCard("Thẻ đang hoạt động", lblAdminActiveCards, UiTheme.EMERALD, UiTheme.EMERALD_BG));
        kpiRow.add(createAdminKpiCard("Chưa cấp thẻ", lblAdminUnissued, UiTheme.AMBER, UiTheme.AMBER_BG));
        kpiRow.add(createAdminKpiCard("Đã khóa / Báo mất", lblAdminLockedCards, UiTheme.RED, UiTheme.RED_BG));

        // Hàng 2: Thanh tìm kiếm, lọc trạng thái và chọn nhanh
        UiTheme.RoundedPanel filterBar = new UiTheme.RoundedPanel(
                new MigLayout("fillx, insets 8 12 8 12, gap 8", "[grow, fill][155!][][][][]", "[]"),
                10, UiTheme.BG_SURFACE, UiTheme.BORDER_SUBTLE);

        txtAdminSearch = UiTheme.textField("", "Tìm theo tên, email, SĐT hoặc mã thẻ...");
        txtAdminSearch.getDocument().addDocumentListener(new DocumentListener() {
            @Override public void insertUpdate(DocumentEvent e) { applyAdminFilter(); }
            @Override public void removeUpdate(DocumentEvent e) { applyAdminFilter(); }
            @Override public void changedUpdate(DocumentEvent e) { applyAdminFilter(); }
        });

        cboAdminFilter = new JComboBox<>(new String[] {
                "Tất cả trạng thái", "Chưa cấp thẻ", "Đang hoạt động", "Đã khóa / Báo mất"
        });
        cboAdminFilter.setFont(UiTheme.uiFont(Font.PLAIN, 12));
        cboAdminFilter.addActionListener(e -> applyAdminFilter());

        JButton btnReloadUsers = UiTheme.secondaryButton("Tải danh sách", UiTheme.IconType.REFRESH);
        btnReloadUsers.addActionListener(e -> loadUsers(false));

        JButton btnSelectUnissued = UiTheme.secondaryButton("Chọn chưa có thẻ", UiTheme.IconType.USERS);
        btnSelectUnissued.addActionListener(e -> selectByPredicate(r -> !r.hasCard()));

        JButton btnClearSelection = UiTheme.secondaryButton("Bỏ chọn", null);
        btnClearSelection.addActionListener(e -> selectByPredicate(r -> false));

        JButton btnAddDemoUser = UiTheme.secondaryButton("Thêm user", UiTheme.IconType.PLUS);
        btnAddDemoUser.addActionListener(e -> onAddQuickUser());

        filterBar.add(txtAdminSearch, "h 30!");
        filterBar.add(cboAdminFilter, "h 30!");
        filterBar.add(btnReloadUsers, "h 30!");
        filterBar.add(btnSelectUnissued, "h 30!");
        filterBar.add(btnClearSelection, "h 30!");
        filterBar.add(btnAddDemoUser, "h 30!");

        // Hàng 3: Bảng danh sách người dùng & thẻ có Checkbox
        adminTableModel = new DefaultTableModel(
                new String[] { "Chọn", "Họ và tên", "Email / SĐT", "Mã thẻ", "Trạng thái", "Số dư (VND)", "Điểm", "Hạng" }, 0) {
            @Override
            public Class<?> getColumnClass(int columnIndex) {
                return columnIndex == 0 ? Boolean.class : String.class;
            }

            @Override
            public boolean isCellEditable(int row, int col) {
                return col == 0;
            }

            @Override
            public void setValueAt(Object aValue, int row, int column) {
                super.setValueAt(aValue, row, column);
                if (column == 0 && row >= 0 && row < adminFilteredUsers.size()) {
                    adminFilteredUsers.get(row).selected = Boolean.TRUE.equals(aValue);
                }
            }
        };

        tblAdminUsers = new JTable(adminTableModel);
        UiTheme.styleTable(tblAdminUsers);
        tblAdminUsers.getColumnModel().getColumn(0).setPreferredWidth(46);
        tblAdminUsers.getColumnModel().getColumn(0).setMaxWidth(52);
        tblAdminUsers.getColumnModel().getColumn(1).setPreferredWidth(160);
        tblAdminUsers.getColumnModel().getColumn(2).setPreferredWidth(210);
        tblAdminUsers.getColumnModel().getColumn(3).setPreferredWidth(120);
        tblAdminUsers.getColumnModel().getColumn(4).setPreferredWidth(120);
        tblAdminUsers.getColumnModel().getColumn(5).setPreferredWidth(100);
        tblAdminUsers.getColumnModel().getColumn(6).setPreferredWidth(60);
        tblAdminUsers.getColumnModel().getColumn(7).setPreferredWidth(68);

        tblAdminUsers.getColumnModel().getColumn(4).setCellRenderer(new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int col) {
                super.getTableCellRendererComponent(t, value, isSelected, hasFocus, row, col);
                String text = value == null ? "" : value.toString();
                setFont(UiTheme.uiFont(Font.BOLD, 11));
                setHorizontalAlignment(SwingConstants.CENTER);
                if (!isSelected) {
                    if ("Đang hoạt động".equals(text)) {
                        setBackground(UiTheme.EMERALD_BG);
                        setForeground(UiTheme.EMERALD_TEXT);
                    } else if ("Đã khóa".equals(text) || "Báo mất".equals(text)) {
                        setBackground(UiTheme.RED_BG);
                        setForeground(UiTheme.RED_TEXT);
                    } else {
                        setBackground(UiTheme.AMBER_BG);
                        setForeground(UiTheme.AMBER_TEXT);
                    }
                }
                return this;
            }
        });

        tblAdminUsers.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) {
                    int viewRow = tblAdminUsers.rowAtPoint(e.getPoint());
                    int viewCol = tblAdminUsers.columnAtPoint(e.getPoint());
                    if (viewRow >= 0 && viewCol > 0 && viewRow < adminFilteredUsers.size()) {
                        openMemberDetailDialog(adminFilteredUsers.get(viewRow), "VIEW");
                    }
                }
            }
        });

        JScrollPane tableScroll = UiTheme.cleanScrollPane(tblAdminUsers);
        UiTheme.RoundedPanel tableCard = UiTheme.createSectionCard(
                "Danh sách người dùng & quản lý trạng thái thẻ",
                "Chọn thành viên để cấp/nạp/khóa/mở thẻ — Nhấp đúp vào 1 dòng để xem, sửa hồ sơ & nạp tiền trực tiếp",
                UiTheme.IconType.USERS, tableScroll);

        // Hàng 4: Khung cấu hình Cấp thẻ hàng loạt, Nạp tiền trực tiếp & Mở / Khóa thẻ
        JPanel actionsBody = new JPanel(new MigLayout("fillx, insets 0, gap 8 8",
                "[][88!][][88!][][96!][][84!][grow, fill]", "[][][]"));
        actionsBody.setOpaque(false);

        txtBatchPrefix = UiTheme.textField("FC-2026-", "VD: FC-2026-");
        spnBatchStartNum = new JSpinner(new SpinnerNumberModel(1, 1, 9999, 1));
        spnBatchStartNum.setFont(UiTheme.uiFont(Font.PLAIN, 12));
        txtBatchInitPin = UiTheme.passwordField("123456", "PIN mặc định");
        txtBatchInitPin.setToolTipText("Mặc định khi cấp thẻ: PIN 123456 | PUK 888888 (bắt buộc đổi PIN & PUK ở lần đăng nhập đầu)");
        txtBatchInitBalance = UiTheme.textField("0", "VND");

        btnBatchIssue = UiTheme.primaryButton("Cấp thẻ hàng loạt", UiTheme.IconType.CARD);
        btnBatchIssue.addActionListener(e -> onBatchIssueCards());

        btnAdminTopUpSelected = UiTheme.primaryButton("Nạp tiền thành viên", UiTheme.IconType.WALLET);
        btnAdminTopUpSelected.addActionListener(e -> onTopUpSelectedUser());

        btnAdminUnlockSelected = UiTheme.infoButton("Mở khóa thẻ", UiTheme.IconType.UNLOCK);
        btnAdminUnlockSelected.addActionListener(e -> onSetCardsLocked(false));

        btnAdminLockSelected = UiTheme.dangerButton("Khóa thẻ", UiTheme.IconType.LOCK);
        btnAdminLockSelected.addActionListener(e -> onSetCardsLocked(true));

        btnAdminReplaceCard = UiTheme.warningButton("Cấp lại thẻ", UiTheme.IconType.REFRESH);
        btnAdminReplaceCard.setToolTipText("Cấp lại thẻ mới và chuyển toàn bộ số dư, điểm tích lũy từ thẻ bị mất");
        btnAdminReplaceCard.addActionListener(e -> onReplaceLostCard());

        JButton btnLoadToPos = UiTheme.secondaryButton("Đưa vào POS", UiTheme.IconType.CARD);
        btnLoadToPos.addActionListener(e -> onLoadSelectedCardToPos());

        btnAdminQrConfig = UiTheme.secondaryButton("Cấu hình QR / PayOS", UiTheme.IconType.WALLET);
        btnAdminQrConfig.setToolTipText("Cài đặt tài khoản ngân hàng nhận QR (VietQR) hoặc khóa PayOS cho luồng nạp tiền QR");
        btnAdminQrConfig.addActionListener(e -> AdminQrConfigDialog.showDialog(ctx));

        JButton btnExportCsv = UiTheme.secondaryButton("Xuất CSV", UiTheme.IconType.DOWNLOAD);
        btnExportCsv.addActionListener(e -> onExportCsv());

        prgBatchIssue = new JProgressBar(0, 100);
        prgBatchIssue.setStringPainted(true);
        prgBatchIssue.setString("Sẵn sàng cấp thẻ / quản trị");
        prgBatchIssue.setFont(UiTheme.uiFont(Font.BOLD, 11));
        prgBatchIssue.setForeground(UiTheme.EMERALD);

        actionsBody.add(UiTheme.formLabel("Tiền tố:"));
        actionsBody.add(txtBatchPrefix, "growx, h 30!");
        actionsBody.add(UiTheme.formLabel("Số đầu:"));
        actionsBody.add(spnBatchStartNum, "growx, h 30!");
        actionsBody.add(UiTheme.formLabel("PIN:"));
        actionsBody.add(txtBatchInitPin, "growx, h 30!");
        actionsBody.add(UiTheme.formLabel("Nạp sẵn:"));
        actionsBody.add(txtBatchInitBalance, "growx, h 30!");
        actionsBody.add(btnBatchIssue, "growx, h 32!, wrap");

        actionsBody.add(btnAdminTopUpSelected, "span 9, split 4, gapright 6, h 32!");
        actionsBody.add(btnAdminUnlockSelected, "gapright 6, h 32!");
        actionsBody.add(btnAdminLockSelected, "gapright 6, h 32!");
        actionsBody.add(btnAdminReplaceCard, "h 32!, wrap");

        actionsBody.add(btnLoadToPos, "span 9, split 4, gapright 6, h 30!");
        actionsBody.add(btnAdminQrConfig, "gapright 6, h 30!");
        actionsBody.add(btnExportCsv, "gapright 8, h 30!");
        actionsBody.add(prgBatchIssue, "growx, h 28!");

        UiTheme.RoundedPanel actionsCard = UiTheme.createSectionCard(
                "Cấp thẻ hàng loạt, Nạp tiền & Điều khiển thẻ",
                "Cấp thẻ mới, cộng tiền trực tiếp cho thành viên, mở/khóa thẻ và cấu hình mã QR nhận tiền của Admin",
                UiTheme.IconType.SHIELD, actionsBody);

        add(kpiRow, "growx, wrap");
        add(filterBar, "growx, wrap");
        add(tableCard, "grow, wrap");
        add(actionsCard, "growx");
    }

    // ===== API CÔNG KHAI ĐỂ MAINFRAME ĐỒNG BỘ =====

    public void loadUsers(boolean silent) {
        try {
            List<CardModels.AdminUserCardRow> loaded = ctx.getFirebaseService().fetchAllUsersForAdmin();
            adminAllUsers.clear();
            int maxSeq = 0;

            for (CardModels.AdminUserCardRow row : loaded) {
                if (row.hasCard()) {
                    Path eeprom = SmartCardService.getCardFilePath(PosContext.ADMIN_CARDS_DIR, row.cardId);
                    row.hasLocalEeprom = Files.isRegularFile(eeprom);
                    if (!ctx.getFirebaseService().isConnected() && row.hasLocalEeprom) {
                        CardModels.CardSummary s = SmartCardService.readSummaryFromDisk(eeprom);
                        if (s != null) {
                            row.balance = s.balance;
                            row.loyaltyPoints = s.loyaltyPoints;
                            row.memberTier = s.getTierKey();
                            row.cardStatus = s.locked ? "locked" : "active";
                        }
                    }
                    int parsedNum = extractTrailingNumber(row.cardId);
                    if (parsedNum > maxSeq) {
                        maxSeq = parsedNum;
                    }
                }
                adminAllUsers.add(row);
            }

            if (maxSeq > 0) {
                spnBatchStartNum.setValue(maxSeq + 1);
            }
            applyAdminFilter();
            updateAdminKpis();

            if (!silent) {
                String mode = ctx.getFirebaseService().isConnected() ? "Cloud Firestore" : "Offline Demo";
                JOptionPane.showMessageDialog(ctx.getOwnerFrame(),
                        "Đã tải " + adminAllUsers.size() + " người dùng từ " + mode + ".",
                        "Quản trị Admin", JOptionPane.INFORMATION_MESSAGE);
            }
        } catch (Exception ex) {
            if (!silent) {
                ctx.showError("Lỗi tải danh sách người dùng: " + ex.getMessage());
            }
        }
    }

    public void syncRowFromCurrentCard() {
        if (!ctx.getCardService().isCardInserted() || adminAllUsers.isEmpty()) return;
        try {
            String cid = ctx.getCardService().getCardId();
            CardModels.MemberInfo cur = ctx.getCurrentMember();
            String uid = cur != null ? cur.firebaseUid : "";
            CardModels.CardSummary sum = ctx.getCardService().getSummary();
            boolean updated = false;
            for (CardModels.AdminUserCardRow row : adminAllUsers) {
                boolean matchCard = cid != null && !cid.isEmpty() && cid.equalsIgnoreCase(row.cardId);
                boolean matchUid = uid != null && !uid.isEmpty() && uid.equals(row.uid);
                if (matchCard || matchUid) {
                    if (cid != null && !cid.isEmpty()) {
                        row.cardId = cid;
                    }
                    row.balance = sum.balance;
                    row.loyaltyPoints = sum.loyaltyPoints;
                    row.totalSpent = sum.totalSpent;
                    row.memberTier = sum.getTierKey();
                    row.cardStatus = sum.locked ? "locked" : "active";
                    updated = true;
                    break;
                }
            }
            if (updated) {
                applyAdminFilter();
            }
        } catch (Exception ignored) {
        }
    }

    public JDialog createMemberDetailDialog(CardModels.AdminUserCardRow row, String initialCard) {
        return AdminMemberDetailDialog.create(ctx, row, initialCard, this::applyAdminFilter);
    }

    public void openMemberDetailDialog(CardModels.AdminUserCardRow row, String initialCard) {
        if (!ctx.isAdminMode() || row == null) {
            return;
        }
        JDialog dlg = createMemberDetailDialog(row, initialCard);
        dlg.setVisible(true);
    }

    // ===== XỬ LÝ SỰ KIỆN NỘI BỘ =====

    private void applyAdminFilter() {
        String q = txtAdminSearch.getText().trim().toLowerCase(Locale.ROOT);
        int filterIdx = cboAdminFilter.getSelectedIndex();

        adminFilteredUsers.clear();
        adminTableModel.setRowCount(0);

        for (CardModels.AdminUserCardRow row : adminAllUsers) {
            if (filterIdx == 1 && row.hasCard()) continue;
            if (filterIdx == 2 && (!row.hasCard() || !"active".equalsIgnoreCase(row.cardStatus))) continue;
            if (filterIdx == 3 && (!row.hasCard()
                    || (!"locked".equalsIgnoreCase(row.cardStatus) && !"lost".equalsIgnoreCase(row.cardStatus)))) continue;

            if (!q.isEmpty()) {
                String haystack = (row.displayName + " " + row.email + " " + row.phoneNumber + " " + row.cardId + " " + row.uid)
                        .toLowerCase(Locale.ROOT);
                if (!haystack.contains(q)) continue;
            }

            adminFilteredUsers.add(row);
            String contact = !row.email.isEmpty() && !row.phoneNumber.isEmpty()
                    ? row.email + " | " + row.phoneNumber
                    : (!row.email.isEmpty() ? row.email : row.phoneNumber);
            adminTableModel.addRow(new Object[] {
                    row.selected,
                    row.displayName,
                    contact,
                    row.hasCard() ? row.cardId : "---",
                    row.getStatusLabel(),
                    ctx.getVndFormat().format(row.balance),
                    String.valueOf(row.loyaltyPoints),
                    row.getTierDisplay()
            });
        }
        updateAdminKpis();
    }

    private void updateAdminKpis() {
        int total = adminAllUsers.size();
        int active = 0;
        int unissued = 0;
        int locked = 0;
        for (CardModels.AdminUserCardRow r : adminAllUsers) {
            if (!r.hasCard() || "unissued".equalsIgnoreCase(r.cardStatus)) {
                unissued++;
            } else if ("locked".equalsIgnoreCase(r.cardStatus) || "lost".equalsIgnoreCase(r.cardStatus)) {
                locked++;
            } else {
                active++;
            }
        }
        lblAdminTotalUsers.setText(String.valueOf(total));
        lblAdminActiveCards.setText(String.valueOf(active));
        lblAdminUnissued.setText(String.valueOf(unissued));
        lblAdminLockedCards.setText(String.valueOf(locked));
    }

    private void selectByPredicate(Predicate<CardModels.AdminUserCardRow> predicate) {
        for (CardModels.AdminUserCardRow r : adminFilteredUsers) {
            r.selected = predicate.test(r);
        }
        applyAdminFilter();
    }

    private void onAddQuickUser() {
        JPanel p = new JPanel(new MigLayout("wrap 2, insets 6, gap 8", "[right][220!, fill]"));
        p.setBackground(Color.WHITE);
        JTextField tfName = UiTheme.textField("", "Nguyễn Văn B");
        JTextField tfEmail = UiTheme.textField("", "user@football.vn");
        JTextField tfPhone = UiTheme.textField("", "0912345678");
        JTextField tfDob = UiTheme.textField("01/01/2000", "dd/MM/yyyy");
        p.add(UiTheme.formLabel("Họ và tên:")); p.add(tfName, "h 30!");
        p.add(UiTheme.formLabel("Email:")); p.add(tfEmail, "h 30!");
        p.add(UiTheme.formLabel("Số điện thoại:")); p.add(tfPhone, "h 30!");
        p.add(UiTheme.formLabel("Ngày sinh:")); p.add(tfDob, "h 30!");

        int ok = JOptionPane.showConfirmDialog(ctx.getOwnerFrame(), p, "Thêm người dùng mới vào danh sách cấp thẻ",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (ok != JOptionPane.OK_OPTION) return;

        String name = tfName.getText().trim();
        if (name.isEmpty()) {
            ctx.showError("Vui lòng nhập họ và tên người dùng!");
            return;
        }
        CardModels.AdminUserCardRow row = new CardModels.AdminUserCardRow();
        row.uid = "local_" + (System.currentTimeMillis() % 100000);
        row.displayName = name;
        row.email = tfEmail.getText().trim();
        row.phoneNumber = tfPhone.getText().trim();
        row.dateOfBirth = tfDob.getText().trim();
        row.cardId = "";
        row.cardStatus = "unissued";
        row.selected = true;
        adminAllUsers.add(0, row);
        applyAdminFilter();
    }

    private List<CardModels.AdminUserCardRow> getSelectedAdminRows() {
        List<CardModels.AdminUserCardRow> selected = new ArrayList<>();
        for (CardModels.AdminUserCardRow r : adminAllUsers) {
            if (r.selected) {
                selected.add(r);
            }
        }
        if (selected.isEmpty() && tblAdminUsers.getSelectedRow() >= 0
                && tblAdminUsers.getSelectedRow() < adminFilteredUsers.size()) {
            selected.add(adminFilteredUsers.get(tblAdminUsers.getSelectedRow()));
        }
        return selected;
    }

    private void onBatchIssueCards() {
        List<CardModels.AdminUserCardRow> targets = getSelectedAdminRows();
        if (targets.isEmpty()) {
            ctx.showError("Hãy tích chọn ít nhất 1 người dùng trong bảng để cấp thẻ!");
            return;
        }

        String prefix = txtBatchPrefix.getText().trim();
        if (prefix.isEmpty()) prefix = "FC-2026-";
        int startNum = (Integer) spnBatchStartNum.getValue();
        String initPin = new String(txtBatchInitPin.getPassword()).trim();
        if (initPin.isEmpty()) initPin = "123456";
        if (initPin.length() < 4 || initPin.length() > CardConstants.PIN_MAX_SIZE) {
            ctx.showError("Mã PIN khởi tạo phải từ 4 đến " + CardConstants.PIN_MAX_SIZE + " ký tự!");
            return;
        }
        int initBalance;
        try {
            initBalance = Integer.parseInt(txtBatchInitBalance.getText().trim());
            if (initBalance < 0) {
                ctx.showError("Số dư nạp sẵn không được âm!");
                return;
            }
        } catch (NumberFormatException ex) {
            ctx.showError("Số dư nạp sẵn không hợp lệ!");
            return;
        }

        long alreadyHasCard = targets.stream().filter(CardModels.AdminUserCardRow::hasCard).count();
        String confirmMsg = "Cấp thẻ mới cho " + targets.size() + " người dùng?\n"
                + "- Định dạng mã thẻ: " + prefix + String.format("%04d", startNum) + " ...\n"
                + "- PIN mặc định: " + initPin + " | PUK mặc định: 888888\n"
                + "- Số dư ban đầu: " + ctx.getVndFormat().format(initBalance) + " VND\n"
                + "- Bảo mật: Chủ thẻ BẮT BUỘC đổi mã PIN & PUK ở lần đăng nhập đầu tiên."
                + (alreadyHasCard > 0 ? "\n- Lưu ý: " + alreadyHasCard + " người dùng đã có thẻ sẽ được CẤP LẠI thẻ mới (khóa AES/RSA mới)." : "");
        int confirm = JOptionPane.showConfirmDialog(ctx.getOwnerFrame(), confirmMsg, "Xác nhận cấp thẻ hàng loạt",
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (confirm != JOptionPane.YES_OPTION) return;

        final String finalPrefix = prefix;
        final String finalPin = initPin;
        final int finalBalance = initBalance;

        setAdminControlsEnabled(false);
        prgBatchIssue.setValue(0);
        prgBatchIssue.setString("Đang cấp thẻ 0/" + targets.size() + "...");

        new SwingWorker<String, Integer>() {
            private int nextSeq = startNum;
            private int successCount = 0;
            private final List<String> errors = new ArrayList<>();

            @Override
            protected String doInBackground() {
                for (int i = 0; i < targets.size(); i++) {
                    CardModels.AdminUserCardRow row = targets.get(i);
                    String cardId = finalPrefix + String.format("%04d", nextSeq++);
                    try {
                        Path cardFile = SmartCardService.getCardFilePath(PosContext.ADMIN_CARDS_DIR, cardId);
                        CardModels.MemberInfo info = new CardModels.MemberInfo(
                                cardId, row.uid, row.displayName, row.phoneNumber,
                                (row.dateOfBirth == null || row.dateOfBirth.isEmpty()) ? "01/01/2000" : row.dateOfBirth,
                                "Thành viên Sân Bóng"
                        );
                        SmartCardService.IssuedCardResult res = SmartCardService.issueCardForUser(
                                info, finalPin, finalBalance, cardFile);

                        if (ctx.getFirebaseService().isConnected() && row.uid != null && !row.uid.startsWith("local_")) {
                            ctx.getFirebaseService().syncCardToUser(row.uid, cardId, res.summary, res.rsaPublicKeyBase64);
                            if (finalBalance > 0) {
                                ctx.getFirebaseService().recordCardTransaction(
                                        row.uid, cardId, "topup", finalBalance, 0,
                                        "Admin cấp thẻ hàng loạt & nạp khởi tạo", "", "");
                            }
                        }

                        row.cardId = cardId;
                        row.cardStatus = "active";
                        row.balance = res.summary.balance;
                        row.loyaltyPoints = res.summary.loyaltyPoints;
                        row.memberTier = res.summary.getTierKey();
                        row.hasLocalEeprom = true;
                        row.selected = false;
                        successCount++;
                    } catch (Exception ex) {
                        errors.add(row.displayName + ": " + ex.getMessage());
                    }
                    publish(i + 1);
                }
                return null;
            }

            @Override
            protected void process(List<Integer> chunks) {
                int done = chunks.get(chunks.size() - 1);
                int pct = (int) Math.round((done * 100.0) / targets.size());
                prgBatchIssue.setValue(pct);
                prgBatchIssue.setString("Đang cấp thẻ " + done + "/" + targets.size() + " (" + pct + "%)");
            }

            @Override
            protected void done() {
                setAdminControlsEnabled(true);
                spnBatchStartNum.setValue(nextSeq);
                applyAdminFilter();
                prgBatchIssue.setValue(100);
                prgBatchIssue.setString("Hoàn tất cấp " + successCount + "/" + targets.size() + " thẻ!");

                StringBuilder msg = new StringBuilder();
                msg.append("Đã cấp thành công ").append(successCount).append("/").append(targets.size()).append(" thẻ thành viên!\n");
                msg.append("PIN mặc định: ").append(finalPin).append(" | PUK mặc định: 888888 (bắt buộc đổi PIN & PUK lần đầu đăng nhập)\n");
                msg.append("Thư mục lưu thẻ: ").append(PosContext.ADMIN_CARDS_DIR.toAbsolutePath());
                if (!errors.isEmpty()) {
                    msg.append("\n\nLỗi (").append(errors.size()).append("):\n");
                    for (String err : errors) msg.append("- ").append(err).append("\n");
                }
                JOptionPane.showMessageDialog(ctx.getOwnerFrame(), msg.toString(),
                        "Kết quả cấp thẻ hàng loạt",
                        errors.isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
            }
        }.execute();
    }

    private void onSetCardsLocked(boolean lock) {
        List<CardModels.AdminUserCardRow> selected = getSelectedAdminRows();
        List<CardModels.AdminUserCardRow> withCards = new ArrayList<>();
        for (CardModels.AdminUserCardRow r : selected) {
            if (r.hasCard()) withCards.add(r);
        }
        if (withCards.isEmpty()) {
            ctx.showError("Hãy chọn ít nhất 1 người dùng ĐÃ ĐƯỢC CẤP THẺ để " + (lock ? "khóa" : "mở khóa") + "!");
            return;
        }

        String adminPuk = "888888";
        String resetPin = "123456";
        String resetPuk = "888888";
        boolean useAdminSlotRecovery = false;
        if (!lock) {
            JPanel dlg = new JPanel(new MigLayout("wrap 2, insets 6, gap 8", "[right][220!, fill]"));
            dlg.setBackground(Color.WHITE);
            JCheckBox chkAdminRecovery = new JCheckBox("Khôi phục khẩn cấp bằng Khóa Quản trị (Slot 3)");
            chkAdminRecovery.setBackground(Color.WHITE);
            chkAdminRecovery.setFont(UiTheme.uiFont(Font.BOLD, 11));
            chkAdminRecovery.setForeground(UiTheme.BRAND_NAVY);
            chkAdminRecovery.setToolTipText("Dùng khi chủ thẻ quên cả PIN lẫn PUK cá nhân — giữ nguyên 100% dữ liệu mã hóa trên thẻ");

            JPasswordField pfPuk = UiTheme.passwordField("888888", "Mã PUK hiện tại (mặc định: 888888)");
            JPasswordField pfPin = UiTheme.passwordField("123456", "PIN đặt lại (4-8 ký tự)");
            JPasswordField pfNewPuk = UiTheme.passwordField("888888", "PUK đặt lại (4-8 ký tự)");
            pfNewPuk.setEnabled(false);

            chkAdminRecovery.addActionListener(ev -> {
                boolean emergency = chkAdminRecovery.isSelected();
                pfPuk.setEnabled(!emergency);
                pfNewPuk.setEnabled(emergency);
            });

            dlg.add(chkAdminRecovery, "span 2, alignx left, gapbottom 4");
            dlg.add(UiTheme.formLabel("Mã PUK hiện tại:")); dlg.add(pfPuk, "h 30!");
            dlg.add(UiTheme.formLabel("PIN đặt lại:")); dlg.add(pfPin, "h 30!");
            dlg.add(UiTheme.formLabel("PUK đặt lại (Slot 3):")); dlg.add(pfNewPuk, "h 30!");
            int ok = JOptionPane.showConfirmDialog(ctx.getOwnerFrame(), dlg,
                    "Mở khóa " + withCards.size() + " thẻ (PUK hoặc Khóa Quản trị Slot 3)",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (ok != JOptionPane.OK_OPTION) return;
            useAdminSlotRecovery = chkAdminRecovery.isSelected();
            adminPuk = new String(pfPuk.getPassword());
            resetPin = new String(pfPin.getPassword());
            resetPuk = new String(pfNewPuk.getPassword());
        } else {
            int ok = JOptionPane.showConfirmDialog(ctx.getOwnerFrame(),
                    "Bạn có chắc muốn KHÓA " + withCards.size() + " thẻ thành viên đã chọn?\nCác thẻ bị khóa sẽ không thể giao dịch cho đến khi Admin mở khóa lại.",
                    "Xác nhận khóa thẻ", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (ok != JOptionPane.YES_OPTION) return;
        }

        int success = 0;
        List<String> errors = new ArrayList<>();
        String activePosCardId = "";
        if (ctx.getCardService().isCardInserted()) {
            try {
                activePosCardId = ctx.getCardService().getCardId();
            } catch (Exception ignored) {
            }
        }

        for (CardModels.AdminUserCardRow row : withCards) {
            try {
                Path cardFile = SmartCardService.getCardFilePath(PosContext.ADMIN_CARDS_DIR, row.cardId);
                boolean isCurrentPosCard = ctx.getCardService().isCardInserted() && row.cardId.equals(activePosCardId);

                if (lock) {
                    if (isCurrentPosCard) {
                        ctx.getCardService().lockCardEmergency();
                    } else {
                        SmartCardService.lockCardFileOnDisk(cardFile);
                    }
                    if (ctx.getFirebaseService().isConnected() && row.uid != null && !row.uid.startsWith("local_")) {
                        ctx.getFirebaseService().updateUserCardStatus(row.uid, "locked");
                    }
                    row.cardStatus = "locked";
                } else {
                    if (useAdminSlotRecovery) {
                        if (isCurrentPosCard) {
                            ctx.getCardService().adminRecoverInsertedCardPinPuk(resetPin, resetPuk);
                        } else {
                            SmartCardService.adminRecoverPinPukOnDisk(cardFile, resetPin, resetPuk);
                        }
                    } else if (isCurrentPosCard) {
                        ctx.getCardService().unblockPinWithPuk(adminPuk, resetPin);
                    } else {
                        SmartCardService.unlockCardFileOnDisk(cardFile, adminPuk, resetPin);
                    }
                    if (ctx.getFirebaseService().isConnected() && row.uid != null && !row.uid.startsWith("local_")) {
                        ctx.getFirebaseService().updateUserCardStatus(row.uid, "active");
                    }
                    row.cardStatus = "active";
                }
                row.selected = false;
                success++;
            } catch (Exception ex) {
                errors.add(row.cardId + " (" + row.displayName + "): " + ex.getMessage());
            }
        }

        ctx.updateCardAndPinBadges();
        ctx.refreshCardSummary();
        applyAdminFilter();
        prgBatchIssue.setValue(100);
        prgBatchIssue.setString((lock ? "Đã khóa " : "Đã mở khóa ") + success + "/" + withCards.size() + " thẻ");

        StringBuilder msg = new StringBuilder();
        msg.append(lock ? "Đã KHÓA thành công " : "Đã MỞ KHÓA thành công ")
                .append(success).append("/").append(withCards.size()).append(" thẻ!");
        if (!errors.isEmpty()) {
            msg.append("\n\nLỗi:\n");
            for (String e : errors) msg.append("- ").append(e).append("\n");
        }
        JOptionPane.showMessageDialog(ctx.getOwnerFrame(), msg.toString(), "Cập nhật trạng thái thẻ",
                errors.isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
    }

    private void onTopUpSelectedUser() {
        if (!ctx.isAdminMode()) return;
        CardModels.AdminUserCardRow target = null;
        List<CardModels.AdminUserCardRow> checked = getSelectedAdminRows();
        if (!checked.isEmpty()) {
            target = checked.get(0);
        } else {
            int selectedRow = tblAdminUsers.getSelectedRow();
            if (selectedRow >= 0 && selectedRow < adminFilteredUsers.size()) {
                target = adminFilteredUsers.get(selectedRow);
            }
        }
        if (target == null) {
            ctx.showError("Hãy chọn hoặc tích chọn 1 thành viên trong bảng để nạp tiền vào thẻ!");
            return;
        }
        if (!target.hasCard()) {
            ctx.showError("Thành viên " + PosContext.safeFieldValue(target.displayName, target.uid)
                    + " chưa được cấp thẻ!\nVui lòng cấp thẻ trước khi nạp tiền.");
            return;
        }
        openMemberDetailDialog(target, "TOPUP");
    }

    private void onLoadSelectedCardToPos() {
        List<CardModels.AdminUserCardRow> selected = getSelectedAdminRows();
        if (selected.isEmpty() || !selected.get(0).hasCard()) {
            ctx.showError("Hãy chọn 1 người dùng ĐÃ CÓ THẺ để đưa vào đầu đọc POS!");
            return;
        }
        CardModels.AdminUserCardRow row = selected.get(0);
        Path cardFile = SmartCardService.getCardFilePath(PosContext.ADMIN_CARDS_DIR, row.cardId);
        if (!Files.isRegularFile(cardFile)) {
            ctx.showError("Không tìm thấy file EEPROM cục bộ cho thẻ " + row.cardId + " tại:\n"
                    + cardFile.toAbsolutePath() + "\nHãy cấp thẻ từ Admin trước.");
            return;
        }
        ctx.loadAdminCardFileToPos(cardFile, row.cardId);
    }

    private void onReplaceLostCard() {
        List<CardModels.AdminUserCardRow> selected = getSelectedAdminRows();
        if (selected.size() != 1 || !selected.get(0).hasCard()) {
            ctx.showError("Hãy chọn đúng 1 người dùng ĐÃ CÓ THẺ để cấp lại thẻ mới (giữ nguyên số dư & điểm)!");
            return;
        }
        CardModels.AdminUserCardRow row = selected.get(0);
        String oldCardId = row.cardId;
        String prefix = txtBatchPrefix.getText().trim();
        if (prefix.isEmpty()) prefix = "FC-2026-";
        int nextNum = (Integer) spnBatchStartNum.getValue();
        String newCardId = prefix + String.format("%04d", nextNum);

        String initPin = new String(txtBatchInitPin.getPassword()).trim();
        if (initPin.isEmpty()) initPin = "123456";
        if (initPin.length() < 4 || initPin.length() > CardConstants.PIN_MAX_SIZE) {
            ctx.showError("Mã PIN khởi tạo phải có từ 4 đến " + CardConstants.PIN_MAX_SIZE + " ký tự!");
            return;
        }

        Path oldFile = SmartCardService.getCardFilePath(PosContext.ADMIN_CARDS_DIR, oldCardId);
        int curBal = row.balance;
        int curPts = row.loyaltyPoints;
        int curSpent = row.totalSpent;
        if (Files.isRegularFile(oldFile)) {
            CardModels.CardSummary s = SmartCardService.readSummaryFromDisk(oldFile);
            if (s != null) {
                curBal = Math.max(curBal, s.balance);
                curPts = Math.max(curPts, s.loyaltyPoints);
                curSpent = Math.max(curSpent, s.totalSpent);
            }
        }

        int confirm = JOptionPane.showConfirmDialog(ctx.getOwnerFrame(),
                String.format(
                        "Xác nhận CẤP LẠI THẺ MỚI cho khách hàng?\n"
                                + "- Chủ thẻ: %s\n"
                                + "- Khóa vĩnh viễn thẻ cũ: %s\n"
                                + "- Mã thẻ mới: %s (PIN mặc định: %s | PUK mặc định: 888888)\n"
                                + "- Bảo mật: Chủ thẻ bắt buộc đổi PIN & PUK ở lần đăng nhập đầu tiên\n"
                                + "- Chuyển nguyên vẹn: Số dư %s VND | %d điểm | Hạng %s",
                        row.displayName, oldCardId, newCardId, initPin,
                        ctx.getVndFormat().format(curBal), curPts, row.getTierDisplay()),
                "Xác nhận cấp lại thẻ bị mất", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (confirm != JOptionPane.YES_OPTION) return;

        try {
            if (ctx.getCardService().isCardInserted()) {
                try {
                    if (oldCardId.equalsIgnoreCase(ctx.getCardService().getCardId())) {
                        ctx.getCardService().lockCardEmergency();
                        ctx.onEjectCard();
                    }
                } catch (Exception ignored) {
                }
            }

            Path newFile = SmartCardService.getCardFilePath(PosContext.ADMIN_CARDS_DIR, newCardId);
            CardModels.MemberInfo newInfo = new CardModels.MemberInfo(
                    newCardId, row.uid, row.displayName, row.phoneNumber,
                    (row.dateOfBirth == null || row.dateOfBirth.isEmpty()) ? "01/01/2000" : row.dateOfBirth,
                    "Thành viên Sân Bóng"
            );

            SmartCardService.IssuedCardResult res = SmartCardService.replaceLostCardForUser(
                    oldFile, newInfo, initPin, curBal, curPts, curSpent, newFile);

            if (ctx.getFirebaseService().isConnected() && row.uid != null && !row.uid.startsWith("local_")) {
                ctx.getFirebaseService().syncCardToUser(row.uid, newCardId, res.summary, res.rsaPublicKeyBase64);
                ctx.getFirebaseService().recordCardTransaction(
                        row.uid, newCardId, "replace_card", 0, 0,
                        "Cấp lại thẻ mới thay thế thẻ " + oldCardId + " (giữ nguyên số dư & điểm)", "", "");
            }

            row.cardId = newCardId;
            row.cardStatus = "active";
            row.balance = res.summary.balance;
            row.loyaltyPoints = res.summary.loyaltyPoints;
            row.totalSpent = res.summary.totalSpent;
            row.memberTier = res.summary.getTierKey();
            row.hasLocalEeprom = true;
            row.selected = false;

            spnBatchStartNum.setValue(nextNum + 1);
            applyAdminFilter();
            prgBatchIssue.setValue(100);
            prgBatchIssue.setString("Đã cấp lại thẻ " + newCardId + " thay cho " + oldCardId);

            JOptionPane.showMessageDialog(ctx.getOwnerFrame(),
                    String.format(
                            "CẤP LẠI THẺ THÀNH CÔNG!\n- Thẻ cũ %s đã bị khóa vĩnh viễn\n- Thẻ mới: %s (PIN: %s)\n- Số dư đã chuyển: %s VND | Điểm: %d điểm",
                            oldCardId, newCardId, initPin, ctx.getVndFormat().format(res.summary.balance), res.summary.loyaltyPoints),
                    "Cấp lại thẻ thành công", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            ctx.showError("Lỗi cấp lại thẻ: " + ex.getMessage());
        }
    }

    private void onExportCsv() {
        List<CardModels.AdminUserCardRow> rowsToExport = adminFilteredUsers.isEmpty() ? adminAllUsers : adminFilteredUsers;
        if (rowsToExport.isEmpty()) {
            ctx.showError("Không có dữ liệu người dùng để xuất!");
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Lưu danh sách thẻ thành viên (CSV)");
        chooser.setSelectedFile(new File("danh_sach_the_thanh_vien.csv"));
        if (chooser.showSaveDialog(ctx.getOwnerFrame()) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File target = chooser.getSelectedFile();
        if (!target.getName().toLowerCase(Locale.ROOT).endsWith(".csv")) {
            target = new File(target.getParentFile(), target.getName() + ".csv");
        }
        try (BufferedWriter bw = Files.newBufferedWriter(target.toPath(), StandardCharsets.UTF_8)) {
            bw.write('\uFEFF');
            bw.write("STT,Ma_The,Ho_Va_Ten,Email,So_Dien_Thoai,Trang_Thai,So_Du_VND,Diem_Tich_Luy,Hang_Thanh_Vien,Ma_Tai_Khoan_UID");
            bw.newLine();
            for (int i = 0; i < rowsToExport.size(); i++) {
                CardModels.AdminUserCardRow r = rowsToExport.get(i);
                bw.write(String.join(",",
                        String.valueOf(i + 1),
                        csvEscape(r.hasCard() ? r.cardId : ""),
                        csvEscape(r.displayName),
                        csvEscape(r.email),
                        csvEscape(r.phoneNumber),
                        csvEscape(r.getStatusLabel()),
                        String.valueOf(r.balance),
                        String.valueOf(r.loyaltyPoints),
                        csvEscape(r.getTierDisplay()),
                        csvEscape(r.uid)));
                bw.newLine();
            }
            JOptionPane.showMessageDialog(ctx.getOwnerFrame(),
                    "Đã xuất " + rowsToExport.size() + " dòng dữ liệu ra file:\n" + target.getAbsolutePath(),
                    "Xuất CSV thành công", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            ctx.showError("Lỗi xuất file CSV: " + ex.getMessage());
        }
    }

    private void setAdminControlsEnabled(boolean enabled) {
        btnBatchIssue.setEnabled(enabled);
        btnAdminTopUpSelected.setEnabled(enabled);
        btnAdminLockSelected.setEnabled(enabled);
        btnAdminUnlockSelected.setEnabled(enabled);
        btnAdminReplaceCard.setEnabled(enabled);
        btnAdminQrConfig.setEnabled(enabled);
    }

    private static UiTheme.RoundedPanel createAdminKpiCard(String title, JLabel valueLabel, Color accent, Color bg) {
        UiTheme.RoundedPanel card = new UiTheme.RoundedPanel(
                new MigLayout("wrap 1, fillx, insets 8 12 8 12, gapy 2", "[grow, fill]"),
                10, bg, UiTheme.BORDER_SUBTLE);
        JLabel lblTitle = new JLabel(title);
        lblTitle.setFont(UiTheme.uiFont(Font.BOLD, 11));
        lblTitle.setForeground(UiTheme.TEXT_MUTED);
        valueLabel.setFont(UiTheme.uiFont(Font.BOLD, 20));
        valueLabel.setForeground(accent);
        card.add(lblTitle);
        card.add(valueLabel);
        return card;
    }

    private static String csvEscape(String val) {
        if (val == null) return "";
        String s = val.replace("\"", "\"\"");
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            return "\"" + s + "\"";
        }
        return s;
    }

    private static int extractTrailingNumber(String cardId) {
        if (cardId == null) return 0;
        StringBuilder digits = new StringBuilder();
        for (int i = cardId.length() - 1; i >= 0; i--) {
            char c = cardId.charAt(i);
            if (Character.isDigit(c)) {
                digits.insert(0, c);
            } else {
                break;
            }
        }
        if (digits.length() == 0) return 0;
        try {
            return Integer.parseInt(digits.toString());
        } catch (NumberFormatException ex) {
            return 0;
        }
    }
}
