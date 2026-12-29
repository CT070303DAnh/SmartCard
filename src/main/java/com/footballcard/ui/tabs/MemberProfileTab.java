package com.footballcard.ui.tabs;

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
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

/**
 * Tab 1 — Chu the:
 * - Khung tra cuu & lien ket khach hang (CHI hien thi khi dang nhap Admin)
 * - 3 trang thai CardLayout: LOCKED -> VIEW (bang trong cho bam Doc tu the) -> EDIT (form + anh)
 */
public class MemberProfileTab extends JPanel {

    public static final String STATE_LOCKED = "LOCKED";
    public static final String STATE_VIEW   = "VIEW";
    public static final String STATE_EDIT   = "EDIT";

    private final PosContext ctx;

    private final UiTheme.RoundedPanel memberSearchCard;
    private final JTextField txtSearchFirebaseUser;
    private final CardLayout memberProfileCardLayout;
    private final JPanel memberProfileContainer;
    private final JLabel lblLockedTitle;
    private final JLabel lblLockedSub;
    private final JButton btnLockedAction;

    private boolean memberTableLoaded = false;
    private final JLabel lblViewTableStatus;
    private final JButton btnEditView;
    private final UiTheme.AvatarView viewAvatarView;
    private final JLabel lblViewAvatarInfo;
    private final DefaultTableModel memberInfoTableModel;

    private final UiTheme.AvatarView profileAvatarView;
    private final JLabel lblAvatarInfo;
    private byte[] pendingAvatarBytes;
    private boolean avatarDirty;

    private final JTextField txtCardId;
    private final JTextField txtFirebaseUid;
    private final JTextField txtFullName;
    private final JTextField txtPhone;
    private final JTextField txtDob;
    private final JTextField txtTeamName;

    public MemberProfileTab(PosContext ctx) {
        super(new MigLayout("fill, insets 14, gapy 14, hidemode 3", "[grow, fill]", "[][grow, fill]"));
        this.ctx = ctx;
        setBackground(UiTheme.BG_CANVAS);

        // Card 1: Tra cứu khách hàng (CHỈ HIỂN THỊ KHI ĐĂNG NHẬP QUẢN TRỊ VIÊN)
        JPanel searchBody = new JPanel(new MigLayout("fillx, insets 0, gap 8", "[][grow, fill][]", "[]"));
        searchBody.setOpaque(false);
        txtSearchFirebaseUser = UiTheme.textField("", "Nhập Email, Số điện thoại hoặc mã tài khoản...");
        txtSearchFirebaseUser.addActionListener(e -> onFindFirebaseUser());
        JButton btnFindUser = UiTheme.infoButton("Tìm khách hàng", UiTheme.IconType.SEARCH);
        btnFindUser.addActionListener(e -> onFindFirebaseUser());
        searchBody.add(UiTheme.formLabel("Tra cứu:"));
        searchBody.add(txtSearchFirebaseUser, "h 34!");
        searchBody.add(btnFindUser, "h 34!");

        memberSearchCard = UiTheme.createSectionCard(
                "Tra cứu & liên kết tài khoản thành viên (Quản trị viên)",
                "Chỉ Quản trị viên có quyền tra cứu hồ sơ khách hàng từ ứng dụng đặt sân để gắn hoặc cập nhật thẻ",
                UiTheme.IconType.SEARCH, searchBody);
        memberSearchCard.setVisible(false);

        // Trạng thái 1 (LOCKED)
        UiTheme.RoundedPanel lockedCard = new UiTheme.RoundedPanel(
                new MigLayout("fill, insets 24", "[grow, fill]", "push[][][][]push"),
                12, UiTheme.BG_SURFACE, UiTheme.BORDER_SUBTLE);
        JLabel lockedIcon = new JLabel(new UiTheme.VectorIcon(UiTheme.IconType.LOCK, 42, UiTheme.SLATE_BADGE_DOT));
        lockedIcon.setHorizontalAlignment(SwingConstants.CENTER);
        lblLockedTitle = new JLabel("Vui lòng quẹt thẻ & nhập mã PIN", SwingConstants.CENTER);
        lblLockedTitle.setFont(UiTheme.uiFont(Font.BOLD, 15));
        lblLockedTitle.setForeground(UiTheme.TEXT_PRIMARY);
        lblLockedSub = new JLabel("Thông tin chủ thẻ chỉ hiển thị sau khi bạn quẹt thẻ và xác thực đúng mã PIN.", SwingConstants.CENTER);
        lblLockedSub.setFont(UiTheme.uiFont(Font.PLAIN, 12));
        lblLockedSub.setForeground(UiTheme.TEXT_MUTED);
        btnLockedAction = UiTheme.primaryButton("Quẹt thẻ ngay", UiTheme.IconType.CARD);
        btnLockedAction.addActionListener(e -> {
            if (!ctx.getCardService().isCardInserted()) {
                ctx.onInsertCard();
                return;
            }
            try {
                if (ctx.getCardService().getSummary().locked) {
                    ctx.selectTabByIndex(4);
                    return;
                }
            } catch (Exception ignored) {
            }
            ctx.onQuickVerifyPin();
        });

        lockedCard.add(lockedIcon, "alignx center, wrap, gapbottom 8");
        lockedCard.add(lblLockedTitle, "growx, wrap, gapbottom 4");
        lockedCard.add(lblLockedSub, "growx, wrap, gapbottom 16");
        lockedCard.add(btnLockedAction, "alignx center, w pref!, h 38!");

        // Trạng thái 2 (VIEW)
        JPanel viewContent = new JPanel(new MigLayout("fill, insets 4 0 0 0, gap 16 10", "[136!][grow, fill]", "[][grow, fill][]"));
        viewContent.setOpaque(false);

        lblViewTableStatus = new JLabel("Đã xác thực PIN — Hãy bấm 'Đọc thông tin từ thẻ' để giải mã và hiển thị dữ liệu vào bảng.");
        lblViewTableStatus.setFont(UiTheme.uiFont(Font.BOLD, 12));
        lblViewTableStatus.setForeground(UiTheme.BLUE_TEXT);

        JPanel viewAvatarCol = new JPanel(new MigLayout("wrap 1, insets 0, gapy 8", "[136!, center]"));
        viewAvatarCol.setOpaque(false);
        viewAvatarView = new UiTheme.AvatarView(
                108, 16, UiTheme.BG_SUBTLE, UiTheme.BORDER_STRONG, UiTheme.SLATE_BADGE_DOT);
        lblViewAvatarInfo = new JLabel("Chưa đọc từ thẻ", SwingConstants.CENTER);
        lblViewAvatarInfo.setFont(UiTheme.uiFont(Font.PLAIN, 11));
        lblViewAvatarInfo.setForeground(UiTheme.TEXT_MUTED);
        viewAvatarCol.add(viewAvatarView);
        viewAvatarCol.add(lblViewAvatarInfo, "growx");

        memberInfoTableModel = new DefaultTableModel(new String[] { "Thông tin", "Giá trị" }, 0) {
            @Override
            public boolean isCellEditable(int row, int col) {
                return false;
            }
        };
        JTable tblMemberInfo = new JTable(memberInfoTableModel);
        UiTheme.styleTable(tblMemberInfo);
        tblMemberInfo.setRowHeight(34);
        tblMemberInfo.getColumnModel().getColumn(0).setPreferredWidth(185);
        tblMemberInfo.getColumnModel().getColumn(0).setMaxWidth(220);
        tblMemberInfo.getColumnModel().getColumn(1).setPreferredWidth(360);
        tblMemberInfo.setDefaultRenderer(Object.class, new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable table, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                JLabel lbl = (JLabel) super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                lbl.setBorder(new EmptyBorder(0, 12, 0, 12));
                if (column == 0) {
                    lbl.setFont(UiTheme.uiFont(Font.BOLD, 12));
                    lbl.setForeground(UiTheme.TEXT_SECONDARY);
                    if (!isSelected) lbl.setBackground(UiTheme.BG_SUBTLE);
                } else {
                    if (!isSelected) lbl.setBackground(Color.WHITE);
                    if (row == 0) {
                        lbl.setFont(UiTheme.uiFont(Font.BOLD, 13));
                        lbl.setForeground(UiTheme.BRAND_NAVY);
                    } else if (row == 5) {
                        lbl.setFont(UiTheme.uiFont(Font.BOLD, 13));
                        lbl.setForeground(UiTheme.BLUE_TEXT);
                    } else if (row == 6) {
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

        JScrollPane spMemberInfo = UiTheme.cleanScrollPane(tblMemberInfo);

        JButton btnReadView = UiTheme.primaryButton("Đọc thông tin từ thẻ", UiTheme.IconType.DOWNLOAD);
        btnReadView.addActionListener(e -> onReadPersonalInfo());

        btnEditView = UiTheme.infoButton("Sửa thông tin", UiTheme.IconType.EDIT);
        btnEditView.setEnabled(false);
        btnEditView.setToolTipText("Bấm 'Đọc thông tin từ thẻ' trước để xem và sửa thông tin");
        btnEditView.addActionListener(e -> enterMemberEditMode());

        viewContent.add(lblViewTableStatus, "span 2, growx, wrap");
        viewContent.add(viewAvatarCol, "aligny top");
        viewContent.add(spMemberInfo, "grow, wrap");
        viewContent.add(btnReadView, "span 2, split 2, alignx left, gaptop 4, gapright 10, h 38!");
        viewContent.add(btnEditView, "h 38!");

        UiTheme.RoundedPanel viewCard = UiTheme.createSectionCard(
                "Thông tin chủ thẻ thành viên",
                "Dữ liệu cá nhân và ví thẻ được giải mã trực tiếp từ thẻ của bạn",
                UiTheme.IconType.USER, viewContent);

        // Trạng thái 3 (EDIT)
        JPanel profileContent = new JPanel(new MigLayout("fillx, insets 4 0 0 0, gap 16", "[136!][grow, fill]", "[top]"));
        profileContent.setOpaque(false);

        JPanel avatarCol = new JPanel(new MigLayout("wrap 1, insets 0, gapy 8", "[136!, center]"));
        avatarCol.setOpaque(false);
        profileAvatarView = new UiTheme.AvatarView(
                108, 16, UiTheme.BG_SUBTLE, UiTheme.BORDER_STRONG, UiTheme.SLATE_BADGE_DOT);
        lblAvatarInfo = new JLabel("Chưa có ảnh", SwingConstants.CENTER);
        lblAvatarInfo.setFont(UiTheme.uiFont(Font.PLAIN, 11));
        lblAvatarInfo.setForeground(UiTheme.TEXT_MUTED);

        JButton btnPickAvatar = UiTheme.secondaryButton("Chọn ảnh", UiTheme.IconType.IMAGE);
        btnPickAvatar.addActionListener(e -> onChooseAvatarImage());

        JButton btnClearAvatar = UiTheme.secondaryButton("Xóa ảnh", null);
        btnClearAvatar.addActionListener(e -> onClearAvatarImage());

        avatarCol.add(profileAvatarView);
        avatarCol.add(lblAvatarInfo, "growx");
        avatarCol.add(btnPickAvatar, "growx, h 32!");
        avatarCol.add(btnClearAvatar, "growx, h 30!");

        JPanel formBody = new JPanel(new MigLayout("wrap 4, fillx, insets 0, gap 10 12",
                "[right, 138!][grow, fill][right, 130!][grow, fill]"));
        formBody.setOpaque(false);
        txtCardId = UiTheme.textField("", "VD: FC-2026-0001");
        txtCardId.setEditable(false);
        txtCardId.setBackground(UiTheme.BG_SUBTLE);
        txtCardId.setToolTipText("Mã thẻ định danh (chỉ Quản trị viên được phép thay đổi)");
        txtFirebaseUid = UiTheme.textField("", "Tự điền khi liên kết tài khoản");
        txtFirebaseUid.setEditable(false);
        txtFirebaseUid.setBackground(UiTheme.BG_SUBTLE);
        txtFirebaseUid.setToolTipText("Mã tài khoản đồng bộ từ ứng dụng đặt sân (chỉ đọc)");
        txtFullName = UiTheme.textField("", "Nhập họ và tên chủ thẻ");
        txtPhone = UiTheme.textField("", "10 chữ số (03/05/07/08/09...)");
        txtDob = UiTheme.textField("", "dd/MM/yyyy");
        txtTeamName = UiTheme.textField("", "Tên đội bóng tham gia");

        formBody.add(UiTheme.formLabel("Mã thẻ thành viên:"));
        formBody.add(txtCardId, "h 36!");
        formBody.add(UiTheme.formLabel("Mã tài khoản:"));
        formBody.add(txtFirebaseUid, "h 36!");

        formBody.add(UiTheme.formLabel("Họ và tên:"));
        formBody.add(txtFullName, "h 36!");
        formBody.add(UiTheme.formLabel("Số điện thoại:"));
        formBody.add(txtPhone, "h 36!");

        formBody.add(UiTheme.formLabel("Ngày sinh:"));
        formBody.add(txtDob, "h 36!");
        formBody.add(UiTheme.formLabel("Đội bóng:"));
        formBody.add(txtTeamName, "h 36!");

        JButton btnSave = UiTheme.primaryButton("Lưu", UiTheme.IconType.SAVE);
        btnSave.addActionListener(e -> onSavePersonalInfo());

        JButton btnCancelEdit = UiTheme.secondaryButton("Hủy", null);
        btnCancelEdit.addActionListener(e -> onCancelMemberEdit());

        JButton btnReadEdit = UiTheme.secondaryButton("Đọc thông tin từ thẻ", UiTheme.IconType.DOWNLOAD);
        btnReadEdit.addActionListener(e -> onReadPersonalInfo());

        formBody.add(btnSave, "span 4, split 3, alignx left, gaptop 10, gapright 10, h 38!");
        formBody.add(btnCancelEdit, "gapright 10, h 38!");
        formBody.add(btnReadEdit, "h 38!");

        profileContent.add(avatarCol, "aligny top");
        profileContent.add(formBody, "growx");

        UiTheme.RoundedPanel formCard = UiTheme.createSectionCard(
                "Chỉnh sửa thông tin chủ thẻ",
                "Cập nhật ảnh đại diện và thông tin cá nhân, sau đó bấm Lưu để mã hóa lên thẻ",
                UiTheme.IconType.EDIT, profileContent);

        memberProfileCardLayout = new CardLayout();
        memberProfileContainer = new JPanel(memberProfileCardLayout);
        memberProfileContainer.setOpaque(false);
        memberProfileContainer.add(lockedCard, STATE_LOCKED);
        memberProfileContainer.add(viewCard, STATE_VIEW);
        memberProfileContainer.add(formCard, STATE_EDIT);
        memberProfileCardLayout.show(memberProfileContainer, STATE_LOCKED);

        add(memberSearchCard, "wrap");
        add(memberProfileContainer, "grow");
    }

    // ===== API ĐIỀU PHỐI TỪ MAINFRAME =====

    public String getCardIdText() {
        return txtCardId.getText().trim();
    }

    public String getFirebaseUidText() {
        return txtFirebaseUid.getText().trim();
    }

    public void setMemberTableLoaded(boolean loaded) {
        this.memberTableLoaded = loaded;
    }

    public void showState(String state) {
        memberProfileCardLayout.show(memberProfileContainer, state);
    }

    public void setAdminMode(boolean enableAdmin) {
        memberSearchCard.setVisible(enableAdmin);
        txtCardId.setEditable(enableAdmin);
        txtCardId.setBackground(enableAdmin ? Color.WHITE : UiTheme.BG_SUBTLE);
        if (!enableAdmin) {
            txtSearchFirebaseUser.setText("");
            if (!ctx.getCardService().isPinVerifiedSession()) {
                syncEditFieldsFromCurrentMember();
                showState(STATE_LOCKED);
            }
        }
    }

    public void updateLockedStatePrompt() {
        if (!ctx.getCardService().isCardInserted()) {
            lblLockedTitle.setText("Vui lòng quẹt thẻ & nhập mã PIN");
            lblLockedSub.setText("Thông tin chủ thẻ chỉ hiển thị sau khi bạn quẹt thẻ và xác thực đúng mã PIN.");
            btnLockedAction.setText("Quẹt thẻ ngay");
            btnLockedAction.setIcon(new UiTheme.VectorIcon(UiTheme.IconType.CARD, 15, Color.WHITE));
            btnLockedAction.putClientProperty("FlatLaf.style",
                    "background:#059669; hoverBackground:#047857; pressedBackground:#065F46;"
                            + "foreground:#FFFFFF; borderWidth:0; focusWidth:2; arc:8; margin:6,14,6,14");
            return;
        }
        boolean locked = false;
        try {
            locked = ctx.getCardService().getSummary().locked;
        } catch (Exception ignored) {
        }
        if (locked) {
            lblLockedTitle.setText("Thẻ hiện đang bị khóa");
            lblLockedSub.setText("Vui lòng chuyển sang tab Bảo mật và dùng mã PUK để mở khóa thẻ.");
            btnLockedAction.setText("Mở tab Bảo mật");
            btnLockedAction.setIcon(new UiTheme.VectorIcon(UiTheme.IconType.SHIELD, 15, Color.WHITE));
            btnLockedAction.putClientProperty("FlatLaf.style",
                    "background:#DC2626; hoverBackground:#B91C1C; pressedBackground:#991B1B;"
                            + "foreground:#FFFFFF; borderWidth:0; focusWidth:2; arc:8; margin:6,14,6,14");
        } else {
            lblLockedTitle.setText("Thẻ đã sẵn sàng — Vui lòng nhập mã PIN");
            lblLockedSub.setText("Xác thực mã PIN để đọc bảng thông tin chủ thẻ và chỉnh sửa hồ sơ của bạn.");
            btnLockedAction.setText("Nhập mã PIN");
            btnLockedAction.setIcon(new UiTheme.VectorIcon(UiTheme.IconType.KEY, 15, Color.WHITE));
            btnLockedAction.putClientProperty("FlatLaf.style",
                    "background:#2563EB; hoverBackground:#1D4ED8; pressedBackground:#1E40AF;"
                            + "foreground:#FFFFFF; borderWidth:0; focusWidth:2; arc:8; margin:6,14,6,14");
        }
    }

    public void updateViewTableStatus() {
        if (memberTableLoaded) {
            lblViewTableStatus.setText("Đã đọc thông tin trực tiếp từ thẻ. Bạn có thể bấm 'Sửa thông tin' để cập nhật hồ sơ.");
            lblViewTableStatus.setForeground(UiTheme.EMERALD_TEXT);
            btnEditView.setEnabled(true);
            btnEditView.setToolTipText("Chỉnh sửa thông tin cá nhân & ảnh đại diện trên thẻ");
        } else {
            lblViewTableStatus.setText("Đã xác thực PIN — Hãy bấm 'Đọc thông tin từ thẻ' để giải mã và hiển thị dữ liệu vào bảng.");
            lblViewTableStatus.setForeground(UiTheme.BLUE_TEXT);
            btnEditView.setEnabled(false);
            btnEditView.setToolTipText("Bấm 'Đọc thông tin từ thẻ' trước để xem và sửa thông tin");
            viewAvatarView.clearAvatar();
            lblViewAvatarInfo.setText("Chưa đọc từ thẻ");
            memberInfoTableModel.setRowCount(0);
        }
    }

    public void refreshMemberInfoTable() {
        memberInfoTableModel.setRowCount(0);
        if (!ctx.getCardService().isCardInserted() || !ctx.getCardService().isPinVerifiedSession() || !memberTableLoaded) {
            return;
        }
        CardModels.MemberInfo cur = ctx.getCurrentMember();
        String cid = cur != null ? cur.cardId : "";
        if (cid == null || cid.trim().isEmpty()) {
            try {
                cid = ctx.getCardService().getCardId();
            } catch (Exception ignored) {
            }
        }
        String tierText = "---";
        String balanceText = "0 VND";
        String pointsText = "0 điểm";
        try {
            CardModels.CardSummary s = ctx.getCardService().getSummary();
            tierText = "Hạng " + s.getTierName();
            balanceText = ctx.getVndFormat().format(s.balance) + " VND";
            pointsText = s.loyaltyPoints + " điểm";
        } catch (Exception ignored) {
        }
        memberInfoTableModel.addRow(new Object[] { "Mã thẻ thành viên", PosContext.safeFieldValue(cid, "Chưa gắn mã thẻ") });
        memberInfoTableModel.addRow(new Object[] { "Họ và tên", PosContext.safeFieldValue(cur != null ? cur.fullName : "", "---") });
        memberInfoTableModel.addRow(new Object[] { "Số điện thoại", PosContext.safeFieldValue(cur != null ? cur.phoneNumber : "", "---") });
        memberInfoTableModel.addRow(new Object[] { "Ngày sinh", PosContext.safeFieldValue(cur != null ? cur.dateOfBirth : "", "---") });
        memberInfoTableModel.addRow(new Object[] { "Đội bóng", PosContext.safeFieldValue(cur != null ? cur.teamName : "", "---") });
        memberInfoTableModel.addRow(new Object[] { "Hạng thành viên", tierText });
        memberInfoTableModel.addRow(new Object[] { "Số dư ví thẻ", balanceText });
        memberInfoTableModel.addRow(new Object[] { "Điểm tích lũy", pointsText });
    }

    public void syncEditFieldsFromCurrentMember() {
        CardModels.MemberInfo cur = ctx.getCurrentMember();
        if (cur == null) {
            cur = new CardModels.MemberInfo();
            ctx.setCurrentMember(cur);
        }
        String cid = cur.cardId != null ? cur.cardId : "";
        if (cid.isEmpty() && ctx.getCardService().isCardInserted() && ctx.getCardService().isPinVerifiedSession()) {
            try {
                cid = ctx.getCardService().getCardId();
            } catch (Exception ignored) {
            }
        }
        txtCardId.setText(cid != null ? cid : "");
        txtFirebaseUid.setText(cur.firebaseUid != null ? cur.firebaseUid : "");
        txtFullName.setText(cur.fullName != null ? cur.fullName : "");
        txtPhone.setText(cur.phoneNumber != null ? cur.phoneNumber : "");
        txtDob.setText(cur.dateOfBirth != null ? cur.dateOfBirth : "");
        txtTeamName.setText(cur.teamName != null ? cur.teamName : "");
    }

    public void applyLoadedAvatarToViews(byte[] avatarBytes) {
        pendingAvatarBytes = (avatarBytes != null && avatarBytes.length > 0) ? avatarBytes : null;
        avatarDirty = false;
        ctx.onAvatarVisualUpdated(pendingAvatarBytes);
        if (pendingAvatarBytes != null) {
            String infoText = String.format(Locale.US, "Trên thẻ (%.1f KB)", pendingAvatarBytes.length / 1024.0);
            profileAvatarView.setAvatarBytes(pendingAvatarBytes);
            lblAvatarInfo.setText(infoText);
            if (memberTableLoaded) {
                viewAvatarView.setAvatarBytes(pendingAvatarBytes);
                lblViewAvatarInfo.setText(infoText);
            } else {
                viewAvatarView.clearAvatar();
                lblViewAvatarInfo.setText("Chưa đọc từ thẻ");
            }
        } else {
            viewAvatarView.clearAvatar();
            profileAvatarView.clearAvatar();
            lblViewAvatarInfo.setText(memberTableLoaded ? "Chưa có ảnh" : "Chưa đọc từ thẻ");
            lblAvatarInfo.setText("Chưa có ảnh");
        }
    }

    public void clearOnMaskedOrReset(boolean clearEditFields) {
        memberTableLoaded = false;
        if (clearEditFields) {
            txtCardId.setText("");
            txtFirebaseUid.setText("");
            txtFullName.setText("");
            txtPhone.setText("");
            txtDob.setText("");
            txtTeamName.setText("");
            pendingAvatarBytes = null;
            avatarDirty = false;
            profileAvatarView.clearAvatar();
            lblAvatarInfo.setText("Chưa có ảnh");
        }
        viewAvatarView.clearAvatar();
        lblViewAvatarInfo.setText("Chưa đọc từ thẻ");
        memberInfoTableModel.setRowCount(0);
        updateViewTableStatus();
        updateLockedStatePrompt();
        showState(STATE_LOCKED);
    }

    // ===== XỬ LÝ SỰ KIỆN TRONG TAB CHỦ THẺ =====

    private void enterMemberEditMode() {
        if (!ctx.getCardService().isPinVerifiedSession() && !ctx.isAdminMode()) {
            ctx.showError("Vui lòng quẹt thẻ và xác thực mã PIN trước khi sửa thông tin!");
            return;
        }
        if (!memberTableLoaded && !ctx.isAdminMode()) {
            ctx.showError("Vui lòng bấm 'Đọc thông tin từ thẻ' trước khi sửa thông tin!");
            return;
        }
        syncEditFieldsFromCurrentMember();
        showState(STATE_EDIT);
        SwingUtilities.invokeLater(txtFullName::requestFocusInWindow);
    }

    private void onCancelMemberEdit() {
        syncEditFieldsFromCurrentMember();
        if (avatarDirty) {
            byte[] onCardAvatar = null;
            if (ctx.getCardService().isCardInserted() && ctx.getCardService().isPinVerifiedSession()) {
                try {
                    onCardAvatar = ctx.getCardService().readAvatar();
                } catch (Exception ignored) {
                }
            }
            applyLoadedAvatarToViews(onCardAvatar);
        }
        if (ctx.getCardService().isCardInserted() && ctx.getCardService().isPinVerifiedSession()) {
            refreshMemberInfoTable();
            showState(STATE_VIEW);
        } else {
            showState(STATE_LOCKED);
        }
    }

    private void onChooseAvatarImage() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Chọn ảnh đại diện chủ thẻ (JPG / PNG)");
        chooser.setFileFilter(new FileNameExtensionFilter("Hình ảnh (JPG, JPEG, PNG)", "jpg", "jpeg", "png"));
        if (chooser.showOpenDialog(ctx.getOwnerFrame()) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        try {
            byte[] compressed = SmartCardService.compressAvatarFromFile(chooser.getSelectedFile());
            pendingAvatarBytes = compressed;
            avatarDirty = true;
            profileAvatarView.setAvatarBytes(compressed);
            lblAvatarInfo.setText(String.format(Locale.US, "Sẵn sàng (%.1f KB)", compressed.length / 1024.0));
        } catch (Exception ex) {
            ctx.showError("Không thể xử lý ảnh: " + ex.getMessage());
        }
    }

    private void onClearAvatarImage() {
        pendingAvatarBytes = null;
        avatarDirty = true;
        profileAvatarView.clearAvatar();
        lblAvatarInfo.setText("Sẽ xóa khi lưu");
    }

    private void onFindFirebaseUser() {
        if (!ctx.isAdminMode()) {
            ctx.showError("Chỉ Quản trị viên mới có quyền tra cứu thông tin thành viên!");
            return;
        }
        String keyword = txtSearchFirebaseUser.getText().trim();
        if (keyword.isEmpty()) {
            ctx.showError("Vui lòng nhập Email, Số điện thoại hoặc mã tài khoản cần tìm!");
            return;
        }
        if (!ctx.getFirebaseService().isConnected()) {
            ctx.showError("Chưa kết nối máy chủ! Vui lòng bấm 'Đồng bộ' ở thanh trên cùng.");
            return;
        }
        try {
            Map<String, Object> user = ctx.getFirebaseService().findUserByEmailOrPhone(keyword);
            if (user == null) {
                ctx.showError("Không tìm thấy khách hàng phù hợp.");
                return;
            }
            txtFirebaseUid.setText(String.valueOf(user.getOrDefault("uid", "")));
            txtFullName.setText(String.valueOf(user.getOrDefault("displayName", "")));
            txtPhone.setText(String.valueOf(user.getOrDefault("phoneNumber", "")));
            txtDob.setText(String.valueOf(user.getOrDefault("dateOfBirth", "")));
            txtTeamName.setText(String.valueOf(user.getOrDefault("teamName", "")));
            if (user.get("cardId") != null && !String.valueOf(user.get("cardId")).isEmpty()) {
                txtCardId.setText(String.valueOf(user.get("cardId")));
            }
            showState(STATE_EDIT);

            Object avatarUrlObj = user.get("avatarUrl");
            if (avatarUrlObj != null && !String.valueOf(avatarUrlObj).trim().isEmpty()) {
                final String url = String.valueOf(avatarUrlObj).trim();
                lblAvatarInfo.setText("Đang tải ảnh...");
                new SwingWorker<byte[], Void>() {
                    @Override
                    protected byte[] doInBackground() {
                        try {
                            return SmartCardService.compressAvatarFromUrl(url);
                        } catch (Exception ignored) {
                            return null;
                        }
                    }

                    @Override
                    protected void done() {
                        try {
                            byte[] imgBytes = get();
                            if (imgBytes != null && imgBytes.length > 0) {
                                pendingAvatarBytes = imgBytes;
                                avatarDirty = true;
                                profileAvatarView.setAvatarBytes(imgBytes);
                                lblAvatarInfo.setText(String.format(Locale.US, "Từ hồ sơ (%.1f KB)", imgBytes.length / 1024.0));
                            } else if (pendingAvatarBytes == null) {
                                lblAvatarInfo.setText("Chưa có ảnh");
                            }
                        } catch (Exception ignored) {
                        }
                    }
                }.execute();
            }

            JOptionPane.showMessageDialog(ctx.getOwnerFrame(), "Đã tải hồ sơ khách hàng: " + txtFullName.getText());
        } catch (Exception ex) {
            ctx.showError("Lỗi tìm khách hàng: " + ex.getMessage());
        }
    }

    private void onSavePersonalInfo() {
        try {
            CardModels.MemberInfo info = new CardModels.MemberInfo(
                    txtCardId.getText(),
                    txtFirebaseUid.getText(),
                    txtFullName.getText(),
                    txtPhone.getText(),
                    txtDob.getText(),
                    txtTeamName.getText());
            ctx.getCardService().savePersonalInfo(info);
            if (avatarDirty) {
                ctx.getCardService().saveAvatar(pendingAvatarBytes);
                applyLoadedAvatarToViews(pendingAvatarBytes);
            }
            if (info.cardId != null && !info.cardId.trim().isEmpty()) {
                Path unifiedPath = SmartCardService.getCardFilePath(PosContext.ADMIN_CARDS_DIR, info.cardId);
                Path currentPath = ctx.getCardService().getStoragePath();
                boolean wasDefaultTemp = currentPath != null
                        && currentPath.getFileName().toString().equalsIgnoreCase("virtual_card.eeprom");
                ctx.getCardService().migrateStoragePath(unifiedPath, wasDefaultTemp);
            }
            ctx.setCurrentMember(info);
            memberTableLoaded = true;
            applyLoadedAvatarToViews(pendingAvatarBytes);
            ctx.onHolderIdentityUpdated(info.cardId, info.fullName);

            ctx.syncCardStateToFirebase(true);
            ctx.refreshCardSummary();
            refreshMemberInfoTable();
            updateViewTableStatus();
            showState(STATE_VIEW);
            ctx.syncAdminRowFromCurrentCard();
            ctx.loadBookingsSilently();
            JOptionPane.showMessageDialog(ctx.getOwnerFrame(), "Đã lưu thông tin & ảnh chủ thẻ thành công!");
        } catch (Exception ex) {
            ctx.showError(ex.getMessage());
        }
    }

    private void onReadPersonalInfo() {
        try {
            CardModels.MemberInfo info = ctx.getCardService().readPersonalInfo();
            byte[] avatar = ctx.getCardService().readAvatar();
            memberTableLoaded = true;
            applyLoadedAvatarToViews(avatar);
            if (info == null || ((info.cardId == null || info.cardId.isEmpty())
                    && (info.fullName == null || info.fullName.isEmpty()))) {
                ctx.setCurrentMember(new CardModels.MemberInfo());
                syncEditFieldsFromCurrentMember();
                refreshMemberInfoTable();
                updateViewTableStatus();
                showState(STATE_VIEW);
                JOptionPane.showMessageDialog(ctx.getOwnerFrame(),
                        "Thẻ này chưa có thông tin cá nhân.\nHãy bấm 'Sửa thông tin' để cập nhật hồ sơ chủ thẻ.",
                        "Thông báo", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            ctx.setCurrentMember(info);
            syncEditFieldsFromCurrentMember();
            ctx.onHolderIdentityUpdated(info.cardId, info.fullName);
            refreshMemberInfoTable();
            updateViewTableStatus();
            showState(STATE_VIEW);
            JOptionPane.showMessageDialog(ctx.getOwnerFrame(), "Đã đọc thông tin & ảnh chủ thẻ thành công!");
        } catch (Exception ex) {
            ctx.showError(ex.getMessage());
        }
    }
}
