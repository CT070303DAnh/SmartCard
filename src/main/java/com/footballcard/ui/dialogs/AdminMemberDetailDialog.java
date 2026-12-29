package com.footballcard.ui.dialogs;

import com.footballcard.applet.CardConstants;
import com.footballcard.card.CardModels;
import com.footballcard.card.SmartCardService;
import com.footballcard.ui.PosContext;
import com.footballcard.ui.UiTheme;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * Hop thoai chi tiet thanh vien danh cho Admin voi 3 che do:
 * - VIEW  : Xem bang 11 truong + anh dai dien doc tu chip (Khe 3) & he thong
 * - EDIT  : Sua ho so & anh dai dien, ma hoa AES luu len chip & dong bo Firestore
 * - TOPUP : Cach 2 — Admin cong tien truc tiep vao the (ky so RSA + Khe 3, khong can PIN chu the)
 */
public final class AdminMemberDetailDialog {

    private AdminMemberDetailDialog() {}

    public static JDialog create(
            PosContext ctx,
            CardModels.AdminUserCardRow row,
            String initialCard,
            Runnable onAdminTableChanged) {
        JDialog dlg = new JDialog(
                ctx.getOwnerFrame(),
                "Hồ sơ thành viên — " + PosContext.safeFieldValue(row.displayName, row.uid),
                true);
        dlg.setSize(820, 610);
        dlg.setMinimumSize(new Dimension(740, 540));
        dlg.setLocationRelativeTo(ctx.getOwnerFrame());
        dlg.getContentPane().setBackground(UiTheme.BG_CANVAS);

        Path cardFile = row.hasCard() ? PosContext.resolveLocalCardFile(row.cardId) : null;
        boolean hasLocalCard = (cardFile != null && Files.isRegularFile(cardFile))
                || PosContext.isCardCurrentlyInserted(ctx.getCardService(), row.cardId);

        final CardModels.MemberInfo[] loadedInfo = new CardModels.MemberInfo[1];
        final byte[][] currentAvatar = new byte[1][];
        final byte[][] pendingAvatar = new byte[1][];
        final boolean[] avatarModified = new boolean[] { false };

        Runnable loadFromSources = () -> {
            CardModels.MemberInfo base = new CardModels.MemberInfo(
                    PosContext.safeFieldValue(row.cardId, ""),
                    PosContext.safeFieldValue(row.uid, ""),
                    PosContext.safeFieldValue(row.displayName, ""),
                    PosContext.safeFieldValue(row.phoneNumber, ""),
                    PosContext.safeFieldValue(row.dateOfBirth, ""),
                    PosContext.safeFieldValue(row.teamName, "")
            );
            byte[] av = null;
            if (hasLocalCard && cardFile != null && Files.isRegularFile(cardFile)) {
                SmartCardService.AdminCardProfile cardProfile = SmartCardService.adminReadProfileFromDisk(cardFile);
                if (cardProfile != null) {
                    if (cardProfile.memberInfo != null) {
                        CardModels.MemberInfo cm = cardProfile.memberInfo;
                        if (cm.cardId != null && !cm.cardId.isEmpty()) base.cardId = cm.cardId;
                        if (cm.firebaseUid != null && !cm.firebaseUid.isEmpty()) base.firebaseUid = cm.firebaseUid;
                        if (cm.fullName != null && !cm.fullName.isEmpty()) base.fullName = cm.fullName;
                        if (cm.phoneNumber != null && !cm.phoneNumber.isEmpty()) base.phoneNumber = cm.phoneNumber;
                        if (cm.dateOfBirth != null && !cm.dateOfBirth.isEmpty()) base.dateOfBirth = cm.dateOfBirth;
                        if (cm.teamName != null && !cm.teamName.isEmpty()) base.teamName = cm.teamName;
                    }
                    av = cardProfile.avatarBytes;
                    if (cardProfile.summary != null) {
                        row.balance = cardProfile.summary.balance;
                        row.loyaltyPoints = cardProfile.summary.loyaltyPoints;
                        row.totalSpent = cardProfile.summary.totalSpent;
                        row.memberTier = cardProfile.summary.getTierKey();
                        if (!"lost".equalsIgnoreCase(row.cardStatus)) {
                            row.cardStatus = cardProfile.summary.locked ? "locked" : "active";
                        }
                    }
                }
            }
            loadedInfo[0] = base;
            currentAvatar[0] = av;
            pendingAvatar[0] = av;
            avatarModified[0] = false;
        };
        loadFromSources.run();

        CardLayout dlgCards = new CardLayout();
        JPanel root = new JPanel(dlgCards);
        root.setBackground(UiTheme.BG_CANVAS);
        root.setBorder(new EmptyBorder(14, 14, 14, 14));

        // ===================== TRẠNG THÁI 1: VIEW (BẢNG + ẢNH) =====================
        JPanel viewContent = new JPanel(new MigLayout("fill, insets 4 0 0 0, gap 16 10", "[136!][grow, fill]", "[grow, fill][]"));
        viewContent.setOpaque(false);

        JPanel dlgViewAvatarCol = new JPanel(new MigLayout("wrap 1, insets 0, gapy 8", "[136!, center]"));
        dlgViewAvatarCol.setOpaque(false);
        UiTheme.AvatarView dlgViewAvatar = new UiTheme.AvatarView(
                108, 16, UiTheme.BG_SUBTLE, UiTheme.BORDER_STRONG, UiTheme.SLATE_BADGE_DOT);
        JLabel lblDlgViewAvatar = new JLabel(hasLocalCard ? "Chưa có ảnh" : "Chưa có thẻ cục bộ", SwingConstants.CENTER);
        lblDlgViewAvatar.setFont(UiTheme.uiFont(Font.PLAIN, 11));
        lblDlgViewAvatar.setForeground(UiTheme.TEXT_MUTED);
        dlgViewAvatarCol.add(dlgViewAvatar);
        dlgViewAvatarCol.add(lblDlgViewAvatar, "growx");

        DefaultTableModel dlgTableModel = new DefaultTableModel(new String[] { "Thông tin", "Giá trị" }, 0) {
            @Override
            public boolean isCellEditable(int r, int c) {
                return false;
            }
        };
        JTable tblDetail = new JTable(dlgTableModel);
        UiTheme.styleTable(tblDetail);
        tblDetail.setRowHeight(32);
        tblDetail.getColumnModel().getColumn(0).setPreferredWidth(175);
        tblDetail.getColumnModel().getColumn(0).setMaxWidth(210);
        tblDetail.getColumnModel().getColumn(1).setPreferredWidth(410);
        tblDetail.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int r, int c) {
                JLabel lbl = (JLabel) super.getTableCellRendererComponent(table, value, isSelected, hasFocus, r, c);
                lbl.setBorder(new EmptyBorder(0, 12, 0, 12));
                if (c == 0) {
                    lbl.setFont(UiTheme.uiFont(Font.BOLD, 12));
                    lbl.setForeground(UiTheme.TEXT_SECONDARY);
                    if (!isSelected) lbl.setBackground(UiTheme.BG_SUBTLE);
                } else {
                    if (!isSelected) lbl.setBackground(Color.WHITE);
                    String val = value == null ? "" : value.toString();
                    if (r == 0) {
                        lbl.setFont(UiTheme.uiFont(Font.BOLD, 13));
                        lbl.setForeground(UiTheme.BRAND_NAVY);
                    } else if (r == 7) {
                        lbl.setFont(UiTheme.uiFont(Font.BOLD, 12));
                        if ("Đang hoạt động".equals(val)) {
                            lbl.setForeground(UiTheme.EMERALD_TEXT);
                        } else if ("Đã khóa".equals(val) || "Báo mất".equals(val)) {
                            lbl.setForeground(UiTheme.RED_TEXT);
                        } else {
                            lbl.setForeground(UiTheme.AMBER_TEXT);
                        }
                    } else if (r == 8) {
                        lbl.setFont(UiTheme.uiFont(Font.BOLD, 13));
                        lbl.setForeground(UiTheme.BLUE_TEXT);
                    } else if (r == 9) {
                        lbl.setFont(UiTheme.uiFont(Font.BOLD, 13));
                        lbl.setForeground(UiTheme.EMERALD_TEXT);
                    } else {
                        lbl.setFont(UiTheme.uiFont(Font.PLAIN, 13));
                        lbl.setForeground(UiTheme.TEXT_PRIMARY);
                    }
                }
                return lbl;
            }
        });
        JScrollPane spDetail = UiTheme.cleanScrollPane(tblDetail);

        // ===================== TRẠNG THÁI 2: EDIT (FORM + ẢNH + LƯU) =====================
        JPanel editContent = new JPanel(new MigLayout("fillx, insets 4 0 0 0, gap 16", "[136!][grow, fill]", "[top]"));
        editContent.setOpaque(false);

        JPanel dlgEditAvatarCol = new JPanel(new MigLayout("wrap 1, insets 0, gapy 8", "[136!, center]"));
        dlgEditAvatarCol.setOpaque(false);
        UiTheme.AvatarView dlgEditAvatar = new UiTheme.AvatarView(
                108, 16, UiTheme.BG_SUBTLE, UiTheme.BORDER_STRONG, UiTheme.SLATE_BADGE_DOT);
        JLabel lblDlgEditAvatar = new JLabel(hasLocalCard ? "Chưa có ảnh" : "Cấp thẻ để lưu ảnh", SwingConstants.CENTER);
        lblDlgEditAvatar.setFont(UiTheme.uiFont(Font.PLAIN, 11));
        lblDlgEditAvatar.setForeground(UiTheme.TEXT_MUTED);

        JButton btnDlgPickAvatar = UiTheme.secondaryButton("Chọn ảnh", UiTheme.IconType.IMAGE);
        JButton btnDlgClearAvatar = UiTheme.secondaryButton("Xóa ảnh", null);
        btnDlgPickAvatar.setEnabled(hasLocalCard);
        btnDlgClearAvatar.setEnabled(hasLocalCard);
        if (!hasLocalCard) {
            btnDlgPickAvatar.setToolTipText("Người dùng chưa có file thẻ cục bộ — hãy cấp thẻ trước để lưu ảnh lên chip");
            btnDlgClearAvatar.setToolTipText("Người dùng chưa có file thẻ cục bộ");
        }

        btnDlgPickAvatar.addActionListener(e -> {
            JFileChooser chooser = new JFileChooser();
            chooser.setDialogTitle("Chọn ảnh đại diện thành viên (JPG / PNG)");
            chooser.setFileFilter(new FileNameExtensionFilter("Hình ảnh (JPG, JPEG, PNG)", "jpg", "jpeg", "png"));
            if (chooser.showOpenDialog(dlg) != JFileChooser.APPROVE_OPTION) return;
            try {
                byte[] compressed = SmartCardService.compressAvatarFromFile(chooser.getSelectedFile());
                pendingAvatar[0] = compressed;
                avatarModified[0] = true;
                dlgEditAvatar.setAvatarBytes(compressed);
                lblDlgEditAvatar.setText(String.format(Locale.US, "Sẵn sàng (%.1f KB)", compressed.length / 1024.0));
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(dlg, "Không thể xử lý ảnh: " + ex.getMessage(),
                        "Thông báo", JOptionPane.ERROR_MESSAGE);
            }
        });
        btnDlgClearAvatar.addActionListener(e -> {
            pendingAvatar[0] = null;
            avatarModified[0] = true;
            dlgEditAvatar.clearAvatar();
            lblDlgEditAvatar.setText("Sẽ xóa khi lưu");
        });

        dlgEditAvatarCol.add(dlgEditAvatar);
        dlgEditAvatarCol.add(lblDlgEditAvatar, "growx");
        dlgEditAvatarCol.add(btnDlgPickAvatar, "growx, h 32!");
        dlgEditAvatarCol.add(btnDlgClearAvatar, "growx, h 30!");

        JPanel editForm = new JPanel(new MigLayout("wrap 4, fillx, insets 0, gap 10 12",
                "[right, 130!][grow, fill][right, 108!][grow, fill]"));
        editForm.setOpaque(false);

        JTextField tfCardId = UiTheme.textField("", "Chưa cấp thẻ");
        tfCardId.setEditable(false);
        tfCardId.setBackground(UiTheme.BG_SUBTLE);
        tfCardId.setToolTipText("Mã thẻ định danh (dùng Cấp thẻ hoặc Cấp lại thẻ ở bảng Quản trị để thay đổi)");

        JTextField tfUid = UiTheme.textField("", "");
        tfUid.setEditable(false);
        tfUid.setBackground(UiTheme.BG_SUBTLE);

        JTextField tfEmail = UiTheme.textField("", "Chưa có email");
        tfEmail.setEditable(false);
        tfEmail.setBackground(UiTheme.BG_SUBTLE);

        JTextField tfFullName = UiTheme.textField("", "Nhập họ và tên");
        JTextField tfPhone = UiTheme.textField("", "10 chữ số (03/05/07/08/09...)");
        JTextField tfDob = UiTheme.textField("", "dd/MM/yyyy");
        JTextField tfTeam = UiTheme.textField("", "Tên đội bóng tham gia");

        editForm.add(UiTheme.formLabel("Mã thẻ thành viên:"));
        editForm.add(tfCardId, "h 36!");
        editForm.add(UiTheme.formLabel("Mã tài khoản:"));
        editForm.add(tfUid, "h 36!");

        editForm.add(UiTheme.formLabel("Họ và tên:"));
        editForm.add(tfFullName, "h 36!");
        editForm.add(UiTheme.formLabel("Email:"));
        editForm.add(tfEmail, "h 36!");

        editForm.add(UiTheme.formLabel("Số điện thoại:"));
        editForm.add(tfPhone, "h 36!");
        editForm.add(UiTheme.formLabel("Ngày sinh:"));
        editForm.add(tfDob, "h 36!");

        editForm.add(UiTheme.formLabel("Đội bóng:"));
        editForm.add(tfTeam, "span 3, h 36!");

        // ===================== TRẠNG THÁI 3: TOPUP (CÁCH 2 — ADMIN NẠP TIỀN TRỰC TIẾP) =====================
        JPanel topUpContent = new JPanel(new MigLayout("fill, insets 4 0 0 0, gap 16 10", "[136!][grow, fill]", "[grow, fill]"));
        topUpContent.setOpaque(false);

        JPanel dlgTopUpAvatarCol = new JPanel(new MigLayout("wrap 1, insets 0, gapy 8", "[136!, center]"));
        dlgTopUpAvatarCol.setOpaque(false);
        UiTheme.AvatarView dlgTopUpAvatar = new UiTheme.AvatarView(
                108, 16, UiTheme.BG_SUBTLE, UiTheme.BORDER_STRONG, UiTheme.SLATE_BADGE_DOT);
        JLabel lblDlgTopUpCardId = new JLabel(PosContext.safeFieldValue(row.cardId, "Chưa cấp thẻ"), SwingConstants.CENTER);
        lblDlgTopUpCardId.setFont(UiTheme.monoFont(Font.BOLD, 12));
        lblDlgTopUpCardId.setForeground(UiTheme.BRAND_NAVY);
        dlgTopUpAvatarCol.add(dlgTopUpAvatar);
        dlgTopUpAvatarCol.add(lblDlgTopUpCardId, "growx");

        JPanel topUpForm = new JPanel(new MigLayout("wrap 2, fillx, insets 0, gap 10 10", "[145!, right][grow, fill]"));
        topUpForm.setOpaque(false);

        JLabel lblTopUpMemberName = new JLabel();
        lblTopUpMemberName.setFont(UiTheme.uiFont(Font.BOLD, 15));
        lblTopUpMemberName.setForeground(UiTheme.BRAND_NAVY);

        JLabel lblTopUpStatus = new JLabel();
        lblTopUpStatus.setFont(UiTheme.uiFont(Font.BOLD, 12));

        JLabel lblTopUpCurrentBalance = new JLabel();
        lblTopUpCurrentBalance.setFont(UiTheme.uiFont(Font.BOLD, 18));
        lblTopUpCurrentBalance.setForeground(UiTheme.EMERALD_TEXT);

        JTextField tfAdminTopUpAmount = UiTheme.textField("", "Nhập số tiền cần cộng vào thẻ (VND)");
        JTextField tfAdminTopUpNote = UiTheme.textField("Admin nạp tiền trực tiếp tại quầy", "Ghi chú giao dịch nạp tiền");

        UiTheme.RoundedPanel topUpSummaryBox = new UiTheme.RoundedPanel(
                new MigLayout("wrap 2, fillx, insets 12 14 12 14, gap 10 6", "[130!, right][grow, fill]"),
                10, UiTheme.BG_SUBTLE, UiTheme.BORDER_SUBTLE);
        topUpSummaryBox.add(UiTheme.formLabel("Thành viên:"));
        topUpSummaryBox.add(lblTopUpMemberName, "growx");
        topUpSummaryBox.add(UiTheme.formLabel("Trạng thái thẻ:"));
        topUpSummaryBox.add(lblTopUpStatus, "growx");
        topUpSummaryBox.add(UiTheme.formLabel("Số dư hiện tại:"));
        topUpSummaryBox.add(lblTopUpCurrentBalance, "growx");

        topUpForm.add(topUpSummaryBox, "span 2, growx, gapbottom 4");
        topUpForm.add(UiTheme.formLabel("Số tiền nạp (VND):"));
        topUpForm.add(tfAdminTopUpAmount, "h 36!");

        int[] adminQuickAmounts = new int[] { 100000, 200000, 500000, 1000000 };
        for (int i = 0; i < adminQuickAmounts.length; i++) {
            int amt = adminQuickAmounts[i];
            JButton chip = UiTheme.quickChipButton("+" + ctx.getVndFormat().format(amt));
            chip.addActionListener(e -> tfAdminTopUpAmount.setText(String.valueOf(amt)));
            String cc = (i == 0) ? "span 2, split 4, growx, h 30!" : "growx, h 30!";
            topUpForm.add(chip, cc);
        }

        topUpForm.add(UiTheme.formLabel("Ghi chú giao dịch:"));
        topUpForm.add(tfAdminTopUpNote, "h 36!");

        boolean cardBlocked = "locked".equalsIgnoreCase(row.cardStatus) || "lost".equalsIgnoreCase(row.cardStatus);
        JLabel lblTopUpSecurityNote = new JLabel(
                !hasLocalCard
                        ? "Lưu ý: Chưa tìm thấy file thẻ cục bộ cho mã thẻ này — hãy cấp thẻ hoặc đưa thẻ vào đầu đọc POS trước."
                        : (cardBlocked
                                ? "Lưu ý: Thẻ đang bị khóa hoặc báo mất — cần mở khóa thẻ trước khi cộng tiền."
                                : "Xác thực bảo mật: Hệ thống tự động ký số RSA-1024 và xác minh Khóa Quản trị (Slot 3) trực tiếp trên chip thẻ."));
        lblTopUpSecurityNote.setFont(UiTheme.uiFont(hasLocalCard ? Font.PLAIN : Font.BOLD, 11));
        lblTopUpSecurityNote.setForeground(hasLocalCard && !cardBlocked ? UiTheme.TEXT_MUTED : UiTheme.AMBER_TEXT);
        topUpForm.add(lblTopUpSecurityNote, "span 2, growx, gaptop 2");

        // Hàm đồng bộ dữ liệu vào bảng VIEW, form EDIT và màn TOPUP
        Runnable syncDialogViews = () -> {
            CardModels.MemberInfo m = loadedInfo[0];
            dlg.setTitle("Hồ sơ thành viên — " + PosContext.safeFieldValue(m.fullName, row.uid));

            dlgTableModel.setRowCount(0);
            dlgTableModel.addRow(new Object[] { "Mã thẻ thành viên", PosContext.safeFieldValue(m.cardId, "Chưa cấp thẻ") });
            dlgTableModel.addRow(new Object[] { "Mã tài khoản", PosContext.safeFieldValue(m.firebaseUid, "---") });
            dlgTableModel.addRow(new Object[] { "Họ và tên", PosContext.safeFieldValue(m.fullName, "---") });
            dlgTableModel.addRow(new Object[] { "Email", PosContext.safeFieldValue(row.email, "---") });
            dlgTableModel.addRow(new Object[] { "Số điện thoại", PosContext.safeFieldValue(m.phoneNumber, "---") });
            dlgTableModel.addRow(new Object[] { "Ngày sinh", PosContext.safeFieldValue(m.dateOfBirth, "---") });
            dlgTableModel.addRow(new Object[] { "Đội bóng", PosContext.safeFieldValue(m.teamName, "---") });
            dlgTableModel.addRow(new Object[] { "Trạng thái thẻ", row.getStatusLabel() });
            dlgTableModel.addRow(new Object[] { "Hạng thành viên", "Hạng " + row.getTierDisplay() });
            dlgTableModel.addRow(new Object[] { "Số dư ví thẻ", ctx.getVndFormat().format(row.balance) + " VND" });
            dlgTableModel.addRow(new Object[] { "Điểm tích lũy", row.loyaltyPoints + " điểm" });

            lblTopUpMemberName.setText(PosContext.safeFieldValue(m.fullName, row.uid));
            lblDlgTopUpCardId.setText(PosContext.safeFieldValue(m.cardId, "Chưa cấp thẻ"));
            lblTopUpStatus.setText(row.getStatusLabel());
            if ("active".equalsIgnoreCase(row.cardStatus)) {
                lblTopUpStatus.setForeground(UiTheme.EMERALD_TEXT);
            } else if ("locked".equalsIgnoreCase(row.cardStatus) || "lost".equalsIgnoreCase(row.cardStatus)) {
                lblTopUpStatus.setForeground(UiTheme.RED_TEXT);
            } else {
                lblTopUpStatus.setForeground(UiTheme.AMBER_TEXT);
            }
            lblTopUpCurrentBalance.setText(ctx.getVndFormat().format(row.balance) + " VND");

            if (currentAvatar[0] != null && currentAvatar[0].length > 0) {
                String avLabel = String.format(Locale.US, "Trên thẻ (%.1f KB)", currentAvatar[0].length / 1024.0);
                dlgViewAvatar.setAvatarBytes(currentAvatar[0]);
                dlgEditAvatar.setAvatarBytes(currentAvatar[0]);
                dlgTopUpAvatar.setAvatarBytes(currentAvatar[0]);
                lblDlgViewAvatar.setText(avLabel);
                lblDlgEditAvatar.setText(avLabel);
            } else {
                dlgViewAvatar.clearAvatar();
                dlgEditAvatar.clearAvatar();
                dlgTopUpAvatar.clearAvatar();
                lblDlgViewAvatar.setText(hasLocalCard ? "Chưa có ảnh" : "Chưa có thẻ cục bộ");
                lblDlgEditAvatar.setText(hasLocalCard ? "Chưa có ảnh" : "Cấp thẻ để lưu ảnh");
            }

            tfCardId.setText(PosContext.safeFieldValue(m.cardId, ""));
            tfUid.setText(PosContext.safeFieldValue(m.firebaseUid, ""));
            tfEmail.setText(PosContext.safeFieldValue(row.email, ""));
            tfFullName.setText(PosContext.safeFieldValue(m.fullName, ""));
            tfPhone.setText(PosContext.safeFieldValue(m.phoneNumber, ""));
            tfDob.setText(PosContext.safeFieldValue(m.dateOfBirth, ""));
            tfTeam.setText(PosContext.safeFieldValue(m.teamName, ""));
        };
        syncDialogViews.run();

        // Nút thao tác ở màn VIEW
        JButton btnDlgReload = UiTheme.secondaryButton("Đọc lại từ thẻ", UiTheme.IconType.DOWNLOAD);
        btnDlgReload.setEnabled(hasLocalCard);
        btnDlgReload.addActionListener(e -> {
            loadFromSources.run();
            syncDialogViews.run();
            if (onAdminTableChanged != null) onAdminTableChanged.run();
            JOptionPane.showMessageDialog(dlg, "Đã đọc lại thông tin mới nhất từ thẻ thành công!",
                    "Thông báo", JOptionPane.INFORMATION_MESSAGE);
        });

        JButton btnDlgTopUp = UiTheme.primaryButton("Nạp tiền vào thẻ", UiTheme.IconType.WALLET);
        btnDlgTopUp.setEnabled(hasLocalCard && !cardBlocked);
        if (!hasLocalCard) {
            btnDlgTopUp.setToolTipText("Thành viên chưa có file thẻ cục bộ — vui lòng cấp thẻ trước");
        } else if (cardBlocked) {
            btnDlgTopUp.setToolTipText("Thẻ đang bị khóa hoặc báo mất — cần mở khóa trước khi nạp tiền");
        }
        btnDlgTopUp.addActionListener(e -> {
            tfAdminTopUpAmount.setText("");
            syncDialogViews.run();
            dlgCards.show(root, "TOPUP");
            SwingUtilities.invokeLater(tfAdminTopUpAmount::requestFocusInWindow);
        });

        JButton btnDlgEdit = UiTheme.infoButton("Sửa thông tin", UiTheme.IconType.EDIT);
        btnDlgEdit.addActionListener(e -> {
            pendingAvatar[0] = currentAvatar[0];
            avatarModified[0] = false;
            syncDialogViews.run();
            dlgCards.show(root, "EDIT");
            SwingUtilities.invokeLater(tfFullName::requestFocusInWindow);
        });

        JButton btnDlgClose = UiTheme.secondaryButton("Đóng", null);
        btnDlgClose.addActionListener(e -> dlg.dispose());

        viewContent.add(dlgViewAvatarCol, "aligny top");
        viewContent.add(spDetail, "grow, wrap");
        viewContent.add(btnDlgTopUp, "span 2, split 4, alignx left, gaptop 4, gapright 8, h 36!");
        viewContent.add(btnDlgEdit, "gapright 8, h 36!");
        viewContent.add(btnDlgReload, "gapright 8, h 36!");
        viewContent.add(btnDlgClose, "h 36!");

        UiTheme.RoundedPanel viewCard = UiTheme.createSectionCard(
                "Thông tin chi tiết thành viên",
                hasLocalCard
                        ? "Dữ liệu cá nhân, ảnh và ví thẻ được đọc từ chip thẻ & hệ thống quản trị"
                        : "Tài khoản chưa có file thẻ cục bộ — hiển thị hồ sơ quản trị từ hệ thống",
                UiTheme.IconType.USER, viewContent);

        // Nút thao tác ở màn TOPUP (Cách 2: Admin nạp tiền trực tiếp)
        JButton btnConfirmAdminTopUp = UiTheme.primaryButton("Cộng tiền vào thẻ", UiTheme.IconType.WALLET);
        btnConfirmAdminTopUp.setEnabled(hasLocalCard && !cardBlocked);
        btnConfirmAdminTopUp.addActionListener(e -> {
            try {
                if (!hasLocalCard) {
                    throw new SmartCardService.CardException("Không tìm thấy file thẻ cục bộ để cộng tiền!", 0x6A82);
                }
                if ("locked".equalsIgnoreCase(row.cardStatus) || "lost".equalsIgnoreCase(row.cardStatus)) {
                    throw new SmartCardService.CardException("Thẻ đang bị khóa hoặc báo mất! Hãy mở khóa trước khi nạp tiền.",
                            CardConstants.SW_CARD_LOCKED & 0xFFFF);
                }
                int amount = PosContext.parseVndAmount(tfAdminTopUpAmount.getText());
                if (amount <= 0) {
                    throw new SmartCardService.CardException("Số tiền nạp phải lớn hơn 0!",
                            CardConstants.SW_INVALID_AMOUNT & 0xFFFF);
                }
                String note = tfAdminTopUpNote.getText().trim();
                if (note.isEmpty()) {
                    note = "Admin nạp tiền trực tiếp tại quầy";
                }
                long expectedNewBalance = (long) row.balance + amount;
                int confirm = JOptionPane.showConfirmDialog(dlg,
                        String.format(
                                "Xác nhận ADMIN NẠP TIỀN trực tiếp vào thẻ?\n- Thành viên: %s (%s)\n- Số dư hiện tại: %s VND\n- Số tiền cộng: +%s VND\n- Số dư mới dự kiến: %s VND\n- Ghi chú: %s",
                                PosContext.safeFieldValue(loadedInfo[0].fullName, row.uid),
                                PosContext.safeFieldValue(row.cardId, ""),
                                ctx.getVndFormat().format(row.balance),
                                ctx.getVndFormat().format(amount),
                                ctx.getVndFormat().format(expectedNewBalance),
                                note),
                        "Xác nhận Admin nạp tiền", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                if (confirm != JOptionPane.YES_OPTION) {
                    return;
                }

                boolean isCurrentPosCard = PosContext.isCardCurrentlyInserted(ctx.getCardService(), row.cardId);
                SmartCardService.AdminTopUpResult topUpRes;
                if (isCurrentPosCard) {
                    topUpRes = ctx.getCardService().adminTopUpInsertedCard(amount);
                    if (ctx.getCardService().isPinVerifiedSession()) {
                        ctx.refreshCardSummary();
                    }
                } else {
                    topUpRes = SmartCardService.adminTopUpOnDisk(cardFile, amount);
                }

                if (topUpRes != null && topUpRes.summary != null) {
                    row.balance = topUpRes.summary.balance;
                    row.loyaltyPoints = topUpRes.summary.loyaltyPoints;
                    row.totalSpent = topUpRes.summary.totalSpent;
                    row.memberTier = topUpRes.summary.getTierKey();

                    if (ctx.getFirebaseService().isConnected()) {
                        ctx.getFirebaseService().syncCardToUser(row.uid, row.cardId, topUpRes.summary, null);
                        ctx.getFirebaseService().recordCardTransaction(
                                row.uid, row.cardId, "topup", amount, 0, note, "", topUpRes.rsaSignatureBase64);
                    }
                }

                tfAdminTopUpAmount.setText("");
                if (onAdminTableChanged != null) onAdminTableChanged.run();
                syncDialogViews.run();
                dlgCards.show(root, "VIEW");

                JOptionPane.showMessageDialog(dlg, String.format(
                        "ADMIN NẠP TIỀN THÀNH CÔNG!\n- Thành viên: %s (%s)\n- Đã cộng: +%s VND\n- Số dư mới trên thẻ: %s VND\n- Đã ký số RSA-1024 & lưu đồng bộ hệ thống.",
                        PosContext.safeFieldValue(loadedInfo[0].fullName, row.uid),
                        PosContext.safeFieldValue(row.cardId, ""),
                        ctx.getVndFormat().format(amount),
                        ctx.getVndFormat().format(row.balance)),
                        "Nạp tiền thành công", JOptionPane.INFORMATION_MESSAGE);
            } catch (NumberFormatException nfe) {
                JOptionPane.showMessageDialog(dlg, "Vui lòng nhập số tiền nạp hợp lệ (VND)!",
                        "Thông báo", JOptionPane.ERROR_MESSAGE);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(dlg, ex.getMessage(), "Thông báo", JOptionPane.ERROR_MESSAGE);
            }
        });

        JButton btnBackFromTopUp = UiTheme.secondaryButton("Quay lại", null);
        btnBackFromTopUp.addActionListener(e -> dlgCards.show(root, "VIEW"));

        topUpForm.add(btnConfirmAdminTopUp, "span 2, split 2, alignx left, gaptop 10, gapright 10, h 38!");
        topUpForm.add(btnBackFromTopUp, "h 38!");

        topUpContent.add(dlgTopUpAvatarCol, "aligny top");
        topUpContent.add(topUpForm, "growx");

        UiTheme.RoundedPanel topUpCard = UiTheme.createSectionCard(
                "Admin nạp tiền trực tiếp vào thẻ thành viên",
                "Cộng tiền trực tiếp vào chip thẻ cho thành viên không cần nhập PIN • Tự động lưu EEPROM & đồng bộ Firestore",
                UiTheme.IconType.WALLET, topUpContent);

        // Nút thao tác ở màn EDIT
        JButton btnDlgSave = UiTheme.primaryButton("Lưu", UiTheme.IconType.SAVE);
        btnDlgSave.addActionListener(e -> {
            try {
                String fullName = tfFullName.getText().trim();
                if (fullName.isEmpty()) {
                    throw new SmartCardService.CardException("Họ và tên không được để trống!", 0x6A80);
                }
                CardModels.MemberInfo updated = new CardModels.MemberInfo(
                        loadedInfo[0].cardId,
                        loadedInfo[0].firebaseUid,
                        fullName,
                        tfPhone.getText().trim(),
                        tfDob.getText().trim(),
                        tfTeam.getText().trim()
                );
                SmartCardService.validatePersonalInfo(updated);

                if (hasLocalCard) {
                    if (PosContext.isCardCurrentlyInserted(ctx.getCardService(), row.cardId)) {
                        ctx.getCardService().adminUpdateInsertedCardProfile(updated, pendingAvatar[0], avatarModified[0]);
                        ctx.onAdminEditedInsertedCardProfile(updated, pendingAvatar[0], avatarModified[0]);
                    } else {
                        CardModels.CardSummary s = SmartCardService.adminSaveProfileToDisk(
                                cardFile, updated, pendingAvatar[0], avatarModified[0]);
                        if (s != null) {
                            row.balance = s.balance;
                            row.loyaltyPoints = s.loyaltyPoints;
                            row.totalSpent = s.totalSpent;
                            row.memberTier = s.getTierKey();
                        }
                    }
                }

                if (ctx.getFirebaseService().isConnected()) {
                    ctx.getFirebaseService().updateUserProfile(
                            row.uid, updated.fullName, updated.phoneNumber, updated.dateOfBirth, updated.teamName);
                }

                row.displayName = updated.fullName;
                row.phoneNumber = updated.phoneNumber;
                row.dateOfBirth = updated.dateOfBirth;
                row.teamName = updated.teamName;
                loadedInfo[0] = updated;
                if (avatarModified[0]) {
                    currentAvatar[0] = pendingAvatar[0];
                    avatarModified[0] = false;
                }

                if (onAdminTableChanged != null) onAdminTableChanged.run();
                syncDialogViews.run();
                dlgCards.show(root, "VIEW");
                JOptionPane.showMessageDialog(dlg,
                        hasLocalCard
                                ? "Đã lưu thông tin & ảnh thành viên lên thẻ và hệ thống thành công!"
                                : "Đã lưu thông tin thành viên lên hệ thống thành công!",
                        "Thành công", JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(dlg, ex.getMessage(), "Thông báo", JOptionPane.ERROR_MESSAGE);
            }
        });

        JButton btnDlgCancel = UiTheme.secondaryButton("Hủy", null);
        btnDlgCancel.addActionListener(e -> {
            pendingAvatar[0] = currentAvatar[0];
            avatarModified[0] = false;
            syncDialogViews.run();
            dlgCards.show(root, "VIEW");
        });

        editForm.add(btnDlgSave, "span 4, split 2, alignx left, gaptop 10, gapright 10, h 38!");
        editForm.add(btnDlgCancel, "h 38!");

        editContent.add(dlgEditAvatarCol, "aligny top");
        editContent.add(editForm, "growx");

        UiTheme.RoundedPanel editCard = UiTheme.createSectionCard(
                "Chỉnh sửa thông tin thành viên",
                hasLocalCard
                        ? "Cập nhật ảnh đại diện và hồ sơ cá nhân, sau đó bấm Lưu để mã hóa lên thẻ & đồng bộ máy chủ"
                        : "Cập nhật hồ sơ cá nhân và bấm Lưu để đồng bộ lên máy chủ",
                UiTheme.IconType.EDIT, editContent);

        root.add(viewCard, "VIEW");
        root.add(editCard, "EDIT");
        root.add(topUpCard, "TOPUP");
        String targetCard = ("EDIT".equals(initialCard) || "TOPUP".equals(initialCard)) ? initialCard : "VIEW";
        dlgCards.show(root, targetCard);
        if ("TOPUP".equals(targetCard)) {
            SwingUtilities.invokeLater(tfAdminTopUpAmount::requestFocusInWindow);
        }

        dlg.setContentPane(root);
        return dlg;
    }
}
