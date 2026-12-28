package com.footballcard.ui;

import com.footballcard.applet.CardConstants;
import com.footballcard.card.CardModels;
import com.footballcard.card.SmartCardService;
import com.footballcard.card.TopUpQrService;
import com.footballcard.config.EnvConfig;
import com.footballcard.firebase.FirebaseSyncService;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.AncestorEvent;
import javax.swing.event.AncestorListener;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.io.BufferedWriter;
import java.io.File;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Giao diện POS quản lý Thẻ Thành Viên Sân Bóng (NetBeans + jCardSim +
 * Firebase).
 */
public class MainFrame extends JFrame {

    private final SmartCardService cardService = new SmartCardService();
    private final FirebaseSyncService firebaseService = new FirebaseSyncService();
    private final NumberFormat vndFormat = NumberFormat.getNumberInstance(new Locale("vi", "VN"));
    private static final DateTimeFormatter RSA_TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault());

    // Phân quyền chế độ Nhân viên POS vs. Quản trị Admin (mật khẩu đọc từ file môi trường .env: ADMIN_PASSCODE)
    private boolean isAdminMode = false;
    private JTabbedPane mainTabs;
    private JPanel adminTabPanel;
    private UiTheme.RoundedPanel changePukCard;
    private JButton btnAdminAuth;
    private JButton btnAdminReplaceCard;

    // Thanh trạng thái trên cùng
    private UiTheme.StatusPill lblCardStatus;
    private UiTheme.StatusPill lblPinStatus;
    private UiTheme.StatusPill lblFirebaseStatus;

    // Bảng mô phỏng thẻ bên trái
    private UiTheme.AvatarView cardAvatarView;
    private JLabel lblVisualCardId;
    private JLabel lblVisualHolder;
    private JLabel lblVisualTier;
    private JLabel lblVisualBalance;
    private JLabel lblVisualPoints;
    private JLabel lblVisualSpent;
    private JLabel lblVisualTries;
    private JProgressBar prgTierProgress;
    private JLabel lblTierNextHint;
    private UiTheme.RoundedPanel rsaStatusCard;
    private UiTheme.StatusPill lblRsaStatus;
    private JLabel lblRsaLastDetail;

    // Tab 1: Thông tin chủ thẻ & Ảnh đại diện
    private static final String MEMBER_STATE_LOCKED = "LOCKED";
    private static final String MEMBER_STATE_VIEW = "VIEW";
    private static final String MEMBER_STATE_EDIT = "EDIT";
    private UiTheme.RoundedPanel memberSearchCard;
    private JTextField txtSearchFirebaseUser;
    private CardLayout memberProfileCardLayout;
    private JPanel memberProfileContainer;
    private JLabel lblLockedTitle;
    private JLabel lblLockedSub;
    private JButton btnLockedAction;
    private boolean memberTableLoaded = false;
    private JLabel lblViewTableStatus;
    private JButton btnEditView;
    private UiTheme.AvatarView viewAvatarView;
    private JLabel lblViewAvatarInfo;
    private DefaultTableModel memberInfoTableModel;
    private JTable tblMemberInfo;
    private UiTheme.AvatarView profileAvatarView;
    private JLabel lblAvatarInfo;
    private byte[] pendingAvatarBytes;
    private boolean avatarDirty;
    private JTextField txtCardId;
    private JTextField txtFirebaseUid;
    private JTextField txtFullName;
    private JTextField txtPhone;
    private JTextField txtDob;
    private JTextField txtTeamName;

    // Tab 2: Nạp tiền, dịch vụ & lịch sử giao dịch
    private final Set<Long> creditedPayOsOrders = ConcurrentHashMap.newKeySet();
    private JTextField txtTopUpAmount;
    private JComboBox<CardModels.ServiceItem> cboServices;
    private JSpinner spnServiceQty;
    private DefaultTableModel txTableModel;

    // Tab 3: Check-in đơn đặt sân
    private DefaultTableModel bookingTableModel;
    private JTable tblBookings;
    private List<CardModels.BookingItem> loadedBookings = new ArrayList<>();
    private JTextField txtManualBookingAmount;

    // Tab 4: Tích điểm & Đổi quà
    private JList<CardModels.RewardItem> lstRewards;
    private DefaultListModel<CardModels.RewardItem> rewardListModel;

    // Tab 5: Bảo mật (PIN / PUK / Khóa thẻ)
    private JPasswordField txtPinVerify;
    private JPasswordField txtNewPin;
    private JPasswordField txtConfirmNewPin;
    private JPasswordField txtOldPuk;
    private JPasswordField txtNewPuk;
    private JPasswordField txtConfirmNewPuk;
    private JPasswordField txtPuk;
    private JPasswordField txtResetPin;

    // Tab 6: Quản trị Admin (Cấp thẻ hàng loạt, Mở / Khóa thẻ người dùng)
    private static final Path ADMIN_CARDS_DIR = Paths.get("data", "cards");
    private final List<CardModels.AdminUserCardRow> adminAllUsers = new ArrayList<>();
    private final List<CardModels.AdminUserCardRow> adminFilteredUsers = new ArrayList<>();
    private JLabel lblAdminTotalUsers;
    private JLabel lblAdminActiveCards;
    private JLabel lblAdminUnissued;
    private JLabel lblAdminLockedCards;
    private JTextField txtAdminSearch;
    private JComboBox<String> cboAdminFilter;
    private DefaultTableModel adminTableModel;
    private JTable tblAdminUsers;
    private JTextField txtBatchPrefix;
    private JSpinner spnBatchStartNum;
    private JPasswordField txtBatchInitPin;
    private JTextField txtBatchInitBalance;
    private JProgressBar prgBatchIssue;
    private JButton btnBatchIssue;
    private JButton btnAdminTopUpSelected;
    private JButton btnAdminLockSelected;
    private JButton btnAdminUnlockSelected;
    private JButton btnAdminQrConfig;

    private CardModels.MemberInfo currentMember = new CardModels.MemberInfo();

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

    private void initServices() {
        cardService.setSignatureAuditListener(rec -> {
            if (SwingUtilities.isEventDispatchThread()) {
                updateRsaSecurityBadge(rec);
            } else {
                SwingUtilities.invokeLater(() -> updateRsaSecurityBadge(rec));
            }
        });
        firebaseService.tryConnect();
        updateFirebaseBadge();
        reloadServicesAndRewards();
        onAdminLoadUsers(true);
    }

    private void initUI() {
        setLayout(new MigLayout("fill, insets 14, gap 14", "[310!, fill][grow, fill]", "[][grow, fill]"));

        add(buildTopBar(), "span 2, growx, wrap");
        add(buildLeftCardPanel(), "growy, h 0::");

        mainTabs = new JTabbedPane();
        mainTabs.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        mainTabs.setFont(UiTheme.uiFont(Font.BOLD, 12));
        mainTabs.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        mainTabs.addTab("Chủ thẻ",
                new UiTheme.VectorIcon(UiTheme.IconType.USER, 14, UiTheme.BRAND_NAVY),
                buildTabPersonalInfo());
        mainTabs.addTab("Nạp & Dịch vụ",
                new UiTheme.VectorIcon(UiTheme.IconType.WALLET, 14, UiTheme.BRAND_NAVY),
                buildTabFinance());
        mainTabs.addTab("Đặt sân",
                new UiTheme.VectorIcon(UiTheme.IconType.CALENDAR, 14, UiTheme.BRAND_NAVY),
                buildTabBookings());
        mainTabs.addTab("Đổi quà",
                new UiTheme.VectorIcon(UiTheme.IconType.GIFT, 14, UiTheme.BRAND_NAVY),
                buildTabRewards());
        mainTabs.addTab("Bảo mật",
                new UiTheme.VectorIcon(UiTheme.IconType.SHIELD, 14, UiTheme.BRAND_NAVY),
                buildTabSecurity());
        adminTabPanel = buildTabAdmin();
        // Mặc định chạy ở Chế độ Quầy POS (ẩn Tab Quản trị & Đổi PUK cho tới khi đăng nhập Admin)
        add(mainTabs, "grow, h 0::");
    }

    // =========================================================================
    // THANH TRÊN CÙNG & THẺ THÀNH VIÊN BÊN TRÁI
    // =========================================================================

    private JPanel buildTopBar() {
        UiTheme.RoundedPanel panel = new UiTheme.RoundedPanel(
                new MigLayout("insets 10 16 10 16, fillx", "[left]push[right]", "[]"),
                12, UiTheme.BG_SURFACE, UiTheme.BORDER_SUBTLE);

        JButton btnInsert = UiTheme.primaryButton("Quẹt thẻ", UiTheme.IconType.CARD);
        btnInsert.addActionListener(e -> onInsertCard());

        JButton btnQuickVerify = UiTheme.infoButton("Nhập PIN", UiTheme.IconType.KEY);
        btnQuickVerify.addActionListener(e -> onQuickVerifyPin());

        JButton btnEject = UiTheme.secondaryButton("Rút thẻ", UiTheme.IconType.EJECT);
        btnEject.addActionListener(e -> onEjectCard());

        JButton btnReconnectFb = UiTheme.secondaryButton("Đồng bộ", UiTheme.IconType.CLOUD);
        btnReconnectFb.addActionListener(e -> {
            firebaseService.tryConnect();
            updateFirebaseBadge();
            reloadServicesAndRewards();
            onAdminLoadUsers(true);
            JOptionPane.showMessageDialog(this, firebaseService.getStatusMessage());
        });

        btnAdminAuth = UiTheme.secondaryButton("Đăng nhập Admin", UiTheme.IconType.SHIELD);
        btnAdminAuth.addActionListener(e -> onToggleAdminMode());

        lblCardStatus = new UiTheme.StatusPill(
                "Chưa cắm thẻ", UiTheme.SLATE_BADGE_BG, UiTheme.SLATE_BADGE_DOT, UiTheme.TEXT_SECONDARY);
        lblPinStatus = new UiTheme.StatusPill(
                "Chưa nhập PIN", UiTheme.RED_BG, UiTheme.RED, UiTheme.RED_TEXT);
        lblFirebaseStatus = new UiTheme.StatusPill(
                "Ngoại tuyến", UiTheme.AMBER_BG, UiTheme.AMBER, UiTheme.AMBER_TEXT);

        panel.add(btnInsert, "split 5, gapright 8, h 34!");
        panel.add(btnQuickVerify, "gapright 8, h 34!");
        panel.add(btnEject, "gapright 8, h 34!");
        panel.add(btnReconnectFb, "gapright 8, h 34!");
        panel.add(btnAdminAuth, "h 34!");

        panel.add(lblCardStatus, "split 3, gapright 8");
        panel.add(lblPinStatus, "gapright 8");
        panel.add(lblFirebaseStatus);
        return panel;
    }

    private JPanel buildLeftCardPanel() {
        JPanel wrapper = new JPanel(new MigLayout("fill, insets 0, gapy 10", "[grow, fill]", "[][][][grow, fill][]"));
        wrapper.setOpaque(false);

        // Thẻ thành viên trực quan kiểu Fintech Smart Card
        UiTheme.GradientCardPanel cardBox = new UiTheme.GradientCardPanel(
                new MigLayout("wrap 1, fillx, insets 20 18 18 18, gapy 5", "[grow, fill]"));

        JLabel title = new JLabel("FOOTBALL MEMBER CARD");
        title.setForeground(UiTheme.BRAND_GOLD_SOFT);
        title.setFont(UiTheme.uiFont(Font.BOLD, 12));

        JLabel subtitle = new JLabel("THẺ THÀNH VIÊN CHÍNH THỨC");
        subtitle.setForeground(new Color(0x94A3B8));
        subtitle.setFont(UiTheme.uiFont(Font.BOLD, 9));

        lblVisualCardId = new JLabel("ID: ---");
        lblVisualCardId.setFont(UiTheme.monoFont(Font.BOLD, 12));
        lblVisualCardId.setForeground(new Color(0xCBD5E1));

        lblVisualHolder = makeCardLabel("Chưa cắm thẻ", 15, Font.BOLD, Color.WHITE);
        lblVisualTier = makeCardLabel("Hạng Đồng", 12, Font.BOLD, new Color(0x6EE7B7));

        cardAvatarView = new UiTheme.AvatarView(
                48, 0, new Color(255, 255, 255, 24), new Color(255, 255, 255, 110), new Color(0xCBD5E1));

        JPanel holderRow = new JPanel(new MigLayout("insets 0, fillx, gap 10 2", "[48!][grow, fill]", "[][][]"));
        holderRow.setOpaque(false);
        holderRow.add(cardAvatarView, "spany 3, aligny center");
        holderRow.add(lblVisualCardId, "wrap");
        holderRow.add(lblVisualHolder, "wrap");
        holderRow.add(lblVisualTier);

        JLabel lblBalCaption = new JLabel("SỐ DƯ VÍ THẺ");
        lblBalCaption.setFont(UiTheme.uiFont(Font.BOLD, 10));
        lblBalCaption.setForeground(new Color(0x94A3B8));

        lblVisualBalance = makeCardLabel("0 VND", 23, Font.BOLD, UiTheme.BRAND_GOLD_SOFT);
        lblVisualPoints = makeCardLabel("Điểm tích lũy: 0 điểm", 13, Font.BOLD, Color.WHITE);

        cardBox.add(title);
        cardBox.add(subtitle, "gapbottom 10");
        cardBox.add(holderRow, "growx, gapbottom 12");
        cardBox.add(lblBalCaption);
        cardBox.add(lblVisualBalance);
        cardBox.add(lblVisualPoints);

        // Card tiến độ hạng thành viên & thống kê chi tiêu
        JPanel tierBody = new JPanel(new MigLayout("wrap 1, fillx, insets 0, gapy 8", "[grow, fill]"));
        tierBody.setOpaque(false);

        lblVisualSpent = new JLabel("Tổng chi tiêu: 0 VND");
        lblVisualSpent.setFont(UiTheme.uiFont(Font.BOLD, 13));
        lblVisualSpent.setForeground(UiTheme.TEXT_PRIMARY);

        prgTierProgress = new JProgressBar(0, 100);
        prgTierProgress.setValue(0);
        prgTierProgress.setStringPainted(true);
        prgTierProgress.setString("0%");
        prgTierProgress.setFont(UiTheme.uiFont(Font.BOLD, 11));
        prgTierProgress.setForeground(UiTheme.EMERALD);

        lblTierNextHint = new JLabel("Còn 2.000.000 VND để lên hạng Bạc (x1.2 điểm)");
        lblTierNextHint.setFont(UiTheme.uiFont(Font.PLAIN, 11));
        lblTierNextHint.setForeground(UiTheme.TEXT_MUTED);

        lblVisualTries = new JLabel("Số lần thử PIN: --- | PUK: ---");
        lblVisualTries.setFont(UiTheme.uiFont(Font.BOLD, 11));
        lblVisualTries.setForeground(UiTheme.TEXT_SECONDARY);

        tierBody.add(lblVisualSpent);
        tierBody.add(prgTierProgress, "h 18!");
        tierBody.add(lblTierNextHint);
        tierBody.add(new JSeparator(), "gaptop 4, gapbottom 2");
        tierBody.add(lblVisualTries);

        UiTheme.RoundedPanel tierCard = UiTheme.createSectionCard(
                "Hạng thành viên & Chi tiêu", "Tích điểm tự động trên mỗi hóa đơn", UiTheme.IconType.GIFT, tierBody);

        // Card trạng thái xác thực chữ ký số RSA-1024 trực tiếp
        rsaStatusCard = new UiTheme.RoundedPanel(
                new MigLayout("fillx, insets 10 12 10 12, gap 6 5", "[left]push[right]", "[][]"),
                12, UiTheme.BG_SURFACE, UiTheme.BORDER_SUBTLE);
        JLabel lblRsaTitle = new JLabel("Ký số RSA-1024",
                new UiTheme.VectorIcon(UiTheme.IconType.SHIELD, 14, UiTheme.BRAND_NAVY), SwingConstants.LEFT);
        lblRsaTitle.setIconTextGap(6);
        lblRsaTitle.setFont(UiTheme.uiFont(Font.BOLD, 12));
        lblRsaTitle.setForeground(UiTheme.TEXT_PRIMARY);
        lblRsaStatus = new UiTheme.StatusPill(
                "Chưa xác thực", UiTheme.SLATE_BADGE_BG, UiTheme.SLATE_BADGE_DOT, UiTheme.TEXT_SECONDARY);
        lblRsaLastDetail = new JLabel("Tự động xác thực khi cắm thẻ & mỗi thao tác");
        lblRsaLastDetail.setFont(UiTheme.uiFont(Font.PLAIN, 11));
        lblRsaLastDetail.setForeground(UiTheme.TEXT_MUTED);

        rsaStatusCard.add(lblRsaTitle);
        rsaStatusCard.add(lblRsaStatus, "wrap");
        rsaStatusCard.add(lblRsaLastDetail, "span 2, growx");

        // Nhóm nút thao tác nhanh bên dưới
        JPanel quickActions = new JPanel(new MigLayout("wrap 1, fillx, insets 0, gapy 8", "[grow, fill]"));
        quickActions.setOpaque(false);

        JButton btnRefresh = UiTheme.secondaryButton("Làm mới thông tin thẻ", UiTheme.IconType.REFRESH);
        btnRefresh.addActionListener(e -> onManualRefreshCard());

        JButton btnQuickLock = UiTheme.dangerButton("Khóa thẻ khẩn cấp", UiTheme.IconType.LOCK);
        btnQuickLock.addActionListener(e -> onLockCard());

        quickActions.add(btnRefresh, "h 36!");
        quickActions.add(btnQuickLock, "h 36!");

        wrapper.add(cardBox, "wrap");
        wrapper.add(tierCard, "wrap");
        wrapper.add(rsaStatusCard, "wrap");
        wrapper.add(Box.createVerticalGlue(), "grow, wrap");
        wrapper.add(quickActions);
        return wrapper;
    }

    // =========================================================================
    // TAB 1: THÔNG TIN CHỦ THẺ
    // =========================================================================

    private JPanel buildTabPersonalInfo() {
        JPanel root = new JPanel(new MigLayout("fill, insets 14, gapy 14, hidemode 3", "[grow, fill]", "[][grow, fill]"));
        root.setBackground(UiTheme.BG_CANVAS);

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

        // Trạng thái 1 (LOCKED): Chưa quẹt thẻ hoặc chưa nhập PIN -> ẩn hoàn toàn dữ liệu chủ thẻ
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
            if (!cardService.isCardInserted()) {
                onInsertCard();
                return;
            }
            try {
                if (cardService.getSummary().locked) {
                    if (mainTabs != null && mainTabs.getTabCount() > 4) {
                        mainTabs.setSelectedIndex(4);
                    }
                    return;
                }
            } catch (Exception ignored) {
            }
            onQuickVerifyPin();
        });

        lockedCard.add(lockedIcon, "alignx center, wrap, gapbottom 8");
        lockedCard.add(lblLockedTitle, "growx, wrap, gapbottom 4");
        lockedCard.add(lblLockedSub, "growx, wrap, gapbottom 16");
        lockedCard.add(btnLockedAction, "alignx center, w pref!, h 38!");

        // Trạng thái 2 (VIEW): Sau khi Quẹt thẻ -> Nhập PIN: Bảng thông tin từ thẻ + Ảnh đại diện + Đọc / Sửa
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
        tblMemberInfo = new JTable(memberInfoTableModel);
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
                    if (!isSelected) {
                        lbl.setBackground(UiTheme.BG_SUBTLE);
                    }
                } else {
                    if (!isSelected) {
                        lbl.setBackground(Color.WHITE);
                    }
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

        // Trạng thái 3 (EDIT): Form sửa thông tin & ảnh đại diện + Lưu / Hủy / Đọc lại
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
        memberProfileContainer.add(lockedCard, MEMBER_STATE_LOCKED);
        memberProfileContainer.add(viewCard, MEMBER_STATE_VIEW);
        memberProfileContainer.add(formCard, MEMBER_STATE_EDIT);
        memberProfileCardLayout.show(memberProfileContainer, MEMBER_STATE_LOCKED);

        root.add(memberSearchCard, "wrap");
        root.add(memberProfileContainer, "grow");
        return root;
    }

    private void showMemberCardState(String state) {
        if (memberProfileCardLayout != null && memberProfileContainer != null) {
            memberProfileCardLayout.show(memberProfileContainer, state);
        }
    }

    private void updateLockedStatePrompt() {
        if (lblLockedTitle == null || lblLockedSub == null || btnLockedAction == null) return;
        if (!cardService.isCardInserted()) {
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
            locked = cardService.getSummary().locked;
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

    private static String safeFieldValue(String val, String fallback) {
        return (val != null && !val.trim().isEmpty()) ? val.trim() : fallback;
    }

    private void updateViewTableStatus() {
        if (lblViewTableStatus == null) return;
        if (memberTableLoaded) {
            lblViewTableStatus.setText("Đã đọc thông tin trực tiếp từ thẻ. Bạn có thể bấm 'Sửa thông tin' để cập nhật hồ sơ.");
            lblViewTableStatus.setForeground(UiTheme.EMERALD_TEXT);
            if (btnEditView != null) {
                btnEditView.setEnabled(true);
                btnEditView.setToolTipText("Chỉnh sửa thông tin cá nhân & ảnh đại diện trên thẻ");
            }
        } else {
            lblViewTableStatus.setText("Đã xác thực PIN — Hãy bấm 'Đọc thông tin từ thẻ' để giải mã và hiển thị dữ liệu vào bảng.");
            lblViewTableStatus.setForeground(UiTheme.BLUE_TEXT);
            if (btnEditView != null) {
                btnEditView.setEnabled(false);
                btnEditView.setToolTipText("Bấm 'Đọc thông tin từ thẻ' trước để xem và sửa thông tin");
            }
            if (viewAvatarView != null) viewAvatarView.clearAvatar();
            if (lblViewAvatarInfo != null) lblViewAvatarInfo.setText("Chưa đọc từ thẻ");
            if (memberInfoTableModel != null) memberInfoTableModel.setRowCount(0);
        }
    }

    private void refreshMemberInfoTable() {
        if (memberInfoTableModel == null) return;
        memberInfoTableModel.setRowCount(0);
        if (!cardService.isCardInserted() || !cardService.isPinVerifiedSession() || !memberTableLoaded) {
            return;
        }
        String cid = currentMember != null ? currentMember.cardId : "";
        if (cid == null || cid.trim().isEmpty()) {
            try {
                cid = cardService.getCardId();
            } catch (Exception ignored) {
            }
        }
        String tierText = "---";
        String balanceText = "0 VND";
        String pointsText = "0 điểm";
        try {
            CardModels.CardSummary s = cardService.getSummary();
            tierText = "Hạng " + s.getTierName();
            balanceText = vndFormat.format(s.balance) + " VND";
            pointsText = s.loyaltyPoints + " điểm";
        } catch (Exception ignored) {
        }
        memberInfoTableModel.addRow(new Object[] { "Mã thẻ thành viên", safeFieldValue(cid, "Chưa gắn mã thẻ") });
        memberInfoTableModel.addRow(new Object[] { "Họ và tên", safeFieldValue(currentMember.fullName, "---") });
        memberInfoTableModel.addRow(new Object[] { "Số điện thoại", safeFieldValue(currentMember.phoneNumber, "---") });
        memberInfoTableModel.addRow(new Object[] { "Ngày sinh", safeFieldValue(currentMember.dateOfBirth, "---") });
        memberInfoTableModel.addRow(new Object[] { "Đội bóng", safeFieldValue(currentMember.teamName, "---") });
        memberInfoTableModel.addRow(new Object[] { "Hạng thành viên", tierText });
        memberInfoTableModel.addRow(new Object[] { "Số dư ví thẻ", balanceText });
        memberInfoTableModel.addRow(new Object[] { "Điểm tích lũy", pointsText });
    }

    private void syncEditFieldsFromCurrentMember() {
        if (currentMember == null) currentMember = new CardModels.MemberInfo();
        String cid = currentMember.cardId != null ? currentMember.cardId : "";
        if (cid.isEmpty() && cardService.isCardInserted() && cardService.isPinVerifiedSession()) {
            try {
                cid = cardService.getCardId();
            } catch (Exception ignored) {
            }
        }
        txtCardId.setText(cid != null ? cid : "");
        txtFirebaseUid.setText(currentMember.firebaseUid != null ? currentMember.firebaseUid : "");
        txtFullName.setText(currentMember.fullName != null ? currentMember.fullName : "");
        txtPhone.setText(currentMember.phoneNumber != null ? currentMember.phoneNumber : "");
        txtDob.setText(currentMember.dateOfBirth != null ? currentMember.dateOfBirth : "");
        txtTeamName.setText(currentMember.teamName != null ? currentMember.teamName : "");
    }

    private void enterMemberEditMode() {
        if (!cardService.isPinVerifiedSession() && !isAdminMode) {
            showError("Vui lòng quẹt thẻ và xác thực mã PIN trước khi sửa thông tin!");
            return;
        }
        if (!memberTableLoaded && !isAdminMode) {
            showError("Vui lòng bấm 'Đọc thông tin từ thẻ' trước khi sửa thông tin!");
            return;
        }
        syncEditFieldsFromCurrentMember();
        showMemberCardState(MEMBER_STATE_EDIT);
        SwingUtilities.invokeLater(txtFullName::requestFocusInWindow);
    }

    private void onCancelMemberEdit() {
        syncEditFieldsFromCurrentMember();
        if (avatarDirty) {
            byte[] onCardAvatar = null;
            if (cardService.isCardInserted() && cardService.isPinVerifiedSession()) {
                try {
                    onCardAvatar = cardService.readAvatar();
                } catch (Exception ignored) {
                }
            }
            applyLoadedAvatarToViews(onCardAvatar);
        }
        if (cardService.isCardInserted() && cardService.isPinVerifiedSession()) {
            refreshMemberInfoTable();
            showMemberCardState(MEMBER_STATE_VIEW);
        } else {
            showMemberCardState(MEMBER_STATE_LOCKED);
        }
    }

    // =========================================================================
    // TAB 2: NẠP TIỀN, BÁN DỊCH VỤ & LỊCH SỬ GIAO DỊCH
    // =========================================================================

    private JPanel buildTabFinance() {
        JPanel root = new JPanel(new MigLayout("fill, insets 14, gap 14",
                "[grow, fill, sg fin][grow, fill, sg fin]", "[][grow, fill]"));
        root.setBackground(UiTheme.BG_CANVAS);

        // Card nạp tiền (Cách 1: Quét mã QR của Admin)
        JPanel topUpBody = new JPanel(new MigLayout("wrap 2, fill, insets 0, gap 8", "[][grow, fill]", "[][][grow]"));
        topUpBody.setOpaque(false);
        txtTopUpAmount = UiTheme.textField("", "Nhập số tiền cần nạp (VND)");

        topUpBody.add(UiTheme.formLabel("Số tiền (VND):"));
        topUpBody.add(txtTopUpAmount, "h 34!");

        int[] quickAmounts = new int[] { 100000, 200000, 500000, 1000000 };
        for (int i = 0; i < quickAmounts.length; i++) {
            int amt = quickAmounts[i];
            JButton b = UiTheme.quickChipButton("+" + vndFormat.format(amt));
            b.addActionListener(e -> txtTopUpAmount.setText(String.valueOf(amt)));
            String cc = (i == 0) ? "span 2, split 4, growx, h 28!" : "growx, h 28!";
            topUpBody.add(b, cc);
        }

        JButton btnTopUp = UiTheme.primaryButton("Tạo mã QR nạp tiền", UiTheme.IconType.WALLET);
        btnTopUp.addActionListener(e -> onTopUp());
        topUpBody.add(btnTopUp, "span 2, growx, h 38!, aligny bottom, gaptop 6");

        UiTheme.RoundedPanel topUpCard = UiTheme.createSectionCard(
                "Nạp tiền vào ví thẻ (Quét mã QR PayOS)",
                "Tiền tự động cộng vào thẻ ngay khi ngân hàng Admin xác nhận đã nhận đủ tiền",
                UiTheme.IconType.WALLET, topUpBody);

        // Card thanh toán dịch vụ
        JPanel serviceBody = new JPanel(new MigLayout("wrap 2, fill, insets 0, gap 8", "[][grow, fill]", "[][][grow]"));
        serviceBody.setOpaque(false);
        cboServices = new JComboBox<>();
        cboServices.setFont(UiTheme.uiFont(Font.PLAIN, 13));
        spnServiceQty = new JSpinner(new SpinnerNumberModel(1, 1, 50, 1));
        spnServiceQty.setFont(UiTheme.uiFont(Font.PLAIN, 13));

        JButton btnPayService = UiTheme.dangerButton("Thanh toán dịch vụ", UiTheme.IconType.CARD);
        btnPayService.addActionListener(e -> onPayService());

        serviceBody.add(UiTheme.formLabel("Dịch vụ:"));
        serviceBody.add(cboServices, "growx, h 34!");
        serviceBody.add(UiTheme.formLabel("Số lượng:"));
        serviceBody.add(spnServiceQty, "w 100!, h 34!");
        serviceBody.add(btnPayService, "span 2, growx, h 38!, aligny bottom, gaptop 6");

        UiTheme.RoundedPanel serviceCard = UiTheme.createSectionCard(
                "Bán dịch vụ sân bóng", "Trừ ví thẻ và tự động cộng điểm tích lũy",
                UiTheme.IconType.CARD, serviceBody);

        // Bảng lịch sử giao dịch gần đây
        txTableModel = new DefaultTableModel(
                new String[] { "Loại giao dịch", "Số tiền (VND)", "Điểm (+/-)", "Thời gian" }, 0) {
            @Override
            public boolean isCellEditable(int row, int col) {
                return false;
            }
        };
        JTable tblTx = new JTable(txTableModel);
        UiTheme.styleTable(tblTx);
        JScrollPane txScroll = UiTheme.cleanScrollPane(tblTx);

        UiTheme.RoundedPanel txCard = UiTheme.createSectionCard(
                "Lịch sử giao dịch gần đây",
                "Hiển thị 5 giao dịch mới nhất của thẻ",
                UiTheme.IconType.WALLET, txScroll);

        root.add(topUpCard);
        root.add(serviceCard, "wrap");
        root.add(txCard, "span 2, grow");
        return root;
    }

    // =========================================================================
    // TAB 3: CHECK-IN & THANH TOÁN ĐƠN ĐẶT SÂN
    // =========================================================================

    private JPanel buildTabBookings() {
        JPanel root = new JPanel(new MigLayout("fill, insets 14, gapy 10", "[grow, fill]", "[grow, fill][][]"));
        root.setBackground(UiTheme.BG_CANVAS);

        // Khối 1: Đơn đặt sân trước từ ứng dụng (gắn liền bảng + 2 nút thao tác bên trong cùng 1 thẻ)
        JPanel bookingsBody = new JPanel(new MigLayout("fill, insets 0, gapy 10", "[grow, fill]", "[grow, fill][]"));
        bookingsBody.setOpaque(false);

        bookingTableModel = new DefaultTableModel(
                new String[] { "Mã đơn", "Sân bóng", "Ngày", "Khung giờ", "Tổng tiền (VND)", "Trạng thái" }, 0) {
            @Override
            public boolean isCellEditable(int row, int col) {
                return false;
            }
        };
        tblBookings = new JTable(bookingTableModel);
        UiTheme.styleTable(tblBookings);
        tblBookings.getColumnModel().getColumn(0).setPreferredWidth(115);
        tblBookings.getColumnModel().getColumn(1).setPreferredWidth(125);
        tblBookings.getColumnModel().getColumn(2).setPreferredWidth(92);
        tblBookings.getColumnModel().getColumn(3).setPreferredWidth(100);
        tblBookings.getColumnModel().getColumn(4).setPreferredWidth(110);
        tblBookings.getColumnModel().getColumn(5).setPreferredWidth(185);
        JScrollPane scroll = UiTheme.cleanScrollPane(tblBookings);

        JButton btnLoadBookings = UiTheme.secondaryButton("Tải lịch đặt sân", UiTheme.IconType.REFRESH);
        btnLoadBookings.addActionListener(e -> onLoadBookingsFromFirebase());
        JButton btnPaySelectedBooking = UiTheme.primaryButton(
                "Thanh toán & Check-in đơn đã chọn", UiTheme.IconType.CARD);
        btnPaySelectedBooking.addActionListener(e -> onPaySelectedBooking());

        bookingsBody.add(scroll, "grow, wrap");
        bookingsBody.add(btnLoadBookings, "split 2, alignx left, gapright 10, h 36!");
        bookingsBody.add(btnPaySelectedBooking, "h 36!");

        UiTheme.RoundedPanel bookingsCard = UiTheme.createSectionCard(
                "1. Đơn đặt sân trước từ ứng dụng",
                "Chọn 1 đơn của khách trong bảng rồi bấm Thanh toán & Check-in (trừ đúng tổng tiền của đơn đó)",
                UiTheme.IconType.CALENDAR, bookingsBody);

        // Đường phân tách trực quan giữa 2 luồng nghiệp vụ
        JPanel dividerRow = new JPanel(new MigLayout("fillx, insets 2 4 2 4, gap 10", "[grow, fill][][grow, fill]", "[]"));
        dividerRow.setOpaque(false);
        JLabel lblDivider = new JLabel("HOẶC — Dành riêng cho khách vãng lai không đặt trước qua ứng dụng");
        lblDivider.setFont(UiTheme.uiFont(Font.BOLD, 11));
        lblDivider.setForeground(UiTheme.TEXT_MUTED);
        dividerRow.add(new JSeparator(), "growx");
        dividerRow.add(lblDivider);
        dividerRow.add(new JSeparator(), "growx");

        // Khối 2: Thu tiền sân vãng lai trực tiếp tại quầy (ô trống, không gán sẵn số tiền)
        JPanel manualBody = new JPanel(new MigLayout("insets 0, gap 10", "[][240!, fill][]", "[]"));
        manualBody.setOpaque(false);
        txtManualBookingAmount = UiTheme.textField("", "Nhập số tiền sân (VND)...");
        JButton btnPayManual = UiTheme.infoButton("Thu tiền sân vãng lai", UiTheme.IconType.WALLET);
        btnPayManual.addActionListener(e -> onPayManualPitch());
        manualBody.add(UiTheme.formLabel("Tiền sân (VND):"));
        manualBody.add(txtManualBookingAmount, "h 34!");
        manualBody.add(btnPayManual, "h 34!");

        UiTheme.RoundedPanel manualCard = UiTheme.createSectionCard(
                "2. Thu tiền sân trực tiếp tại quầy (Khách vãng lai)",
                "Chỉ dùng khi khách KHÔNG có đơn đặt trước ở bảng trên — tự nhập số tiền cần thu",
                UiTheme.IconType.WALLET, manualBody);

        root.add(bookingsCard, "grow, wrap");
        root.add(dividerRow, "growx, wrap");
        root.add(manualCard, "growx");
        return root;
    }

    private static String formatBookingStatus(String bookingStatus, String paymentStatus) {
        String bs;
        if ("approved".equalsIgnoreCase(bookingStatus)) {
            bs = "Đã duyệt";
        } else if ("pending".equalsIgnoreCase(bookingStatus)) {
            bs = "Chờ duyệt";
        } else {
            bs = safeFieldValue(bookingStatus, "---");
        }
        String ps = "unpaid".equalsIgnoreCase(paymentStatus)
                ? "Chờ thanh toán"
                : ("paid".equalsIgnoreCase(paymentStatus) ? "Đã thanh toán" : safeFieldValue(paymentStatus, "---"));
        return bs + " • " + ps;
    }

    // =========================================================================
    // TAB 4: TÍCH ĐIỂM & ĐỔI QUÀ
    // =========================================================================

    private JPanel buildTabRewards() {
        JPanel root = new JPanel(new MigLayout("fill, insets 14, gapy 14", "[grow, fill]", "[grow, fill][]"));
        root.setBackground(UiTheme.BG_CANVAS);

        rewardListModel = new DefaultListModel<>();
        lstRewards = new JList<>(rewardListModel);
        lstRewards.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        lstRewards.setCellRenderer(new UiTheme.RewardCardRenderer());
        lstRewards.setFixedCellHeight(66);
        lstRewards.setBackground(UiTheme.BG_SUBTLE);
        lstRewards.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        JScrollPane scroll = UiTheme.cleanScrollPane(lstRewards);
        scroll.getViewport().setBackground(UiTheme.BG_SUBTLE);

        UiTheme.RoundedPanel rewardsCard = UiTheme.createSectionCard(
                "Danh mục quà tặng đổi điểm",
                "Chọn phần quà khách hàng muốn nhận để trừ điểm tích lũy ngay lập tức",
                UiTheme.IconType.GIFT, scroll);

        JButton btnRedeem = UiTheme.purpleButton("Đổi quà ngay", UiTheme.IconType.GIFT);
        btnRedeem.setFont(UiTheme.uiFont(Font.BOLD, 14));
        btnRedeem.addActionListener(e -> onRedeemReward());

        root.add(rewardsCard, "grow, wrap");
        root.add(btnRedeem, "h 42!");
        return root;
    }

    // =========================================================================
    // TAB 5: BẢO MẬT (PIN / PUK / MỞ KHÓA & KHÓA THẺ)
    // =========================================================================

    private JPanel buildTabSecurity() {
        JPanel root = new JPanel(new MigLayout(
                "fill, insets 14, gap 14, hidemode 3",
                "[grow, fill][grow, fill]",
                "[][grow, fill]"));
        root.setBackground(UiTheme.BG_CANVAS);

        // Card 1: Xác thực & Đổi PIN
        JPanel pinBody = new JPanel(new MigLayout("wrap 2, fillx, insets 4 0 0 0, gap 10 10", "[right, 130!][grow, fill]"));
        pinBody.setOpaque(false);
        txtPinVerify = UiTheme.passwordField("", "Nhập PIN hiện tại");
        JButton btnVerify = UiTheme.secondaryButton("Xác thực PIN", UiTheme.IconType.KEY);
        btnVerify.addActionListener(e -> doVerifyPin(new String(txtPinVerify.getPassword())));
        txtNewPin = UiTheme.passwordField("", "4-8 ký tự");
        txtConfirmNewPin = UiTheme.passwordField("", "Nhập lại PIN mới");
        JButton btnChangePin = UiTheme.primaryButton("Đổi mã PIN", UiTheme.IconType.LOCK);
        btnChangePin.addActionListener(e -> onChangePin());

        pinBody.add(UiTheme.formLabel("PIN hiện tại:"));
        pinBody.add(txtPinVerify, "h 34!");
        pinBody.add(UiTheme.formLabel("PIN mới:"));
        pinBody.add(txtNewPin, "h 34!");
        pinBody.add(UiTheme.formLabel("Xác nhận PIN:"));
        pinBody.add(txtConfirmNewPin, "h 34!");
        pinBody.add(btnVerify, "span 2, split 2, growx, h 36!, gaptop 6");
        pinBody.add(btnChangePin, "growx, h 36!");

        UiTheme.RoundedPanel pinCard = UiTheme.createSectionCard(
                "Xác thực & Đổi mã PIN",
                "Đổi mã PIN cá nhân bảo vệ giao dịch của chủ thẻ",
                UiTheme.IconType.KEY, pinBody);

        // Card 2: Đổi mã PUK
        JPanel changePukBody = new JPanel(new MigLayout("wrap 2, fillx, insets 4 0 0 0, gap 10 10", "[right, 130!][grow, fill]"));
        changePukBody.setOpaque(false);
        txtOldPuk = UiTheme.passwordField("", "Nhập PUK hiện tại (mặc định: 888888)");
        txtNewPuk = UiTheme.passwordField("", "4-8 ký tự");
        txtConfirmNewPuk = UiTheme.passwordField("", "Nhập lại PUK mới");
        JButton btnChangePuk = UiTheme.warningButton("Cập nhật mã PUK", UiTheme.IconType.SHIELD);
        btnChangePuk.addActionListener(e -> onChangePuk());

        changePukBody.add(UiTheme.formLabel("PUK hiện tại:"));
        changePukBody.add(txtOldPuk, "h 34!");
        changePukBody.add(UiTheme.formLabel("PUK mới:"));
        changePukBody.add(txtNewPuk, "h 34!");
        changePukBody.add(UiTheme.formLabel("Xác nhận PUK:"));
        changePukBody.add(txtConfirmNewPuk, "h 34!");
        changePukBody.add(btnChangePuk, "span 2, growx, h 36!, gaptop 6");

        changePukCard = UiTheme.createSectionCard(
                "Đổi mã PUK",
                "Đổi mã PUK cá nhân dùng để mở khóa thẻ khi quên PIN (mặc định thẻ mới: 888888)",
                UiTheme.IconType.SHIELD, changePukBody);

        // Card 3: Mở khóa thẻ & Khóa khẩn cấp (nằm ngang rộng thoáng bên dưới)
        JPanel pukBody = new JPanel(new MigLayout("fillx, insets 4 0 0 0, gap 12 12",
                "[right, 130!][grow, fill][right, 130!][grow, fill]", "[][]"));
        pukBody.setOpaque(false);
        txtPuk = UiTheme.passwordField("", "Nhập mã PUK để mở khóa");
        txtResetPin = UiTheme.passwordField("", "Mã PIN mới sau khi mở khóa");
        JButton btnUnblock = UiTheme.infoButton("Mở khóa thẻ & Đặt lại PIN", UiTheme.IconType.UNLOCK);
        btnUnblock.addActionListener(e -> onUnblockWithPuk());
        JButton btnLock = UiTheme.dangerButton("Khóa thẻ khẩn cấp (Báo mất)", UiTheme.IconType.LOCK);
        btnLock.addActionListener(e -> onLockCard());

        pukBody.add(UiTheme.formLabel("Mã PUK:"));
        pukBody.add(txtPuk, "h 34!");
        pukBody.add(UiTheme.formLabel("PIN đặt lại:"));
        pukBody.add(txtResetPin, "h 34!, wrap");
        pukBody.add(btnUnblock, "span 4, split 2, alignx left, gaptop 6, gapright 10, h 38!");
        pukBody.add(btnLock, "h 38!");

        UiTheme.RoundedPanel pukCard = UiTheme.createSectionCard(
                "Mở khóa thẻ & Khóa khẩn cấp",
                "Mở khóa khi nhập sai PIN quá 3 lần hoặc khóa ngay lập tức khi khách báo mất thẻ",
                UiTheme.IconType.LOCK, pukBody);

        root.add(pinCard, "growx");
        root.add(changePukCard, "growx, wrap");
        root.add(pukCard, "newline, span 2, growx, aligny top");
        return root;
    }

    // =========================================================================
    // TAB 6: QUẢN TRỊ ADMIN (CẤP THẺ HÀNG LOẠT, MỞ / KHÓA THẺ NGƯỜI DÙNG)
    // =========================================================================

    private JPanel buildTabAdmin() {
        JPanel root = new JPanel(new MigLayout("fill, insets 12, gapy 10", "[grow, fill]", "[][][grow, fill][]"));
        root.setBackground(UiTheme.BG_CANVAS);

        // Hàng 1: 4 thẻ KPI thống kê nhanh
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
        btnReloadUsers.addActionListener(e -> onAdminLoadUsers(false));

        JButton btnSelectUnissued = UiTheme.secondaryButton("Chọn chưa có thẻ", UiTheme.IconType.USERS);
        btnSelectUnissued.addActionListener(e -> onAdminSelectByPredicate(r -> !r.hasCard()));

        JButton btnClearSelection = UiTheme.secondaryButton("Bỏ chọn", null);
        btnClearSelection.addActionListener(e -> onAdminSelectByPredicate(r -> false));

        JButton btnAddDemoUser = UiTheme.secondaryButton("Thêm user", UiTheme.IconType.PLUS);
        btnAddDemoUser.addActionListener(e -> onAdminAddQuickUser());

        filterBar.add(txtAdminSearch, "h 30!");
        filterBar.add(cboAdminFilter, "h 30!");
        filterBar.add(btnReloadUsers, "h 30!");
        filterBar.add(btnSelectUnissued, "h 30!");
        filterBar.add(btnClearSelection, "h 30!");
        filterBar.add(btnAddDemoUser, "h 30!");

        // Hàng 3: Bảng danh sách người dùng & thẻ có Checkbox chọn hàng loạt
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

        // Custom renderer cho cột Trạng thái (màu trực quan theo trạng thái thẻ)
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
                        openAdminMemberDetailDialog(adminFilteredUsers.get(viewRow));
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
        btnBatchIssue.addActionListener(e -> onAdminBatchIssueCards());

        btnAdminTopUpSelected = UiTheme.primaryButton("Nạp tiền thành viên", UiTheme.IconType.WALLET);
        btnAdminTopUpSelected.addActionListener(e -> onAdminTopUpSelectedUser());

        btnAdminUnlockSelected = UiTheme.infoButton("Mở khóa thẻ", UiTheme.IconType.UNLOCK);
        btnAdminUnlockSelected.addActionListener(e -> onAdminSetCardsLocked(false));

        btnAdminLockSelected = UiTheme.dangerButton("Khóa thẻ", UiTheme.IconType.LOCK);
        btnAdminLockSelected.addActionListener(e -> onAdminSetCardsLocked(true));

        btnAdminReplaceCard = UiTheme.warningButton("Cấp lại thẻ", UiTheme.IconType.REFRESH);
        btnAdminReplaceCard.setToolTipText("Cấp lại thẻ mới và chuyển toàn bộ số dư, điểm tích lũy từ thẻ bị mất");
        btnAdminReplaceCard.addActionListener(e -> onAdminReplaceLostCard());

        JButton btnLoadToPos = UiTheme.secondaryButton("Đưa vào POS", UiTheme.IconType.CARD);
        btnLoadToPos.addActionListener(e -> onAdminLoadSelectedCardToPos());

        btnAdminQrConfig = UiTheme.secondaryButton("Cấu hình QR / PayOS", UiTheme.IconType.WALLET);
        btnAdminQrConfig.setToolTipText("Cài đặt tài khoản ngân hàng nhận QR (VietQR) hoặc khóa PayOS cho luồng nạp tiền QR");
        btnAdminQrConfig.addActionListener(e -> onAdminConfigurePaymentQr());

        JButton btnExportCsv = UiTheme.secondaryButton("Xuất CSV", UiTheme.IconType.DOWNLOAD);
        btnExportCsv.addActionListener(e -> onAdminExportCsv());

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

        root.add(kpiRow, "growx, wrap");
        root.add(filterBar, "growx, wrap");
        root.add(tableCard, "grow, wrap");
        root.add(actionsCard, "growx");
        return root;
    }

    private UiTheme.RoundedPanel createAdminKpiCard(String title, JLabel valueLabel, Color accent, Color bg) {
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

    // =========================================================================
    // XỬ LÝ SỰ KIỆN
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

    private String findOwnerNameByCardId(String cardId) {
        if (cardId == null || cardId.isEmpty()) return null;
        for (CardModels.AdminUserCardRow row : adminAllUsers) {
            if (cardId.equalsIgnoreCase(row.cardId)) {
                return row.displayName;
            }
        }
        return null;
    }

    private void onInsertCard() {
        List<CardPickerOption> options = collectAvailableVirtualCards();

        // Nếu chưa có bất kỳ thẻ nào trên máy -> tạo mới luôn không cần hỏi
        if (options.size() == 1 && options.get(0).createNewBlank) {
            cardService.setStoragePath(Paths.get("data", "virtual_card.eeprom"));
            cardService.insertNewSimulatedCard();
            resetVisualCardDisplay();
            updateCardAndPinBadges();
            refreshCardSummary();
            refreshPublicCardId();
            if (!authenticateInsertedCardWithRsa()) {
                return;
            }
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

        // Tự động chọn sẵn thẻ đang gắn trong đầu đọc (nếu có)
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
        if (ok != JOptionPane.OK_OPTION) {
            return;
        }

        CardPickerOption chosen = (CardPickerOption) cboCards.getSelectedItem();
        if (chosen == null) return;

        if (chosen.createNewBlank) {
            cardService.setStoragePath(chosen.filePath);
            cardService.insertNewSimulatedCard();
            resetVisualCardDisplay();
            txtPinVerify.setText("");
            updateCardAndPinBadges();
            refreshCardSummary();
            refreshPublicCardId();
            if (!authenticateInsertedCardWithRsa()) {
                return;
            }
            onQuickVerifyPin("Thẻ trắng mới (PIN mặc định: 123456)");
            return;
        }

        // Quẹt thẻ đã chọn (giữ nguyên dữ liệu & reset phiên PIN)
        boolean sameFile = currentPath != null && chosen.filePath.toAbsolutePath().equals(currentPath.toAbsolutePath());
        if (sameFile && cardService.hasCreatedCard()) {
            cardService.insertOrReinsertCard();
        } else {
            cardService.switchCardFile(chosen.filePath);
        }
        resetVisualCardDisplay();
        txtPinVerify.setText("");
        updateCardAndPinBadges();
        refreshCardSummary();
        refreshPublicCardId();

        // Xác thực chữ ký số RSA-1024 ngay khi cắm thẻ trước khi cho phép nhập PIN
        if (!authenticateInsertedCardWithRsa()) {
            return;
        }

        // Nếu thẻ chưa bị khóa -> mở luôn hộp thoại nhập PIN (1 luồng liền mạch)
        try {
            if (cardService.getSummary().locked) {
                showError("Thẻ này hiện ĐANG BỊ KHÓA!\nVui lòng sang Tab 'Bảo mật' dùng mã PUK để mở khóa.");
            } else {
                onQuickVerifyPin("Xác thực PIN — " + chosen.displayText);
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * Xác thực chữ ký số RSA-1024 ngay khi cắm thẻ (đối chiếu cả khóa công khai đã đăng ký trên máy chủ nếu trực tuyến).
     * Nếu thất bại -> tự động ngắt kết nối thẻ và cảnh báo thẻ giả mạo.
     */
    private boolean authenticateInsertedCardWithRsa() {
        if (!cardService.isCardInserted()) {
            return false;
        }
        try {
            if (cardService.getSummary().locked) {
                updateRsaBadgeState("Thẻ đã khóa", "Mở khóa PUK để xác thực ký số RSA",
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
            updateRsaSecurityBadge(rec);
            return true;
        } catch (Exception ex) {
            cardService.ejectCard();
            resetVisualCardDisplay();
            updateCardAndPinBadges();
            updateRsaBadgeState("Giả mạo!", "Từ chối thẻ — Chữ ký số RSA không hợp lệ",
                    UiTheme.RED_BG, UiTheme.RED, UiTheme.RED_TEXT, ex.getMessage());
            showError("CẢNH BÁO BẢO MẬT — XÁC THỰC KÝ SỐ THẤT BẠI!\n" + ex.getMessage()
                    + "\n\nHệ thống đã tự động từ chối và ngắt kết nối thẻ này.");
            return false;
        }
    }

    private void onManualRefreshCard() {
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

    private void updateRsaSecurityBadge(SmartCardService.SignatureVerificationRecord rec) {
        if (rec == null) return;
        String timeStr = RSA_TIME_FMT.format(Instant.ofEpochMilli(rec.timestampMs));
        String pillText = rec.verifiedWithServerKey ? "Hợp lệ (Cloud)" : "Hợp lệ";
        String detail = rec.actionLabel + " (" + timeStr + ") • #" + rec.sequenceNumber;
        String tooltip = "<html><b>Xác thực chữ ký số RSA-1024 thành công</b><br>"
                + "Thao tác gần nhất: " + rec.actionLabel + "<br>"
                + "Thời điểm: " + timeStr + " (Lần #" + rec.sequenceNumber + ")<br>"
                + "Dấu vân tay chữ ký: <code>" + rec.shortFingerprint + "</code><br>"
                + "Nguồn khóa công khai: " + (rec.verifiedWithServerKey ? "Khớp khóa đăng ký trên máy chủ" : "Khóa công khai trên chip thẻ (đã ghim phiên)")
                + "</html>";
        updateRsaBadgeState(pillText, detail, UiTheme.EMERALD_BG, UiTheme.EMERALD, UiTheme.EMERALD_TEXT, tooltip);
    }

    private void updateRsaBadgeState(String pillText, String detail, Color bg, Color dot, Color fg, String tooltip) {
        if (lblRsaStatus != null) {
            lblRsaStatus.updateState(pillText, bg, dot, fg);
        }
        if (lblRsaLastDetail != null) {
            lblRsaLastDetail.setText(detail);
        }
        if (rsaStatusCard != null) {
            rsaStatusCard.setToolTipText(tooltip);
        }
    }

    private void refreshPublicCardId() {
        if (!cardService.isCardInserted()) return;
        if (!cardService.isPinVerifiedSession()) {
            lblVisualCardId.setText("ID: ••••••••");
            return;
        }
        try {
            String cid = cardService.getCardId();
            if (cid != null && !cid.isEmpty()) {
                lblVisualCardId.setText("ID: " + cid);
            } else {
                lblVisualCardId.setText("ID: (Thẻ trắng)");
                lblVisualHolder.setText("Thẻ trắng (Chưa gắn chủ thẻ)");
                lblVisualHolder.setForeground(new Color(0xCBD5E1));
            }
        } catch (Exception ignored) {
        }
    }

    private void onEjectCard() {
        cardService.ejectCard();
        txtPinVerify.setText("");
        resetVisualCardDisplay();
        updateCardAndPinBadges();
    }

    private void resetVisualCardDisplay() {
        currentMember = new CardModels.MemberInfo();
        lblVisualCardId.setText("ID: ---");
        lblVisualHolder.setText("Chưa cắm thẻ");
        lblVisualHolder.setForeground(Color.WHITE);
        lblVisualTier.setText("Hạng: ---");
        lblVisualBalance.setText("0 VND");
        lblVisualPoints.setText("Điểm tích lũy: 0 điểm");
        lblVisualSpent.setText("Tổng chi tiêu: 0 VND");
        lblVisualTries.setText("Số lần thử PIN: --- | PUK: ---");
        if (prgTierProgress != null) {
            prgTierProgress.setValue(0);
            prgTierProgress.setString("0%");
        }
        if (lblTierNextHint != null) {
            lblTierNextHint.setText("Còn 2.000.000 VND để lên hạng Bạc (x1.2 điểm)");
        }
        txTableModel.setRowCount(0);
        bookingTableModel.setRowCount(0);
        loadedBookings.clear();
        txtCardId.setText("");
        txtFirebaseUid.setText("");
        txtFullName.setText("");
        txtPhone.setText("");
        txtDob.setText("");
        txtTeamName.setText("");
        pendingAvatarBytes = null;
        avatarDirty = false;
        memberTableLoaded = false;
        if (cardAvatarView != null) cardAvatarView.clearAvatar();
        if (viewAvatarView != null) viewAvatarView.clearAvatar();
        if (profileAvatarView != null) profileAvatarView.clearAvatar();
        if (lblViewAvatarInfo != null) lblViewAvatarInfo.setText("Chưa đọc từ thẻ");
        if (lblAvatarInfo != null) lblAvatarInfo.setText("Chưa có ảnh");
        if (memberInfoTableModel != null) memberInfoTableModel.setRowCount(0);
        updateViewTableStatus();
        showMemberCardState(MEMBER_STATE_LOCKED);
        updateLockedStatePrompt();
        if (!cardService.isCardInserted()) {
            updateRsaBadgeState("Chưa xác thực", "Tự động xác thực khi cắm thẻ & mỗi thao tác",
                    UiTheme.SLATE_BADGE_BG, UiTheme.SLATE_BADGE_DOT, UiTheme.TEXT_SECONDARY, null);
        }
    }

    private void onQuickVerifyPin() {
        onQuickVerifyPin("Xác thực mã PIN");
    }

    private void onQuickVerifyPin(String dialogTitle) {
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
            @Override public void ancestorRemoved(AncestorEvent e) {}
            @Override public void ancestorMoved(AncestorEvent e) {}
        });
        dialogPanel.add(UiTheme.formLabel("Mã PIN của thẻ:"));
        dialogPanel.add(pf, "h 34!");
        int ok = JOptionPane.showConfirmDialog(this, dialogPanel, dialogTitle,
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (ok == JOptionPane.OK_OPTION) {
            doVerifyPin(new String(pf.getPassword()));
        }
    }

    private void doVerifyPin(String pin) {
        try {
            cardService.verifyPin(pin);

            // Đọc ngầm UID để kiểm tra trạng thái báo mất / khóa & đối chiếu khóa công khai trên Cloud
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
                    updateRsaBadgeState("Giả mạo!", "Từ chối thẻ — Chữ ký số RSA không hợp lệ",
                            UiTheme.RED_BG, UiTheme.RED, UiTheme.RED_TEXT, rsaEx.getMessage());
                    showError(rsaEx.getMessage());
                    return;
                }
            } catch (Exception ignored) {
            }
            if (!ensureCardNotReportedLostOnCloud()) {
                return;
            }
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
                        updateRsaBadgeState("Giả mạo!", "Khóa RSA thẻ không khớp máy chủ",
                                UiTheme.RED_BG, UiTheme.RED, UiTheme.RED_TEXT, rsaEx.getMessage());
                        showError(rsaEx.getMessage() + "\nHệ thống đã tự động ngắt kết nối thẻ!");
                        return;
                    }
                }
            }

            // Nếu thẻ mới cấp chưa đổi PIN / PUK lần đầu -> BẮT BUỘC đổi trước khi mở khóa giao diện
            CardModels.CardSummary sumCheck = cardService.getSummary();
            if (sumCheck.requiresFirstLoginChange()) {
                boolean activated = promptMandatoryFirstLoginChange(pin, sumCheck);
                if (!activated) {
                    cardService.resetPinSession();
                    currentMember = new CardModels.MemberInfo();
                    txtPinVerify.setText("");
                    updateCardAndPinBadges();
                    refreshCardSummary();
                    showError("Bạn bắt buộc phải đổi mã PIN và mã PUK ở lần đăng nhập đầu tiên!\n"
                            + "Phiên đăng nhập đã bị hủy — vui lòng nhập PIN và hoàn tất đổi mã để sử dụng thẻ.");
                    return;
                }
            }

            memberTableLoaded = false;
            updateCardAndPinBadges();
            refreshPublicCardId();
            tryLoadPersonalInfoSilently();
            refreshCardSummary();
            updateViewTableStatus();
            showMemberCardState(MEMBER_STATE_VIEW);
            // Tự động tải đơn đặt sân chưa thanh toán của chủ thẻ (nếu đang trực tuyến)
            loadBookingsSilently();
        } catch (SmartCardService.CardException ex) {
            updateCardAndPinBadges();
            refreshCardSummary();
            showError(ex.getMessage());
        }
    }

    private boolean promptMandatoryFirstLoginChange(String currentPin, CardModels.CardSummary summary) {
        boolean[] activated = new boolean[] { false };
        JDialog dlg = createFirstLoginPinPukDialog(currentPin, summary, activated);
        dlg.setVisible(true);
        return activated[0];
    }

    private JDialog createFirstLoginPinPukDialog(
            String currentPin, CardModels.CardSummary summary, boolean[] activatedOut) {
        boolean needPin = summary == null || summary.mustChangePin;
        boolean needPuk = summary == null || summary.mustChangePuk;

        JDialog dlg = new JDialog(this, "Kích hoạt thẻ lần đầu — Bắt buộc đổi PIN & PUK", true);
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        int dlgHeight = (needPin && needPuk) ? 600 : 440;
        dlg.setSize(560, dlgHeight);
        dlg.setMinimumSize(new Dimension(520, dlgHeight - 15));
        dlg.setLocationRelativeTo(this);
        dlg.getContentPane().setBackground(UiTheme.BG_CANVAS);

        JPanel root = new JPanel(new MigLayout("fill, insets 14, gapy 12", "[grow, fill]", "[][grow, fill]"));
        root.setBackground(UiTheme.BG_CANVAS);

        // Banner cảnh báo bảo mật lần đầu đăng nhập
        UiTheme.RoundedPanel banner = new UiTheme.RoundedPanel(
                new MigLayout("fillx, insets 12 14 12 14, gap 10 3", "[28!][grow, fill]", "[][][]"),
                10, UiTheme.AMBER_BG, UiTheme.AMBER);
        JLabel bannerIcon = new JLabel(new UiTheme.VectorIcon(UiTheme.IconType.SHIELD, 24, UiTheme.AMBER));
        JLabel bannerTitle = new JLabel("Đăng nhập lần đầu — Bắt buộc đổi mã PIN & PUK");
        bannerTitle.setFont(UiTheme.uiFont(Font.BOLD, 13));
        bannerTitle.setForeground(UiTheme.AMBER_TEXT);
        JLabel bannerSub1 = new JLabel("Thẻ mới cấp sử dụng PIN mặc định (123456) và PUK mặc định (888888).");
        bannerSub1.setFont(UiTheme.uiFont(Font.PLAIN, 12));
        bannerSub1.setForeground(UiTheme.TEXT_SECONDARY);
        JLabel bannerSub2 = new JLabel("Bạn bắt buộc phải đổi sang mã PIN & PUK cá nhân mới trước khi sử dụng thẻ.");
        bannerSub2.setFont(UiTheme.uiFont(Font.PLAIN, 12));
        bannerSub2.setForeground(UiTheme.TEXT_SECONDARY);
        banner.add(bannerIcon, "spany 3, aligny top");
        banner.add(bannerTitle, "growx, wrap");
        banner.add(bannerSub1, "growx, wrap");
        banner.add(bannerSub2, "growx");

        // Form đổi PIN & PUK
        JPanel formBody = new JPanel(new MigLayout("wrap 2, fillx, insets 4 0 0 0, gap 10 10", "[right, 145!][grow, fill]"));
        formBody.setOpaque(false);

        JPasswordField pfNewPin = UiTheme.passwordField("", "4-8 ký tự, khác 123456");
        JPasswordField pfConfirmPin = UiTheme.passwordField("", "Nhập lại mã PIN mới");
        JPasswordField pfOldPuk = UiTheme.passwordField("", "Nhập PUK hiện tại (mặc định: 888888)");
        JPasswordField pfNewPuk = UiTheme.passwordField("", "4-8 ký tự, khác 888888 & khác PIN");
        JPasswordField pfConfirmPuk = UiTheme.passwordField("", "Nhập lại mã PUK mới");

        if (needPin) {
            JLabel secPin = new JLabel("1. Thiết lập mã PIN mới",
                    new UiTheme.VectorIcon(UiTheme.IconType.KEY, 14, UiTheme.BRAND_NAVY), SwingConstants.LEFT);
            secPin.setIconTextGap(6);
            secPin.setFont(UiTheme.uiFont(Font.BOLD, 12));
            secPin.setForeground(UiTheme.BRAND_NAVY);
            formBody.add(secPin, "span 2, growx, gaptop 2");
            formBody.add(UiTheme.formLabel("Mã PIN mới:"));
            formBody.add(pfNewPin, "h 34!");
            formBody.add(UiTheme.formLabel("Xác nhận PIN mới:"));
            formBody.add(pfConfirmPin, "h 34!");
        }

        if (needPuk) {
            JLabel secPuk = new JLabel(needPin ? "2. Thiết lập mã PUK mới" : "Thiết lập mã PUK mới",
                    new UiTheme.VectorIcon(UiTheme.IconType.SHIELD, 14, UiTheme.BRAND_NAVY), SwingConstants.LEFT);
            secPuk.setIconTextGap(6);
            secPuk.setFont(UiTheme.uiFont(Font.BOLD, 12));
            secPuk.setForeground(UiTheme.BRAND_NAVY);
            formBody.add(secPuk, "span 2, growx, gaptop 6");
            formBody.add(UiTheme.formLabel("PUK hiện tại:"));
            formBody.add(pfOldPuk, "h 34!");
            formBody.add(UiTheme.formLabel("Mã PUK mới:"));
            formBody.add(pfNewPuk, "h 34!");
            formBody.add(UiTheme.formLabel("Xác nhận PUK mới:"));
            formBody.add(pfConfirmPuk, "h 34!");
        }

        JLabel lblInlineError = new JLabel(" ");
        lblInlineError.setFont(UiTheme.uiFont(Font.BOLD, 12));
        lblInlineError.setForeground(UiTheme.RED);
        formBody.add(lblInlineError, "span 2, growx, gaptop 4");

        JButton btnConfirm = UiTheme.primaryButton("Xác nhận & Kích hoạt thẻ", UiTheme.IconType.SHIELD);
        JButton btnCancel = UiTheme.secondaryButton("Hủy (Thoát phiên)", null);

        btnConfirm.addActionListener(e -> {
            lblInlineError.setText(" ");
            String newPin = new String(pfNewPin.getPassword());
            String confirmPin = new String(pfConfirmPin.getPassword());
            String oldPuk = new String(pfOldPuk.getPassword());
            String newPuk = new String(pfNewPuk.getPassword());
            String confirmPuk = new String(pfConfirmPuk.getPassword());

            if (needPin && !newPin.equals(confirmPin)) {
                lblInlineError.setText("Mã PIN mới và xác nhận PIN không khớp!");
                pfConfirmPin.requestFocusInWindow();
                return;
            }
            if (needPuk && !newPuk.equals(confirmPuk)) {
                lblInlineError.setText("Mã PUK mới và xác nhận PUK không khớp!");
                pfConfirmPuk.requestFocusInWindow();
                return;
            }
            try {
                cardService.completeFirstLoginChange(currentPin, newPin, oldPuk, newPuk);
                if (needPin) {
                    txtPinVerify.setText(newPin);
                }
                if (needPuk) {
                    txtOldPuk.setText(newPuk);
                }
                activatedOut[0] = true;
                dlg.dispose();
                JOptionPane.showMessageDialog(this,
                        "Kích hoạt thẻ thành công!\nMã PIN và mã PUK mới đã được lưu an toàn trên chip thẻ.\nHãy ghi nhớ mã PIN và PUK mới cho những lần sử dụng sau.",
                        "Kích hoạt thẻ thành công", JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception ex) {
                lblInlineError.setText(ex.getMessage());
            }
        });

        btnCancel.addActionListener(e -> {
            activatedOut[0] = false;
            dlg.dispose();
        });

        formBody.add(btnConfirm, "span 2, split 2, alignx right, gaptop 4, gapright 8, h 38!");
        formBody.add(btnCancel, "h 38!");

        UiTheme.RoundedPanel formCard = UiTheme.createSectionCard(
                "Đổi mã bảo mật thẻ thành viên",
                "Ghi nhớ mã PIN (đăng nhập/giao dịch) và mã PUK (mở khóa khi quên PIN)",
                UiTheme.IconType.LOCK, formBody);

        root.add(banner, "growx, wrap");
        root.add(formCard, "grow");

        dlg.setContentPane(root);
        dlg.getRootPane().setDefaultButton(btnConfirm);
        SwingUtilities.invokeLater(() -> (needPin ? pfNewPin : pfOldPuk).requestFocusInWindow());
        return dlg;
    }

    /**
     * Kiểm tra trạng thái báo mất / khóa từ Cloud Firestore trước mọi thao tác nhạy cảm.
     * Nếu phát hiện trạng thái "lost" hoặc "locked" -> tự động khóa ngay chip thẻ và trả về false.
     */
    private boolean ensureCardNotReportedLostOnCloud() {
        if (!firebaseService.isConnected()) {
            return true;
        }
        String uid = currentMember.firebaseUid;
        if (uid == null || uid.isEmpty()) {
            uid = txtFirebaseUid.getText().trim();
        }
        if (uid.isEmpty()) {
            return true;
        }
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

    private void loadBookingsSilently() {
        if (!firebaseService.isConnected()) return;
        String uid = currentMember.firebaseUid;
        if (uid == null || uid.isEmpty()) {
            uid = txtFirebaseUid.getText().trim();
        }
        if (uid.isEmpty()) return;
        try {
            loadedBookings = firebaseService.fetchUnpaidBookingsForUser(uid);
            bookingTableModel.setRowCount(0);
            for (CardModels.BookingItem b : loadedBookings) {
                bookingTableModel.addRow(new Object[] {
                        b.bookingId, b.pitchName, b.bookingDate,
                        b.startTime + " - " + b.endTime,
                        vndFormat.format(b.totalAmount),
                        formatBookingStatus(b.bookingStatus, b.paymentStatus)
                });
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
                txtCardId.setText(info.cardId);
                txtFirebaseUid.setText(info.firebaseUid);
                txtFullName.setText(info.fullName);
                txtPhone.setText(info.phoneNumber);
                txtDob.setText(info.dateOfBirth);
                txtTeamName.setText(info.teamName);
                lblVisualCardId.setText("ID: " + info.cardId);
                lblVisualHolder.setText(info.fullName);
                lblVisualHolder.setForeground(Color.WHITE);
            } else {
                currentMember = new CardModels.MemberInfo();
                syncEditFieldsFromCurrentMember();
            }
            byte[] avatar = cardService.readAvatar();
            applyLoadedAvatarToViews(avatar);
            refreshMemberInfoTable();
        } catch (Exception ignored) {
        }
    }

    private void applyLoadedAvatarToViews(byte[] avatarBytes) {
        pendingAvatarBytes = (avatarBytes != null && avatarBytes.length > 0) ? avatarBytes : null;
        avatarDirty = false;
        if (pendingAvatarBytes != null) {
            String infoText = String.format(Locale.US, "Trên thẻ (%.1f KB)", pendingAvatarBytes.length / 1024.0);
            if (cardAvatarView != null) cardAvatarView.setAvatarBytes(pendingAvatarBytes);
            if (profileAvatarView != null) profileAvatarView.setAvatarBytes(pendingAvatarBytes);
            if (lblAvatarInfo != null) lblAvatarInfo.setText(infoText);
            if (memberTableLoaded) {
                if (viewAvatarView != null) viewAvatarView.setAvatarBytes(pendingAvatarBytes);
                if (lblViewAvatarInfo != null) lblViewAvatarInfo.setText(infoText);
            } else {
                if (viewAvatarView != null) viewAvatarView.clearAvatar();
                if (lblViewAvatarInfo != null) lblViewAvatarInfo.setText("Chưa đọc từ thẻ");
            }
        } else {
            if (cardAvatarView != null) cardAvatarView.clearAvatar();
            if (viewAvatarView != null) viewAvatarView.clearAvatar();
            if (profileAvatarView != null) profileAvatarView.clearAvatar();
            if (lblViewAvatarInfo != null) lblViewAvatarInfo.setText(memberTableLoaded ? "Chưa có ảnh" : "Chưa đọc từ thẻ");
            if (lblAvatarInfo != null) lblAvatarInfo.setText("Chưa có ảnh");
        }
    }

    private void onChooseAvatarImage() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Chọn ảnh đại diện chủ thẻ (JPG / PNG)");
        chooser.setFileFilter(new FileNameExtensionFilter("Hình ảnh (JPG, JPEG, PNG)", "jpg", "jpeg", "png"));
        if (chooser.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        try {
            byte[] compressed = SmartCardService.compressAvatarFromFile(chooser.getSelectedFile());
            pendingAvatarBytes = compressed;
            avatarDirty = true;
            profileAvatarView.setAvatarBytes(compressed);
            lblAvatarInfo.setText(String.format(Locale.US, "Sẵn sàng (%.1f KB)", compressed.length / 1024.0));
        } catch (Exception ex) {
            showError("Không thể xử lý ảnh: " + ex.getMessage());
        }
    }

    private void onClearAvatarImage() {
        pendingAvatarBytes = null;
        avatarDirty = true;
        if (profileAvatarView != null) profileAvatarView.clearAvatar();
        if (lblAvatarInfo != null) lblAvatarInfo.setText("Sẽ xóa khi lưu");
    }

    private void onFindFirebaseUser() {
        if (!isAdminMode) {
            showError("Chỉ Quản trị viên mới có quyền tra cứu thông tin thành viên!");
            return;
        }
        String keyword = txtSearchFirebaseUser.getText().trim();
        if (keyword.isEmpty()) {
            showError("Vui lòng nhập Email, Số điện thoại hoặc mã tài khoản cần tìm!");
            return;
        }
        if (!firebaseService.isConnected()) {
            showError("Chưa kết nối máy chủ! Vui lòng bấm 'Đồng bộ' ở thanh trên cùng.");
            return;
        }
        try {
            Map<String, Object> user = firebaseService.findUserByEmailOrPhone(keyword);
            if (user == null) {
                showError("Không tìm thấy khách hàng phù hợp.");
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
            showMemberCardState(MEMBER_STATE_EDIT);

            // Nếu tài khoản trên Firebase có sẵn avatarUrl -> tải nền để hiển thị sẵn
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

            JOptionPane.showMessageDialog(this, "Đã tải hồ sơ khách hàng: " + txtFullName.getText());
        } catch (Exception ex) {
            showError("Lỗi tìm khách hàng: " + ex.getMessage());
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
            cardService.savePersonalInfo(info);
            if (avatarDirty) {
                cardService.saveAvatar(pendingAvatarBytes);
                applyLoadedAvatarToViews(pendingAvatarBytes);
            }
            // Thống nhất kho lưu thẻ: nếu thẻ đã có mã thẻ, tự chuyển về data/cards/<cardId>.eeprom
            if (info.cardId != null && !info.cardId.trim().isEmpty()) {
                Path unifiedPath = SmartCardService.getCardFilePath(ADMIN_CARDS_DIR, info.cardId);
                Path currentPath = cardService.getStoragePath();
                boolean wasDefaultTemp = currentPath != null
                        && currentPath.getFileName().toString().equalsIgnoreCase("virtual_card.eeprom");
                cardService.migrateStoragePath(unifiedPath, wasDefaultTemp);
            }
            currentMember = info;
            memberTableLoaded = true;
            applyLoadedAvatarToViews(pendingAvatarBytes);
            lblVisualCardId.setText("ID: " + info.cardId);
            lblVisualHolder.setText(info.fullName);
            lblVisualHolder.setForeground(Color.WHITE);

            syncCardStateToFirebase(true);
            refreshCardSummary();
            refreshMemberInfoTable();
            updateViewTableStatus();
            showMemberCardState(MEMBER_STATE_VIEW);
            syncAdminRowFromCurrentCard();
            loadBookingsSilently();
            JOptionPane.showMessageDialog(this, "Đã lưu thông tin & ảnh chủ thẻ thành công!");
        } catch (Exception ex) {
            showError(ex.getMessage());
        }
    }

    private void onReadPersonalInfo() {
        try {
            CardModels.MemberInfo info = cardService.readPersonalInfo();
            byte[] avatar = cardService.readAvatar();
            memberTableLoaded = true;
            applyLoadedAvatarToViews(avatar);
            if (info == null || ((info.cardId == null || info.cardId.isEmpty())
                    && (info.fullName == null || info.fullName.isEmpty()))) {
                currentMember = new CardModels.MemberInfo();
                syncEditFieldsFromCurrentMember();
                refreshMemberInfoTable();
                updateViewTableStatus();
                showMemberCardState(MEMBER_STATE_VIEW);
                JOptionPane.showMessageDialog(this,
                        "Thẻ này chưa có thông tin cá nhân.\nHãy bấm 'Sửa thông tin' để cập nhật hồ sơ chủ thẻ.",
                        "Thông báo", JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            currentMember = info;
            syncEditFieldsFromCurrentMember();
            lblVisualCardId.setText("ID: " + info.cardId);
            lblVisualHolder.setText(info.fullName);
            lblVisualHolder.setForeground(Color.WHITE);
            refreshMemberInfoTable();
            updateViewTableStatus();
            showMemberCardState(MEMBER_STATE_VIEW);
            JOptionPane.showMessageDialog(this, "Đã đọc thông tin & ảnh chủ thẻ thành công!");
        } catch (Exception ex) {
            showError(ex.getMessage());
        }
    }

    /**
     * Cách 1: Chủ thẻ nhập số tiền -> gọi PayOS API v2 tạo mã QR thật cho tài khoản ngân hàng Admin
     * -> tự động đối soát trực tiếp máy chủ PayOS mỗi 3 giây -> CHỈ cộng tiền vào thẻ (ký số RSA-1024)
     * sau khi ngân hàng xác nhận đã nhận đủ tiền (status == PAID && amountPaid >= amount).
     * Tuyệt đối KHÔNG cho phép người dùng tự bấm nút xác nhận chuyển tiền (chống gian lận).
     */
    private void onTopUp() {
        try {
            if (!cardService.isCardInserted()) {
                showError("Chưa quẹt thẻ thành viên! Hãy bấm 'Quẹt thẻ' ở thanh trên cùng trước.");
                return;
            }
            if (!cardService.isPinVerifiedSession()) {
                showError("Vui lòng nhập mã PIN xác thực thẻ trước khi tạo mã QR nạp tiền!");
                return;
            }
            int amount = parseVndAmount(txtTopUpAmount.getText());
            if (amount < TopUpQrService.MIN_PAYOS_AMOUNT_VND) {
                showError("Số tiền nạp qua mã QR PayOS tối thiểu là "
                        + vndFormat.format(TopUpQrService.MIN_PAYOS_AMOUNT_VND) + " VND!");
                return;
            }
            if (!ensureCardNotReportedLostOnCloud()) {
                return;
            }

            TopUpQrService.AdminPaymentConfig cfg = TopUpQrService.loadConfig(
                    firebaseService.fetchAdminBankInfoFromCloud());
            if (!cfg.hasPayOsCredentials()) {
                showError("Chưa cấu hình đầy đủ 3 khóa PayOS trong file môi trường (.env)!\n\n"
                        + "Để đảm bảo an toàn (chỉ cộng tiền sau khi ngân hàng Admin thực nhận tiền), "
                        + "chức năng nạp tiền bằng mã QR yêu cầu cấu hình:\n"
                        + "- PAYOS_CLIENT_ID\n- PAYOS_API_KEY\n- PAYOS_CHECKSUM_KEY\n\n"
                        + "File .env: " + EnvConfig.getActiveEnvFilePath().toAbsolutePath() + "\n"
                        + "Hoặc vui lòng nhờ Admin nạp tiền trực tiếp ở Tab Quản trị.");
                return;
            }

            String cardId = (currentMember.cardId != null && !currentMember.cardId.trim().isEmpty())
                    ? currentMember.cardId.trim()
                    : safeFieldValue(cardService.getCardId(), "CARD");

            setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            new SwingWorker<TopUpQrService.TopUpQrSession, Void>() {
                @Override
                protected TopUpQrService.TopUpQrSession doInBackground() throws Exception {
                    return TopUpQrService.createVerifiedPayOsSession(cfg, cardId, amount);
                }

                @Override
                protected void done() {
                    setCursor(Cursor.getDefaultCursor());
                    try {
                        TopUpQrService.TopUpQrSession session = get();
                        JDialog qrDialog = createTopUpQrDialog(amount, session, cfg);
                        qrDialog.setVisible(true);
                    } catch (java.util.concurrent.ExecutionException ee) {
                        Throwable cause = ee.getCause() != null ? ee.getCause() : ee;
                        showError(cause.getMessage());
                    } catch (Exception ex) {
                        showError(ex.getMessage());
                    }
                }
            }.execute();
        } catch (NumberFormatException nfe) {
            showError("Vui lòng nhập số tiền nạp hợp lệ (VND)!");
        } catch (Exception ex) {
            showError(ex.getMessage());
        }
    }

    private JDialog createTopUpQrDialog(
            int amount, TopUpQrService.TopUpQrSession session, TopUpQrService.AdminPaymentConfig cfg) {
        JDialog dlg = new JDialog(this, "Quét mã QR PayOS để nạp tiền vào thẻ", true);
        dlg.setSize(810, 550);
        dlg.setMinimumSize(new Dimension(750, 510));
        dlg.setLocationRelativeTo(this);
        dlg.getContentPane().setBackground(UiTheme.BG_CANVAS);

        final AtomicBoolean completed = new AtomicBoolean(false);
        final AtomicBoolean cancelledOnServer = new AtomicBoolean(false);
        final AtomicBoolean pollingInFlight = new AtomicBoolean(false);
        final Timer[] timers = new Timer[2]; // [0] = countdownTimer, [1] = payosPollTimer

        JPanel outer = new JPanel(new MigLayout("fill, insets 14", "[grow, fill]", "[grow, fill]"));
        outer.setBackground(UiTheme.BG_CANVAS);

        JPanel body = new JPanel(new MigLayout("fill, insets 4 0 0 0, gap 16 10", "[280!, fill][grow, fill, 0::]", "[grow, fill][]"));
        body.setOpaque(false);

        // ===== CỘT TRÁI: KHUNG MÃ QR THẬT TỪ PAYOS + ĐẾM NGƯỢC 15 PHÚT =====
        JPanel leftCol = new JPanel(new MigLayout("wrap 1, fillx, insets 0, gapy 10", "[grow, center]"));
        leftCol.setOpaque(false);

        UiTheme.RoundedPanel qrFrame = new UiTheme.RoundedPanel(
                new MigLayout("fill, insets 10", "[center]", "[center]"),
                14, Color.WHITE, UiTheme.BORDER_STRONG);
        JLabel lblQrImage = new JLabel("Đang tải mã QR PayOS...", SwingConstants.CENTER);
        lblQrImage.setFont(UiTheme.uiFont(Font.BOLD, 12));
        lblQrImage.setForeground(UiTheme.TEXT_MUTED);
        lblQrImage.setPreferredSize(new Dimension(248, 248));
        qrFrame.add(lblQrImage, "w 248!, h 248!");

        UiTheme.StatusPill modePill = new UiTheme.StatusPill(
                "PayOS Live • Đối soát ngân hàng", UiTheme.EMERALD_BG, UiTheme.EMERALD, UiTheme.EMERALD_TEXT);

        JLabel lblCountdown = new JLabel("Hiệu lực mã QR: 15:00", SwingConstants.CENTER);
        lblCountdown.setFont(UiTheme.uiFont(Font.BOLD, 12));
        lblCountdown.setForeground(UiTheme.TEXT_SECONDARY);

        leftCol.add(qrFrame, "w 270!, h 270!");
        leftCol.add(modePill);
        leftCol.add(lblCountdown, "growx");

        // Tải ảnh QR quét được từ chuỗi EMVCo qrCode do PayOS trả về (tuyệt đối không dùng ảnh QR giả)
        new SwingWorker<BufferedImage, Void>() {
            @Override
            protected BufferedImage doInBackground() {
                return TopUpQrService.fetchScannablePayOsQrImage(session, 248);
            }

            @Override
            protected void done() {
                try {
                    BufferedImage fetched = get();
                    if (fetched != null) {
                        Image scaled = fetched.getScaledInstance(248, 248, Image.SCALE_SMOOTH);
                        lblQrImage.setText(null);
                        lblQrImage.setIcon(new ImageIcon(scaled));
                    } else {
                        lblQrImage.setText("<html><div style='text-align:center;width:210px'>Không tải được ảnh QR.<br/>Vui lòng chuyển khoản theo STK bên phải hoặc bấm 'Mở trang PayOS'.</div></html>");
                    }
                } catch (Exception ignored) {
                    lblQrImage.setText("<html><div style='text-align:center;width:210px'>Không tải được ảnh QR.<br/>Hãy bấm 'Mở trang PayOS'.</div></html>");
                }
            }
        }.execute();

        // ===== CỘT PHẢI: THÔNG TIN CHUYỂN KHOẢN PAYOS & TRẠNG THÁI ĐỐI SOÁT NGÂN HÀNG =====
        JPanel rightCol = new JPanel(new MigLayout("wrap 1, fill, insets 0, gapy 10", "[grow, fill]", "[][][grow]"));
        rightCol.setOpaque(false);

        String holderName = safeFieldValue(currentMember.fullName, "Chủ thẻ thành viên");
        String holderCardId = safeFieldValue(currentMember.cardId, "");
        String holderLine = holderCardId.isEmpty() ? holderName : (holderName + " (" + holderCardId + ")");

        UiTheme.RoundedPanel infoBox = new UiTheme.RoundedPanel(
                new MigLayout("wrap 2, fillx, insets 12 16 12 16, gap 10 8", "[124!, right][grow, fill]"),
                12, UiTheme.BG_SUBTLE, UiTheme.BORDER_SUBTLE);

        JLabel lblHolderVal = new JLabel(holderLine);
        lblHolderVal.setFont(UiTheme.uiFont(Font.BOLD, 13));
        lblHolderVal.setForeground(UiTheme.BRAND_NAVY);

        JLabel lblAmountVal = new JLabel(vndFormat.format(amount) + " VND");
        lblAmountVal.setFont(UiTheme.uiFont(Font.BOLD, 18));
        lblAmountVal.setForeground(UiTheme.EMERALD_TEXT);

        JLabel lblBankVal = new JLabel(session.bankName + " (" + session.bankId + ")");
        lblBankVal.setFont(UiTheme.uiFont(Font.BOLD, 13));
        lblBankVal.setForeground(UiTheme.TEXT_PRIMARY);

        JLabel lblAccNumVal = new JLabel(session.accountNumber);
        lblAccNumVal.setFont(UiTheme.monoFont(Font.BOLD, 14));
        lblAccNumVal.setForeground(UiTheme.BRAND_NAVY);
        JButton btnCopyAcc = UiTheme.quickChipButton("Sao chép");
        btnCopyAcc.addActionListener(e -> copyToClipboard(session.accountNumber, btnCopyAcc));

        JLabel lblAccNameVal = new JLabel(session.accountName);
        lblAccNameVal.setFont(UiTheme.uiFont(Font.BOLD, 13));
        lblAccNameVal.setForeground(UiTheme.TEXT_PRIMARY);

        JLabel lblDescVal = new JLabel(session.description);
        lblDescVal.setFont(UiTheme.monoFont(Font.BOLD, 13));
        lblDescVal.setForeground(UiTheme.BLUE_TEXT);
        JButton btnCopyDesc = UiTheme.quickChipButton("Sao chép");
        btnCopyDesc.addActionListener(e -> copyToClipboard(session.description, btnCopyDesc));

        JLabel lblOrderCodeVal = new JLabel("#" + session.orderCode);
        lblOrderCodeVal.setFont(UiTheme.monoFont(Font.PLAIN, 12));
        lblOrderCodeVal.setForeground(UiTheme.TEXT_MUTED);

        infoBox.add(UiTheme.formLabel("Chủ thẻ nạp:"));
        infoBox.add(lblHolderVal, "growx");

        infoBox.add(UiTheme.formLabel("Số tiền nạp:"));
        infoBox.add(lblAmountVal, "growx");

        infoBox.add(UiTheme.formLabel("Ngân hàng nhận:"));
        infoBox.add(lblBankVal, "growx");

        infoBox.add(UiTheme.formLabel("Số tài khoản:"));
        JPanel accRow = new JPanel(new MigLayout("insets 0, fillx, gap 8", "[grow, fill][]"));
        accRow.setOpaque(false);
        accRow.add(lblAccNumVal);
        accRow.add(btnCopyAcc, "h 26!");
        infoBox.add(accRow, "growx");

        infoBox.add(UiTheme.formLabel("Chủ tài khoản:"));
        infoBox.add(lblAccNameVal, "growx");

        infoBox.add(UiTheme.formLabel("Nội dung CK:"));
        JPanel descRow = new JPanel(new MigLayout("insets 0, fillx, gap 8", "[grow, fill][]"));
        descRow.setOpaque(false);
        descRow.add(lblDescVal);
        descRow.add(btnCopyDesc, "h 26!");
        infoBox.add(descRow, "growx");

        infoBox.add(UiTheme.formLabel("Mã đơn PayOS:"));
        infoBox.add(lblOrderCodeVal, "growx");

        // Banner trạng thái đối soát ngân hàng theo thời gian thực (KHÔNG có nút tự xác nhận)
        UiTheme.RoundedPanel statusBanner = new UiTheme.RoundedPanel(
                new MigLayout("wrap 1, fillx, insets 10 12 10 12, gapy 3", "[grow, fill, 0::]"),
                10, UiTheme.EMERALD_BG, UiTheme.BORDER_SUBTLE);
        JLabel lblStatusTitle = new JLabel("Đang chờ ngân hàng Admin xác nhận nhận tiền...");
        lblStatusTitle.setFont(UiTheme.uiFont(Font.BOLD, 12));
        lblStatusTitle.setForeground(UiTheme.EMERALD_TEXT);

        JLabel lblStatusSub1 = new JLabel("Tự động đối soát PayOS mỗi 3 giây — không cần bấm xác nhận.");
        lblStatusSub1.setFont(UiTheme.uiFont(Font.PLAIN, 11));
        lblStatusSub1.setForeground(UiTheme.TEXT_SECONDARY);

        JLabel lblStatusSub2 = new JLabel("Tiền chỉ cộng vào thẻ sau khi ngân hàng thực nhận đủ số tiền.");
        lblStatusSub2.setFont(UiTheme.uiFont(Font.PLAIN, 11));
        lblStatusSub2.setForeground(UiTheme.TEXT_SECONDARY);

        JLabel lblLastCheck = new JLabel("Trạng thái: Chờ chuyển khoản (PENDING)");
        lblLastCheck.setFont(UiTheme.monoFont(Font.BOLD, 11));
        lblLastCheck.setForeground(UiTheme.BLUE_TEXT);

        statusBanner.add(lblStatusTitle, "growx");
        statusBanner.add(lblStatusSub1, "growx");
        statusBanner.add(lblStatusSub2, "growx");
        statusBanner.add(lblLastCheck, "growx, gaptop 2");

        rightCol.add(infoBox, "growx");
        rightCol.add(statusBanner, "growx, aligny top");

        // Thanh nút cuối hộp thoại — CHỈ giữ các nút an toàn, TUYỆT ĐỐI KHÔNG có nút người dùng tự bấm cộng tiền
        JButton btnCheckNow = UiTheme.infoButton("Kiểm tra giao dịch", UiTheme.IconType.REFRESH);
        JButton btnOpenCheckout = UiTheme.secondaryButton("Mở trang PayOS", UiTheme.IconType.CLOUD);
        btnOpenCheckout.setEnabled(session.checkoutUrl != null && !session.checkoutUrl.trim().isEmpty());
        JButton btnCancel = UiTheme.secondaryButton("Hủy giao dịch", null);

        Runnable stopTimers = () -> {
            if (timers[0] != null) timers[0].stop();
            if (timers[1] != null) timers[1].stop();
        };

        Runnable cancelPendingOnPayOsAsync = () -> {
            if (!completed.get() && cancelledOnServer.compareAndSet(false, true)) {
                new SwingWorker<Void, Void>() {
                    @Override
                    protected Void doInBackground() {
                        TopUpQrService.cancelPayOsOrder(cfg, session.orderCode, "Nguoi dung huy giao dich nap the");
                        return null;
                    }
                }.execute();
            }
        };

        Runnable pollPayOsOnce = () -> {
            if (completed.get() || !pollingInFlight.compareAndSet(false, true)) {
                return;
            }
            new SwingWorker<TopUpQrService.PaymentVerificationResult, Void>() {
                @Override
                protected TopUpQrService.PaymentVerificationResult doInBackground() {
                    return TopUpQrService.verifyPayOsPayment(cfg, session.orderCode);
                }

                @Override
                protected void done() {
                    pollingInFlight.set(false);
                    if (completed.get()) {
                        return;
                    }
                    String nowStr = RSA_TIME_FMT.format(Instant.now());
                    try {
                        TopUpQrService.PaymentVerificationResult res = get();
                        if (res != null && res.isBankConfirmedPaid(session.orderCode, amount)) {
                            // CHỈ cộng tiền khi PayOS xác nhận PAID + khớp orderCode + amountPaid >= amount + remaining == 0
                            if (completed.compareAndSet(false, true)) {
                                stopTimers.run();
                                lblStatusTitle.setText("Ngân hàng Admin đã nhận đủ tiền! Đang cộng tiền vào thẻ...");
                                lblStatusTitle.setForeground(UiTheme.EMERALD_TEXT);
                                lblLastCheck.setText("[" + nowStr + "] ĐÃ THANH TOÁN (PAID • " + vndFormat.format(res.amountPaid) + " VND)");
                                completeUserQrTopUp(dlg, amount, session, res);
                            }
                        } else if (res != null && ("CANCELLED".equalsIgnoreCase(res.status) || "EXPIRED".equalsIgnoreCase(res.status))) {
                            stopTimers.run();
                            lblStatusTitle.setText("Giao dịch PayOS đã bị hủy hoặc hết hạn (" + res.status + ").");
                            lblStatusTitle.setForeground(UiTheme.RED_TEXT);
                            lblLastCheck.setText("[" + nowStr + "] Trạng thái PayOS: " + res.status);
                            btnCheckNow.setEnabled(false);
                            btnOpenCheckout.setEnabled(false);
                        } else if (res != null && res.amountPaid > 0 && res.amountPaid < amount) {
                            lblStatusTitle.setText("Chưa đủ số tiền yêu cầu — vui lòng chuyển tiếp phần còn thiếu!");
                            lblStatusTitle.setForeground(UiTheme.AMBER_TEXT);
                            lblLastCheck.setText("[" + nowStr + "] Đã nhận: " + vndFormat.format(res.amountPaid)
                                    + " / " + vndFormat.format(amount) + " VND (Còn thiếu: "
                                    + vndFormat.format(Math.max(0, amount - res.amountPaid)) + " VND)");
                        } else {
                            String st = (res == null || res.status == null || res.status.isEmpty()) ? "UNKNOWN" : res.status;
                            lblLastCheck.setText("[" + nowStr + "] Chưa nhận được tiền (Trạng thái PayOS: " + st + ")");
                        }
                    } catch (Exception ex) {
                        lblLastCheck.setText("[" + nowStr + "] Đang thử kết nối lại PayOS...");
                    }
                }
            }.execute();
        };

        btnCheckNow.addActionListener(e -> {
            lblLastCheck.setText("Đang kiểm tra trạng thái đơn #" + session.orderCode + " từ máy chủ PayOS...");
            pollPayOsOnce.run();
        });

        btnOpenCheckout.addActionListener(e -> {
            try {
                if (Desktop.isDesktopSupported() && session.checkoutUrl != null && !session.checkoutUrl.trim().isEmpty()) {
                    Desktop.getDesktop().browse(URI.create(session.checkoutUrl.trim()));
                }
            } catch (Exception ex) {
                showError("Không thể mở trình duyệt: " + ex.getMessage());
            }
        });

        btnCancel.addActionListener(e -> {
            stopTimers.run();
            cancelPendingOnPayOsAsync.run();
            dlg.dispose();
        });

        // Bộ đếm ngược 15 phút (giống ONLINE_HOLD_MINUTES = 15 bên AndroidAdvance)
        timers[0] = new Timer(1000, e -> {
            long remainMs = session.expiresAtMs - System.currentTimeMillis();
            if (remainMs <= 0) {
                stopTimers.run();
                cancelPendingOnPayOsAsync.run();
                lblCountdown.setText("Mã QR đã hết hạn (15:00)");
                lblCountdown.setForeground(UiTheme.RED_TEXT);
                lblStatusTitle.setText("Mã QR đã hết hiệu lực — vui lòng đóng và tạo mã mới.");
                lblStatusTitle.setForeground(UiTheme.RED_TEXT);
                btnCheckNow.setEnabled(false);
                btnOpenCheckout.setEnabled(false);
            } else {
                long totalSec = remainMs / 1000L;
                long mins = totalSec / 60L;
                long secs = totalSec % 60L;
                lblCountdown.setText(String.format("Hiệu lực mã QR: %02d:%02d", mins, secs));
                if (totalSec <= 60) {
                    lblCountdown.setForeground(UiTheme.RED_TEXT);
                }
            }
        });
        timers[0].start();

        // Tự động đối soát PayOS mỗi 3 giây (chỉ tự cộng tiền khi ngân hàng thực nhận)
        timers[1] = new Timer(3000, e -> pollPayOsOnce.run());
        timers[1].start();

        dlg.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                stopTimers.run();
                cancelPendingOnPayOsAsync.run();
            }

            @Override
            public void windowClosed(WindowEvent e) {
                stopTimers.run();
                cancelPendingOnPayOsAsync.run();
            }
        });

        body.add(leftCol, "aligny top");
        body.add(rightCol, "grow, wrap");
        body.add(btnCheckNow, "span 2, split 3, alignx right, gaptop 6, gapright 8, h 38!");
        body.add(btnOpenCheckout, "gapright 8, h 38!");
        body.add(btnCancel, "h 38!");

        UiTheme.RoundedPanel card = UiTheme.createSectionCard(
                "Quét mã QR PayOS nạp tiền vào ví thẻ",
                "Chỉ tự động cộng tiền sau khi ngân hàng Admin xác nhận đã nhận đủ tiền • Bảo vệ ký số RSA-1024",
                UiTheme.IconType.WALLET, body);

        outer.add(card, "grow");
        dlg.setContentPane(outer);
        return dlg;
    }

    private void completeUserQrTopUp(
            JDialog qrDialog, int amount, TopUpQrService.TopUpQrSession session,
            TopUpQrService.PaymentVerificationResult verification) {
        // Kiểm tra kép chống cộng tiền không hợp lệ hoặc cộng lặp cùng 1 đơn PayOS
        if (verification == null || !verification.isBankConfirmedPaid(session.orderCode, amount)) {
            showError("Giao dịch chưa được ngân hàng xác nhận thanh toán thành công!");
            return;
        }
        if (!creditedPayOsOrders.add(session.orderCode)) {
            return;
        }
        try {
            cardService.topUp(amount);
            syncCardStateToFirebase(false);
            String effectiveCardId = safeFieldValue(currentMember.cardId, "");
            if (effectiveCardId.isEmpty()) {
                try {
                    effectiveCardId = safeFieldValue(cardService.getCardId(), "");
                } catch (Exception ignored) {
                }
            }
            String txRef = (verification.transactionRef != null && !verification.transactionRef.isEmpty())
                    ? (" | Ref NH: " + verification.transactionRef)
                    : "";
            firebaseService.recordCardTransaction(
                    currentMember.firebaseUid, effectiveCardId,
                    "topup", amount, 0,
                    "Nạp tiền QR PayOS #" + session.orderCode + " (" + session.description + ")" + txRef, "",
                    cardService.getLastVerifiedSignatureBase64());
            refreshCardSummary();
            syncAdminRowFromCurrentCard();
            txtTopUpAmount.setText("");

            CardModels.CardSummary s = cardService.getSummary();
            if (qrDialog != null) {
                qrDialog.dispose();
            }
            JOptionPane.showMessageDialog(this, String.format(
                    "NGÂN HÀNG ĐÃ NHẬN TIỀN — NẠP THẺ THÀNH CÔNG!\n"
                            + "- Số tiền đã nhận: +%s VND\n"
                            + "- Mã đơn PayOS: #%d\n"
                            + "%s"
                            + "- Số dư ví thẻ mới: %s VND",
                    vndFormat.format(amount),
                    session.orderCode,
                    (verification.transactionRef != null && !verification.transactionRef.isEmpty())
                            ? ("- Mã giao dịch ngân hàng: " + verification.transactionRef + "\n")
                            : "",
                    vndFormat.format(s.balance)),
                    "Nạp tiền thành công", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            creditedPayOsOrders.remove(session.orderCode);
            showError("Đã nhận tiền PayOS nhưng lỗi khi ghi vào thẻ: " + ex.getMessage());
        }
    }

    private static void copyToClipboard(String text, JButton triggerBtn) {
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

    private static int parseVndAmount(String raw) {
        if (raw == null) {
            throw new NumberFormatException("empty");
        }
        String cleaned = raw.trim().replace(".", "").replace(",", "").replace(" ", "");
        if (cleaned.isEmpty()) {
            throw new NumberFormatException("empty");
        }
        return Integer.parseInt(cleaned);
    }

    private void onPayService() {
        CardModels.ServiceItem srv = (CardModels.ServiceItem) cboServices.getSelectedItem();
        if (srv == null)
            return;
        int qty = (Integer) spnServiceQty.getValue();
        int total = (int) Math.round(srv.price * qty);
        try {
            if (!ensureCardNotReportedLostOnCloud()) {
                return;
            }
            int confirm = JOptionPane.showConfirmDialog(this,
                    String.format("Xác nhận THANH TOÁN DỊCH VỤ?\n- Dịch vụ: %s × %d\n- Tổng tiền: %s VND",
                            srv.name, qty, vndFormat.format(total)),
                    "Xác nhận thanh toán dịch vụ", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (confirm != JOptionPane.YES_OPTION) return;

            CardModels.PayResult res = cardService.pay(total, CardConstants.TX_PAY_SERVICE, srv.serviceId);
            syncCardStateToFirebase(false);
            firebaseService.recordCardTransaction(
                    currentMember.firebaseUid, currentMember.cardId,
                    "pay_service", total, res.earnedPoints,
                    "Mua dịch vụ: " + srv.name + " x" + qty, "", res.rsaSignatureBase64);
            refreshCardSummary();
            syncAdminRowFromCurrentCard();
            JOptionPane.showMessageDialog(this, String.format(
                    "Thanh toán dịch vụ thành công!\nSố tiền: %s VND\nĐiểm cộng thêm: +%d điểm\nSố dư mới: %s VND",
                    vndFormat.format(total), res.earnedPoints, vndFormat.format(res.newBalance)));
        } catch (Exception ex) {
            showError(ex.getMessage());
        }
    }

    private void onLoadBookingsFromFirebase() {
        if (!firebaseService.isConnected()) {
            showError("Đang ở chế độ ngoại tuyến. Bạn có thể dùng mục 'Thanh toán tiền sân nhanh tại quầy' bên dưới.");
            return;
        }
        String uid = txtFirebaseUid.getText().trim();
        if (uid.isEmpty()) {
            showError("Chưa có thông tin tài khoản chủ thẻ! Hãy nhập PIN hoặc tìm khách hàng ở Tab 'Chủ thẻ' trước.");
            return;
        }
        try {
            loadedBookings = firebaseService.fetchUnpaidBookingsForUser(uid);
            bookingTableModel.setRowCount(0);
            for (CardModels.BookingItem b : loadedBookings) {
                bookingTableModel.addRow(new Object[] {
                        b.bookingId, b.pitchName, b.bookingDate,
                        b.startTime + " - " + b.endTime,
                        vndFormat.format(b.totalAmount),
                        formatBookingStatus(b.bookingStatus, b.paymentStatus)
                });
            }
            if (loadedBookings.isEmpty()) {
                JOptionPane.showMessageDialog(this, "Khách hàng này không có đơn đặt sân nào chờ thanh toán.");
            }
        } catch (Exception ex) {
            showError("Lỗi tải đơn đặt sân: " + ex.getMessage());
        }
    }

    private void onPaySelectedBooking() {
        int row = tblBookings.getSelectedRow();
        if (row < 0 || row >= loadedBookings.size()) {
            showError("Hãy chọn 1 đơn đặt sân trong bảng trước!");
            return;
        }
        CardModels.BookingItem b = loadedBookings.get(row);
        int amount = (int) Math.round(b.totalAmount);
        try {
            if (!ensureCardNotReportedLostOnCloud()) {
                return;
            }
            int confirm = JOptionPane.showConfirmDialog(this,
                    String.format("Xác nhận THANH TOÁN & CHECK-IN?\n- Sân: %s\n- Ngày / Giờ: %s (%s - %s)\n- Tổng tiền: %s VND",
                            b.pitchName, b.bookingDate, b.startTime, b.endTime, vndFormat.format(amount)),
                    "Xác nhận thanh toán đặt sân", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (confirm != JOptionPane.YES_OPTION) return;

            CardModels.PayResult res = cardService.pay(amount, CardConstants.TX_PAY_BOOKING, b.bookingId);
            firebaseService.markBookingPaidAndCheckedIn(b.bookingId, currentMember.cardId, res.rsaSignatureBase64);
            syncCardStateToFirebase(false);
            firebaseService.recordCardTransaction(
                    currentMember.firebaseUid, currentMember.cardId,
                    "pay_booking", amount, res.earnedPoints,
                    "Check-in & Thanh toán sân: " + b.pitchName, b.bookingId, res.rsaSignatureBase64);
            refreshCardSummary();
            syncAdminRowFromCurrentCard();
            loadBookingsSilently();
            JOptionPane.showMessageDialog(this, String.format(
                    "CHECK-IN & THANH TOÁN THÀNH CÔNG!\nSân: %s\nSố tiền: %s VND\nĐiểm tích lũy: +%d điểm\nSố dư mới: %s VND",
                    b.pitchName, vndFormat.format(amount), res.earnedPoints, vndFormat.format(res.newBalance)));
        } catch (Exception ex) {
            showError(ex.getMessage());
        }
    }

    private void onPayManualPitch() {
        String raw = txtManualBookingAmount.getText().trim();
        if (raw.isEmpty()) {
            showError("Vui lòng nhập số tiền sân vãng lai cần thu!\n(Nếu khách đã đặt trước trên ứng dụng, hãy chọn đơn ở mục 1 phía trên.)");
            txtManualBookingAmount.requestFocusInWindow();
            return;
        }
        try {
            int amount = Integer.parseInt(raw);
            if (amount <= 0) {
                showError("Số tiền thanh toán phải lớn hơn 0!");
                return;
            }
            if (!ensureCardNotReportedLostOnCloud()) {
                return;
            }
            String extraWarning = loadedBookings.isEmpty()
                    ? ""
                    : ("\n\nLưu ý: Khách đang có " + loadedBookings.size()
                            + " đơn đặt trước ở bảng trên — thao tác này thu tiền vãng lai, KHÔNG gạch nợ đơn đặt trước.");
            int confirm = JOptionPane.showConfirmDialog(this,
                    String.format("Xác nhận THU TIỀN SÂN VÃNG LAI tại quầy?\n- Số tiền: %s VND%s",
                            vndFormat.format(amount), extraWarning),
                    "Xác nhận thu tiền sân vãng lai", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (confirm != JOptionPane.YES_OPTION) return;

            CardModels.PayResult res = cardService.pay(amount, CardConstants.TX_PAY_BOOKING, "LOCAL-BOOKING");
            txtManualBookingAmount.setText("");
            syncCardStateToFirebase(false);
            firebaseService.recordCardTransaction(
                    currentMember.firebaseUid, currentMember.cardId,
                    "pay_booking", amount, res.earnedPoints,
                    "Thanh toán tiền sân vãng lai trực tiếp tại quầy", "", res.rsaSignatureBase64);
            refreshCardSummary();
            syncAdminRowFromCurrentCard();
            JOptionPane.showMessageDialog(this, String.format(
                    "Thu tiền sân vãng lai thành công!\nSố tiền: %s VND\nĐiểm cộng thêm: +%d điểm\nSố dư mới: %s VND",
                    vndFormat.format(amount), res.earnedPoints, vndFormat.format(res.newBalance)));
        } catch (NumberFormatException nfe) {
            showError("Số tiền không hợp lệ! Vui lòng chỉ nhập số nguyên (VD: 200000).");
        } catch (Exception ex) {
            showError(ex.getMessage());
        }
    }

    private void onRedeemReward() {
        CardModels.RewardItem reward = lstRewards.getSelectedValue();
        if (reward == null) {
            showError("Vui lòng chọn 1 phần quà để đổi!");
            return;
        }
        try {
            if (!ensureCardNotReportedLostOnCloud()) {
                return;
            }
            int confirm = JOptionPane.showConfirmDialog(this,
                    String.format("Xác nhận ĐỔI QUÀ?\n- Quà tặng: %s\n- Điểm trừ: %d điểm",
                            reward.name, reward.pointsCost),
                    "Xác nhận đổi quà", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (confirm != JOptionPane.YES_OPTION) return;

            int remaining = cardService.redeemReward(reward.pointsCost);
            syncCardStateToFirebase(false);
            firebaseService.recordCardTransaction(
                    currentMember.firebaseUid, currentMember.cardId,
                    "redeem_reward", 0, -reward.pointsCost,
                    "Đổi quà: " + reward.name, "",
                    cardService.getLastVerifiedSignatureBase64());
            refreshCardSummary();
            syncAdminRowFromCurrentCard();
            JOptionPane.showMessageDialog(this, String.format(
                    "Đổi quà '%s' thành công!\nTrừ: %d điểm\nĐiểm còn lại: %d điểm",
                    reward.name, reward.pointsCost, remaining));
        } catch (Exception ex) {
            showError(ex.getMessage());
        }
    }

    private void onChangePin() {
        String oldPin = new String(txtPinVerify.getPassword());
        String newPin = new String(txtNewPin.getPassword());
        String confirmPin = new String(txtConfirmNewPin.getPassword());
        if (!newPin.equals(confirmPin)) {
            showError("Mã PIN mới và xác nhận mã PIN không khớp!");
            return;
        }
        try {
            cardService.changePin(oldPin, newPin);
            txtPinVerify.setText(newPin);
            txtNewPin.setText("");
            txtConfirmNewPin.setText("");
            updateCardAndPinBadges();
            refreshCardSummary();
            JOptionPane.showMessageDialog(this, "Đổi mã PIN thành công!", "Thành công",
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            updateCardAndPinBadges();
            refreshCardSummary();
            showError(ex.getMessage());
        }
    }

    private void onChangePuk() {
        String oldPuk = new String(txtOldPuk.getPassword());
        String newPuk = new String(txtNewPuk.getPassword());
        String confirmPuk = new String(txtConfirmNewPuk.getPassword());
        if (!newPuk.equals(confirmPuk)) {
            showError("Mã PUK mới và xác nhận mã PUK không khớp!");
            return;
        }
        try {
            cardService.changePuk(oldPuk, newPuk);
            txtOldPuk.setText(newPuk);
            txtPuk.setText(newPuk);
            txtNewPuk.setText("");
            txtConfirmNewPuk.setText("");
            refreshCardSummary();
            JOptionPane.showMessageDialog(this, "Đổi mã PUK thành công!", "Thành công",
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            refreshCardSummary();
            showError(ex.getMessage());
        }
    }

    private void onUnblockWithPuk() {
        try {
            cardService.unblockPinWithPuk(new String(txtPuk.getPassword()), new String(txtResetPin.getPassword()));
            txtPinVerify.setText("");
            updateCardAndPinBadges();
            refreshCardSummary();
            authenticateInsertedCardWithRsa();
            syncCardStateToFirebase(false);
            syncAdminRowFromCurrentCard();
            JOptionPane.showMessageDialog(this, "Mở khóa thẻ & đặt lại PIN thành công! Hãy xác thực lại bằng PIN mới.");
        } catch (Exception ex) {
            showError(ex.getMessage());
        }
    }

    private void onLockCard() {
        if (!cardService.isCardInserted()) {
            showError("Chưa cắm thẻ vào đầu đọc!");
            return;
        }
        int confirm = JOptionPane.showConfirmDialog(this,
                "Bạn có chắc muốn KHÓA KHẨN CẤP thẻ này?\nSau khi khóa, thẻ sẽ không thể giao dịch cho đến khi mở khóa bằng mã PUK.",
                "Xác nhận khóa thẻ khẩn cấp", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (confirm != JOptionPane.YES_OPTION) return;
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

    /**
     * Đồng bộ ngay số dư, điểm, hạng và trạng thái khóa của thẻ đang cắm vào bảng Tab Quản trị.
     */
    private void syncAdminRowFromCurrentCard() {
        if (!cardService.isCardInserted() || adminAllUsers.isEmpty()) return;
        try {
            String cid = cardService.getCardId();
            String uid = currentMember.firebaseUid;
            CardModels.CardSummary sum = cardService.getSummary();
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

    // =========================================================================
    // XỬ LÝ SỰ KIỆN TAB 6: QUẢN TRỊ ADMIN (CẤP THẺ HÀNG LOẠT, MỞ / KHÓA THẺ)
    // =========================================================================

    private void onAdminLoadUsers(boolean silent) {
        try {
            List<CardModels.AdminUserCardRow> loaded = firebaseService.fetchAllUsersForAdmin();
            adminAllUsers.clear();
            int maxSeq = 0;

            for (CardModels.AdminUserCardRow row : loaded) {
                if (row.hasCard()) {
                    Path eeprom = SmartCardService.getCardFilePath(ADMIN_CARDS_DIR, row.cardId);
                    row.hasLocalEeprom = Files.isRegularFile(eeprom);
                    if (!firebaseService.isConnected() && row.hasLocalEeprom) {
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

            if (spnBatchStartNum != null && maxSeq > 0) {
                spnBatchStartNum.setValue(maxSeq + 1);
            }
            applyAdminFilter();
            updateAdminKpis();

            if (!silent) {
                String mode = firebaseService.isConnected() ? "Cloud Firestore" : "Offline Demo";
                JOptionPane.showMessageDialog(this,
                        "Đã tải " + adminAllUsers.size() + " người dùng từ " + mode + ".",
                        "Quản trị Admin", JOptionPane.INFORMATION_MESSAGE);
            }
        } catch (Exception ex) {
            if (!silent) {
                showError("Lỗi tải danh sách người dùng: " + ex.getMessage());
            }
        }
    }

    private void applyAdminFilter() {
        if (adminTableModel == null) return;
        String q = txtAdminSearch == null ? "" : txtAdminSearch.getText().trim().toLowerCase(Locale.ROOT);
        int filterIdx = cboAdminFilter == null ? 0 : cboAdminFilter.getSelectedIndex();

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
                    vndFormat.format(row.balance),
                    String.valueOf(row.loyaltyPoints),
                    row.getTierDisplay()
            });
        }
        updateAdminKpis();
    }

    private void updateAdminKpis() {
        if (lblAdminTotalUsers == null) return;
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

    private void onAdminSelectByPredicate(java.util.function.Predicate<CardModels.AdminUserCardRow> predicate) {
        for (CardModels.AdminUserCardRow r : adminFilteredUsers) {
            r.selected = predicate.test(r);
        }
        applyAdminFilter();
    }

    private void onAdminAddQuickUser() {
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

        int ok = JOptionPane.showConfirmDialog(this, p, "Thêm người dùng mới vào danh sách cấp thẻ",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (ok != JOptionPane.OK_OPTION) return;

        String name = tfName.getText().trim();
        if (name.isEmpty()) {
            showError("Vui lòng nhập họ và tên người dùng!");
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

    private void onAdminBatchIssueCards() {
        List<CardModels.AdminUserCardRow> targets = getSelectedAdminRows();
        if (targets.isEmpty()) {
            showError("Hãy tích chọn ít nhất 1 người dùng trong bảng để cấp thẻ!");
            return;
        }

        String prefix = txtBatchPrefix.getText().trim();
        if (prefix.isEmpty()) {
            prefix = "FC-2026-";
        }
        int startNum = (Integer) spnBatchStartNum.getValue();
        String initPin = new String(txtBatchInitPin.getPassword()).trim();
        if (initPin.isEmpty()) {
            initPin = "123456";
        }
        if (initPin.length() < 4 || initPin.length() > CardConstants.PIN_MAX_SIZE) {
            showError("Mã PIN khởi tạo phải từ 4 đến " + CardConstants.PIN_MAX_SIZE + " ký tự!");
            return;
        }
        int initBalance;
        try {
            initBalance = Integer.parseInt(txtBatchInitBalance.getText().trim());
            if (initBalance < 0) {
                showError("Số dư nạp sẵn không được âm!");
                return;
            }
        } catch (NumberFormatException ex) {
            showError("Số dư nạp sẵn không hợp lệ!");
            return;
        }

        // Kiểm tra có user nào đã có thẻ không
        long alreadyHasCard = targets.stream().filter(CardModels.AdminUserCardRow::hasCard).count();
        String confirmMsg = "Cấp thẻ mới cho " + targets.size() + " người dùng?\n"
                + "- Định dạng mã thẻ: " + prefix + String.format("%04d", startNum) + " ...\n"
                + "- PIN mặc định: " + initPin + " | PUK mặc định: 888888\n"
                + "- Số dư ban đầu: " + vndFormat.format(initBalance) + " VND\n"
                + "- Bảo mật: Chủ thẻ BẮT BUỘC đổi mã PIN & PUK ở lần đăng nhập đầu tiên."
                + (alreadyHasCard > 0 ? "\n- Lưu ý: " + alreadyHasCard + " người dùng đã có thẻ sẽ được CẤP LẠI thẻ mới (khóa AES/RSA mới)." : "");
        int confirm = JOptionPane.showConfirmDialog(this, confirmMsg, "Xác nhận cấp thẻ hàng loạt",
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
                        Path cardFile = SmartCardService.getCardFilePath(ADMIN_CARDS_DIR, cardId);
                        CardModels.MemberInfo info = new CardModels.MemberInfo(
                                cardId, row.uid, row.displayName, row.phoneNumber,
                                (row.dateOfBirth == null || row.dateOfBirth.isEmpty()) ? "01/01/2000" : row.dateOfBirth,
                                "Thành viên Sân Bóng"
                        );
                        SmartCardService.IssuedCardResult res = SmartCardService.issueCardForUser(
                                info, finalPin, finalBalance, cardFile);

                        // Đồng bộ lên Firestore nếu đang Online
                        if (firebaseService.isConnected() && row.uid != null && !row.uid.startsWith("local_")) {
                            firebaseService.syncCardToUser(row.uid, cardId, res.summary, res.rsaPublicKeyBase64);
                            if (finalBalance > 0) {
                                firebaseService.recordCardTransaction(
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
                        appendApduLog("[ADMIN CẤP THẺ] " + row.displayName + " -> " + cardId
                                + " (File: " + cardFile.getFileName() + ")");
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
                msg.append("Thư mục lưu thẻ: ").append(ADMIN_CARDS_DIR.toAbsolutePath());
                if (!errors.isEmpty()) {
                    msg.append("\n\nLỗi (").append(errors.size()).append("):\n");
                    for (String err : errors) {
                        msg.append("- ").append(err).append("\n");
                    }
                }
                JOptionPane.showMessageDialog(MainFrame.this, msg.toString(),
                        "Kết quả cấp thẻ hàng loạt",
                        errors.isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
            }
        }.execute();
    }

    private void onAdminSetCardsLocked(boolean lock) {
        List<CardModels.AdminUserCardRow> selected = getSelectedAdminRows();
        List<CardModels.AdminUserCardRow> withCards = new ArrayList<>();
        for (CardModels.AdminUserCardRow r : selected) {
            if (r.hasCard()) {
                withCards.add(r);
            }
        }
        if (withCards.isEmpty()) {
            showError("Hãy chọn ít nhất 1 người dùng ĐÃ ĐƯỢC CẤP THẺ để " + (lock ? "khóa" : "mở khóa") + "!");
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
            int ok = JOptionPane.showConfirmDialog(this, dlg,
                    "Mở khóa " + withCards.size() + " thẻ (PUK hoặc Khóa Quản trị Slot 3)",
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
            if (ok != JOptionPane.OK_OPTION) return;
            useAdminSlotRecovery = chkAdminRecovery.isSelected();
            adminPuk = new String(pfPuk.getPassword());
            resetPin = new String(pfPin.getPassword());
            resetPuk = new String(pfNewPuk.getPassword());
        } else {
            int ok = JOptionPane.showConfirmDialog(this,
                    "Bạn có chắc muốn KHÓA " + withCards.size() + " thẻ thành viên đã chọn?\nCác thẻ bị khóa sẽ không thể giao dịch cho đến khi Admin mở khóa lại.",
                    "Xác nhận khóa thẻ", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
            if (ok != JOptionPane.YES_OPTION) return;
        }

        int success = 0;
        List<String> errors = new ArrayList<>();
        String activePosCardId = "";
        if (cardService.isCardInserted()) {
            try {
                activePosCardId = cardService.getCardId();
            } catch (Exception ignored) {
            }
        }

        for (CardModels.AdminUserCardRow row : withCards) {
            try {
                Path cardFile = SmartCardService.getCardFilePath(ADMIN_CARDS_DIR, row.cardId);
                boolean isCurrentPosCard = cardService.isCardInserted() && row.cardId.equals(activePosCardId);

                if (lock) {
                    if (isCurrentPosCard) {
                        cardService.lockCardEmergency();
                    } else {
                        SmartCardService.lockCardFileOnDisk(cardFile);
                    }
                    if (firebaseService.isConnected() && row.uid != null && !row.uid.startsWith("local_")) {
                        firebaseService.updateUserCardStatus(row.uid, "locked");
                    }
                    row.cardStatus = "locked";
                    appendApduLog("[ADMIN KHÓA THẺ] " + row.cardId + " (" + row.displayName + ")");
                } else {
                    if (useAdminSlotRecovery) {
                        if (isCurrentPosCard) {
                            cardService.adminRecoverInsertedCardPinPuk(resetPin, resetPuk);
                        } else {
                            SmartCardService.adminRecoverPinPukOnDisk(cardFile, resetPin, resetPuk);
                        }
                    } else if (isCurrentPosCard) {
                        cardService.unblockPinWithPuk(adminPuk, resetPin);
                    } else {
                        SmartCardService.unlockCardFileOnDisk(cardFile, adminPuk, resetPin);
                    }
                    if (firebaseService.isConnected() && row.uid != null && !row.uid.startsWith("local_")) {
                        firebaseService.updateUserCardStatus(row.uid, "active");
                    }
                    row.cardStatus = "active";
                    appendApduLog("[ADMIN MỞ KHÓA THẺ] " + row.cardId + " (" + row.displayName + ")");
                }
                row.selected = false;
                success++;
            } catch (Exception ex) {
                errors.add(row.cardId + " (" + row.displayName + "): " + ex.getMessage());
            }
        }

        updateCardAndPinBadges();
        refreshCardSummary();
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
        JOptionPane.showMessageDialog(this, msg.toString(), "Cập nhật trạng thái thẻ",
                errors.isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
    }

    private void onAdminTopUpSelectedUser() {
        if (!isAdminMode) {
            return;
        }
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
            showError("Hãy chọn hoặc tích chọn 1 thành viên trong bảng để nạp tiền vào thẻ!");
            return;
        }
        if (!target.hasCard()) {
            showError("Thành viên " + safeFieldValue(target.displayName, target.uid)
                    + " chưa được cấp thẻ!\nVui lòng cấp thẻ trước khi nạp tiền.");
            return;
        }
        JDialog dlg = createAdminMemberDetailDialog(target, "TOPUP");
        dlg.setVisible(true);
    }

    private void onAdminConfigurePaymentQr() {
        if (!isAdminMode) {
            return;
        }
        TopUpQrService.AdminPaymentConfig cfg = TopUpQrService.loadConfig(
                firebaseService.fetchAdminBankInfoFromCloud());

        JDialog dlg = new JDialog(this, "Cấu hình mã QR nhận tiền của Admin (VietQR / PayOS)", true);
        dlg.setSize(580, 470);
        dlg.setMinimumSize(new Dimension(540, 440));
        dlg.setLocationRelativeTo(this);
        dlg.getContentPane().setBackground(UiTheme.BG_CANVAS);

        JPanel outer = new JPanel(new MigLayout("fill, insets 14", "[grow, fill]", "[grow, fill]"));
        outer.setBackground(UiTheme.BG_CANVAS);

        JPanel form = new JPanel(new MigLayout("wrap 2, fillx, insets 4 0 0 0, gap 10 10", "[155!, right][grow, fill]"));
        form.setOpaque(false);

        JComboBox<String> cboBank = new JComboBox<>();
        cboBank.setFont(UiTheme.uiFont(Font.PLAIN, 13));
        int selectedIdx = 0;
        int idx = 0;
        for (Map.Entry<String, String> entry : TopUpQrService.SUPPORTED_BANKS.entrySet()) {
            cboBank.addItem(entry.getKey() + " — " + entry.getValue());
            if (entry.getKey().equalsIgnoreCase(cfg.bankId)) {
                selectedIdx = idx;
            }
            idx++;
        }
        cboBank.setSelectedIndex(selectedIdx);

        JTextField tfAccNo = UiTheme.textField(cfg.accountNumber, "VD: 0912345678");
        JTextField tfAccName = UiTheme.textField(cfg.accountName, "VD: NGUYEN VAN ADMIN");

        JLabel lblPayOsHeader = new JLabel("Khóa PayOS Live (Bắt buộc cho nạp tiền QR đối soát ngân hàng tự động)");
        lblPayOsHeader.setFont(UiTheme.uiFont(Font.BOLD, 12));
        lblPayOsHeader.setForeground(UiTheme.BRAND_NAVY);

        JTextField tfClientId = UiTheme.textField(cfg.payosClientId, "PAYOS_CLIENT_ID từ my.payos.vn");
        JPasswordField pfApiKey = UiTheme.passwordField(cfg.payosApiKey, "PAYOS_API_KEY từ my.payos.vn");
        JPasswordField pfChecksum = UiTheme.passwordField(cfg.payosChecksumKey, "PAYOS_CHECKSUM_KEY từ my.payos.vn");

        JLabel lblHint = new JLabel("Khóa PayOS được đọc & lưu trực tiếp tại file .env (không đẩy lên Firestore); STK đồng bộ Firestore.");
        lblHint.setFont(UiTheme.uiFont(Font.PLAIN, 11));
        lblHint.setForeground(UiTheme.TEXT_MUTED);

        form.add(UiTheme.formLabel("Ngân hàng Admin:"));
        form.add(cboBank, "h 34!");
        form.add(UiTheme.formLabel("Số tài khoản:"));
        form.add(tfAccNo, "h 34!");
        form.add(UiTheme.formLabel("Tên chủ tài khoản:"));
        form.add(tfAccName, "h 34!");

        form.add(new JSeparator(), "span 2, growx, gaptop 6, gapbottom 4");
        form.add(lblPayOsHeader, "span 2, growx");

        form.add(UiTheme.formLabel("PayOS Client ID:"));
        form.add(tfClientId, "h 34!");
        form.add(UiTheme.formLabel("PayOS API Key:"));
        form.add(pfApiKey, "h 34!");
        form.add(UiTheme.formLabel("PayOS Checksum Key:"));
        form.add(pfChecksum, "h 34!");
        form.add(lblHint, "span 2, growx, gaptop 4");

        JButton btnSave = UiTheme.primaryButton("Lưu cấu hình QR", UiTheme.IconType.SAVE);
        JButton btnClose = UiTheme.secondaryButton("Đóng", null);

        btnSave.addActionListener(e -> {
            String accNo = tfAccNo.getText().trim();
            String accName = tfAccName.getText().trim();
            if (accNo.isEmpty() || accName.isEmpty()) {
                JOptionPane.showMessageDialog(dlg, "Vui lòng nhập đầy đủ Số tài khoản và Tên chủ tài khoản Admin!",
                        "Thông báo", JOptionPane.ERROR_MESSAGE);
                return;
            }
            String bankSelection = String.valueOf(cboBank.getSelectedItem());
            String[] parts = bankSelection.split("—", 2);
            String bankId = parts[0].trim();
            String bankName = parts.length > 1 ? parts[1].trim() : TopUpQrService.SUPPORTED_BANKS.getOrDefault(bankId, "MB Bank");

            TopUpQrService.AdminPaymentConfig next = new TopUpQrService.AdminPaymentConfig();
            next.bankId = bankId;
            next.bankName = bankName;
            next.accountNumber = accNo;
            next.accountName = accName;
            next.payosClientId = tfClientId.getText().trim();
            next.payosApiKey = new String(pfApiKey.getPassword()).trim();
            next.payosChecksumKey = new String(pfChecksum.getPassword()).trim();

            try {
                TopUpQrService.saveLocalConfig(next);
                if (firebaseService.isConnected()) {
                    firebaseService.saveAdminBankInfoToCloud(bankId, bankName, accNo, accName);
                }
                dlg.dispose();
                JOptionPane.showMessageDialog(this,
                        "Đã lưu cấu hình mã QR & PayOS thành công!\n- Ngân hàng: "
                                + bankName + " (" + bankId + ")\n- Số TK: " + accNo
                                + "\n- Chế độ: " + (next.hasPayOsCredentials() ? "PayOS Live (Tự động)" : "VietQR Admin")
                                + "\n- File môi trường (.env): " + EnvConfig.getActiveEnvFilePath().toAbsolutePath(),
                        "Lưu thành công", JOptionPane.INFORMATION_MESSAGE);
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(dlg, "Không thể lưu cấu hình: " + ex.getMessage(),
                        "Thông báo", JOptionPane.ERROR_MESSAGE);
            }
        });
        btnClose.addActionListener(e -> dlg.dispose());

        form.add(btnSave, "span 2, split 2, alignx right, gaptop 10, gapright 8, h 36!");
        form.add(btnClose, "h 36!");

        UiTheme.RoundedPanel card = UiTheme.createSectionCard(
                "Tài khoản ngân hàng & PayOS của Admin",
                "Mã QR này sẽ hiển thị khi thành viên nạp tiền ở tab Nạp & Dịch vụ",
                UiTheme.IconType.WALLET, form);
        outer.add(card, "grow");
        dlg.setContentPane(outer);
        dlg.setVisible(true);
    }

    private void openAdminMemberDetailDialog(CardModels.AdminUserCardRow row) {
        if (!isAdminMode || row == null) {
            return;
        }
        JDialog dlg = createAdminMemberDetailDialog(row, "VIEW");
        dlg.setVisible(true);
    }

    private JDialog createAdminMemberDetailDialog(CardModels.AdminUserCardRow row) {
        return createAdminMemberDetailDialog(row, "VIEW");
    }

    private Path resolveLocalCardFile(String cardId) {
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

    private boolean isCardCurrentlyInserted(String cardId) {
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

    private JDialog createAdminMemberDetailDialog(CardModels.AdminUserCardRow row, String initialCard) {
        JDialog dlg = new JDialog(this, "Hồ sơ thành viên — " + safeFieldValue(row.displayName, row.uid), true);
        dlg.setSize(820, 610);
        dlg.setMinimumSize(new Dimension(740, 540));
        dlg.setLocationRelativeTo(this);
        dlg.getContentPane().setBackground(UiTheme.BG_CANVAS);

        Path cardFile = row.hasCard() ? resolveLocalCardFile(row.cardId) : null;
        boolean hasLocalCard = (cardFile != null && Files.isRegularFile(cardFile)) || isCardCurrentlyInserted(row.cardId);

        // Trạng thái hồ sơ đang xem / sửa bên trong hộp thoại
        final CardModels.MemberInfo[] loadedInfo = new CardModels.MemberInfo[1];
        final byte[][] currentAvatar = new byte[1][];
        final byte[][] pendingAvatar = new byte[1][];
        final boolean[] avatarModified = new boolean[] { false };

        Runnable loadFromSources = () -> {
            CardModels.MemberInfo base = new CardModels.MemberInfo(
                    safeFieldValue(row.cardId, ""),
                    safeFieldValue(row.uid, ""),
                    safeFieldValue(row.displayName, ""),
                    safeFieldValue(row.phoneNumber, ""),
                    safeFieldValue(row.dateOfBirth, ""),
                    safeFieldValue(row.teamName, "")
            );
            byte[] av = null;
            if (hasLocalCard) {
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
        JLabel lblDlgTopUpCardId = new JLabel(safeFieldValue(row.cardId, "Chưa cấp thẻ"), SwingConstants.CENTER);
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
            JButton chip = UiTheme.quickChipButton("+" + vndFormat.format(amt));
            chip.addActionListener(e -> tfAdminTopUpAmount.setText(String.valueOf(amt)));
            String cc = (i == 0) ? "span 2, split 4, growx, h 30!" : "growx, h 30!";
            topUpForm.add(chip, cc);
        }

        topUpForm.add(UiTheme.formLabel("Ghi chú giao dịch:"));
        topUpForm.add(tfAdminTopUpNote, "h 36!");

        JLabel lblTopUpSecurityNote = new JLabel(
                !hasLocalCard
                        ? "Lưu ý: Chưa tìm thấy file thẻ cục bộ cho mã thẻ này — hãy cấp thẻ hoặc đưa thẻ vào đầu đọc POS trước."
                        : (("locked".equalsIgnoreCase(row.cardStatus) || "lost".equalsIgnoreCase(row.cardStatus))
                                ? "Lưu ý: Thẻ đang bị khóa hoặc báo mất — cần mở khóa thẻ trước khi cộng tiền."
                                : "Xác thực bảo mật: Hệ thống tự động ký số RSA-1024 và xác minh Khóa Quản trị (Slot 3) trực tiếp trên chip thẻ."));
        lblTopUpSecurityNote.setFont(UiTheme.uiFont(hasLocalCard ? Font.PLAIN : Font.BOLD, 11));
        lblTopUpSecurityNote.setForeground(hasLocalCard && !"locked".equalsIgnoreCase(row.cardStatus) && !"lost".equalsIgnoreCase(row.cardStatus)
                ? UiTheme.TEXT_MUTED : UiTheme.AMBER_TEXT);
        topUpForm.add(lblTopUpSecurityNote, "span 2, growx, gaptop 2");

        // Hàm đồng bộ dữ liệu vào bảng VIEW, form EDIT và màn TOPUP
        Runnable syncDialogViews = () -> {
            CardModels.MemberInfo m = loadedInfo[0];
            dlg.setTitle("Hồ sơ thành viên — " + safeFieldValue(m.fullName, row.uid));

            dlgTableModel.setRowCount(0);
            dlgTableModel.addRow(new Object[] { "Mã thẻ thành viên", safeFieldValue(m.cardId, "Chưa cấp thẻ") });
            dlgTableModel.addRow(new Object[] { "Mã tài khoản", safeFieldValue(m.firebaseUid, "---") });
            dlgTableModel.addRow(new Object[] { "Họ và tên", safeFieldValue(m.fullName, "---") });
            dlgTableModel.addRow(new Object[] { "Email", safeFieldValue(row.email, "---") });
            dlgTableModel.addRow(new Object[] { "Số điện thoại", safeFieldValue(m.phoneNumber, "---") });
            dlgTableModel.addRow(new Object[] { "Ngày sinh", safeFieldValue(m.dateOfBirth, "---") });
            dlgTableModel.addRow(new Object[] { "Đội bóng", safeFieldValue(m.teamName, "---") });
            dlgTableModel.addRow(new Object[] { "Trạng thái thẻ", row.getStatusLabel() });
            dlgTableModel.addRow(new Object[] { "Hạng thành viên", "Hạng " + row.getTierDisplay() });
            dlgTableModel.addRow(new Object[] { "Số dư ví thẻ", vndFormat.format(row.balance) + " VND" });
            dlgTableModel.addRow(new Object[] { "Điểm tích lũy", row.loyaltyPoints + " điểm" });

            lblTopUpMemberName.setText(safeFieldValue(m.fullName, row.uid));
            lblDlgTopUpCardId.setText(safeFieldValue(m.cardId, "Chưa cấp thẻ"));
            lblTopUpStatus.setText(row.getStatusLabel());
            if ("active".equalsIgnoreCase(row.cardStatus)) {
                lblTopUpStatus.setForeground(UiTheme.EMERALD_TEXT);
            } else if ("locked".equalsIgnoreCase(row.cardStatus) || "lost".equalsIgnoreCase(row.cardStatus)) {
                lblTopUpStatus.setForeground(UiTheme.RED_TEXT);
            } else {
                lblTopUpStatus.setForeground(UiTheme.AMBER_TEXT);
            }
            lblTopUpCurrentBalance.setText(vndFormat.format(row.balance) + " VND");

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

            tfCardId.setText(safeFieldValue(m.cardId, ""));
            tfUid.setText(safeFieldValue(m.firebaseUid, ""));
            tfEmail.setText(safeFieldValue(row.email, ""));
            tfFullName.setText(safeFieldValue(m.fullName, ""));
            tfPhone.setText(safeFieldValue(m.phoneNumber, ""));
            tfDob.setText(safeFieldValue(m.dateOfBirth, ""));
            tfTeam.setText(safeFieldValue(m.teamName, ""));
        };
        syncDialogViews.run();

        // Nút thao tác ở màn VIEW
        JButton btnDlgReload = UiTheme.secondaryButton("Đọc lại từ thẻ", UiTheme.IconType.DOWNLOAD);
        btnDlgReload.setEnabled(hasLocalCard);
        btnDlgReload.addActionListener(e -> {
            loadFromSources.run();
            syncDialogViews.run();
            applyAdminFilter();
            JOptionPane.showMessageDialog(dlg, "Đã đọc lại thông tin mới nhất từ thẻ thành công!",
                    "Thông báo", JOptionPane.INFORMATION_MESSAGE);
        });

        JButton btnDlgTopUp = UiTheme.primaryButton("Nạp tiền vào thẻ", UiTheme.IconType.WALLET);
        btnDlgTopUp.setEnabled(hasLocalCard && !"locked".equalsIgnoreCase(row.cardStatus) && !"lost".equalsIgnoreCase(row.cardStatus));
        if (!hasLocalCard) {
            btnDlgTopUp.setToolTipText("Thành viên chưa có file thẻ cục bộ — vui lòng cấp thẻ trước");
        } else if ("locked".equalsIgnoreCase(row.cardStatus) || "lost".equalsIgnoreCase(row.cardStatus)) {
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
        btnConfirmAdminTopUp.setEnabled(hasLocalCard && !"locked".equalsIgnoreCase(row.cardStatus) && !"lost".equalsIgnoreCase(row.cardStatus));
        btnConfirmAdminTopUp.addActionListener(e -> {
            try {
                if (!hasLocalCard) {
                    throw new SmartCardService.CardException("Không tìm thấy file thẻ cục bộ để cộng tiền!", 0x6A82);
                }
                if ("locked".equalsIgnoreCase(row.cardStatus) || "lost".equalsIgnoreCase(row.cardStatus)) {
                    throw new SmartCardService.CardException("Thẻ đang bị khóa hoặc báo mất! Hãy mở khóa trước khi nạp tiền.",
                            CardConstants.SW_CARD_LOCKED & 0xFFFF);
                }
                int amount = parseVndAmount(tfAdminTopUpAmount.getText());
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
                                safeFieldValue(loadedInfo[0].fullName, row.uid),
                                safeFieldValue(row.cardId, ""),
                                vndFormat.format(row.balance),
                                vndFormat.format(amount),
                                vndFormat.format(expectedNewBalance),
                                note),
                        "Xác nhận Admin nạp tiền", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
                if (confirm != JOptionPane.YES_OPTION) {
                    return;
                }

                boolean isCurrentPosCard = false;
                if (cardService.isCardInserted()) {
                    try {
                        String activeId = cardService.getCardId();
                        isCurrentPosCard = activeId != null && activeId.equalsIgnoreCase(row.cardId);
                    } catch (Exception ignored) {
                    }
                }

                SmartCardService.AdminTopUpResult topUpRes;
                if (isCurrentPosCard) {
                    topUpRes = cardService.adminTopUpInsertedCard(amount);
                    if (cardService.isPinVerifiedSession()) {
                        refreshCardSummary();
                    }
                } else {
                    topUpRes = SmartCardService.adminTopUpOnDisk(cardFile, amount);
                }

                if (topUpRes != null && topUpRes.summary != null) {
                    row.balance = topUpRes.summary.balance;
                    row.loyaltyPoints = topUpRes.summary.loyaltyPoints;
                    row.totalSpent = topUpRes.summary.totalSpent;
                    row.memberTier = topUpRes.summary.getTierKey();

                    if (firebaseService.isConnected()) {
                        firebaseService.syncCardToUser(row.uid, row.cardId, topUpRes.summary, null);
                        firebaseService.recordCardTransaction(
                                row.uid, row.cardId, "topup", amount, 0, note, "", topUpRes.rsaSignatureBase64);
                    }
                }

                tfAdminTopUpAmount.setText("");
                applyAdminFilter();
                syncDialogViews.run();
                dlgCards.show(root, "VIEW");

                JOptionPane.showMessageDialog(dlg, String.format(
                        "ADMIN NẠP TIỀN THÀNH CÔNG!\n- Thành viên: %s (%s)\n- Đã cộng: +%s VND\n- Số dư mới trên thẻ: %s VND\n- Đã ký số RSA-1024 & lưu đồng bộ hệ thống.",
                        safeFieldValue(loadedInfo[0].fullName, row.uid),
                        safeFieldValue(row.cardId, ""),
                        vndFormat.format(amount),
                        vndFormat.format(row.balance)),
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
                    boolean isCurrentPosCard = false;
                    if (cardService.isCardInserted()) {
                        try {
                            String activeId = cardService.getCardId();
                            isCurrentPosCard = activeId != null && activeId.equalsIgnoreCase(row.cardId);
                        } catch (Exception ignored) {
                        }
                    }
                    if (isCurrentPosCard) {
                        cardService.adminUpdateInsertedCardProfile(updated, pendingAvatar[0], avatarModified[0]);
                        currentMember = updated;
                        if (cardService.isPinVerifiedSession()) {
                            syncEditFieldsFromCurrentMember();
                            lblVisualCardId.setText("ID: " + updated.cardId);
                            lblVisualHolder.setText(updated.fullName);
                            lblVisualHolder.setForeground(Color.WHITE);
                            if (avatarModified[0]) {
                                applyLoadedAvatarToViews(pendingAvatar[0]);
                            }
                            refreshCardSummary();
                            refreshMemberInfoTable();
                        }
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

                if (firebaseService.isConnected()) {
                    firebaseService.updateUserProfile(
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

                applyAdminFilter();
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

    private void onAdminLoadSelectedCardToPos() {
        List<CardModels.AdminUserCardRow> selected = getSelectedAdminRows();
        if (selected.isEmpty() || !selected.get(0).hasCard()) {
            showError("Hãy chọn 1 người dùng ĐÃ CÓ THẺ để đưa vào đầu đọc POS!");
            return;
        }
        CardModels.AdminUserCardRow row = selected.get(0);
        Path cardFile = SmartCardService.getCardFilePath(ADMIN_CARDS_DIR, row.cardId);
        if (!Files.isRegularFile(cardFile)) {
            showError("Không tìm thấy file EEPROM cục bộ cho thẻ " + row.cardId + " tại:\n"
                    + cardFile.toAbsolutePath() + "\nHãy cấp thẻ từ Admin trước.");
            return;
        }
        cardService.switchCardFile(cardFile);
        resetVisualCardDisplay();
        txtPinVerify.setText("");
        updateCardAndPinBadges();
        refreshCardSummary();
        refreshPublicCardId();
        if (!authenticateInsertedCardWithRsa()) {
            return;
        }
        try {
            if (cardService.getSummary().locked) {
                showError("Thẻ " + row.cardId + " hiện ĐANG BỊ KHÓA!\nVui lòng mở khóa trước khi sử dụng.");
            } else {
                onQuickVerifyPin("Xác thực PIN — Thẻ " + row.cardId);
            }
        } catch (Exception ignored) {
        }
    }

    private void onToggleAdminMode() {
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
            @Override public void ancestorRemoved(AncestorEvent e) {}
            @Override public void ancestorMoved(AncestorEvent e) {}
        });
        dlg.add(UiTheme.formLabel("Mật khẩu Quản trị viên:"));
        dlg.add(pf, "h 34!");

        int ok = JOptionPane.showConfirmDialog(this, dlg, "Đăng nhập chế độ Quản trị Admin",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (ok != JOptionPane.OK_OPTION) return;

        String entered = new String(pf.getPassword());
        if (!EnvConfig.verifyAdminPasscode(entered)) {
            showError("Mật khẩu Quản trị viên không chính xác!");
            return;
        }
        setAdminMode(true);
    }

    private void setAdminMode(boolean enableAdmin) {
        this.isAdminMode = enableAdmin;
        int adminIdx = mainTabs.indexOfComponent(adminTabPanel);
        if (memberSearchCard != null) {
            memberSearchCard.setVisible(enableAdmin);
        }
        if (txtCardId != null) {
            txtCardId.setEditable(enableAdmin);
            txtCardId.setBackground(enableAdmin ? Color.WHITE : UiTheme.BG_SUBTLE);
        }
        if (enableAdmin) {
            if (adminIdx < 0) {
                mainTabs.addTab("Quản trị",
                        new UiTheme.VectorIcon(UiTheme.IconType.USERS, 14, UiTheme.BRAND_NAVY),
                        adminTabPanel);
            }
            mainTabs.setSelectedComponent(adminTabPanel);
            if (changePukCard != null) changePukCard.setVisible(true);
            btnAdminAuth.setText("Thoát Admin");
            btnAdminAuth.setIcon(new UiTheme.VectorIcon(UiTheme.IconType.SHIELD, 15, Color.WHITE));
            btnAdminAuth.putClientProperty("FlatLaf.style",
                    "background:#D97706; hoverBackground:#B45309; pressedBackground:#92400E;"
                            + "foreground:#FFFFFF; borderWidth:0; focusWidth:2; arc:8; margin:6,14,6,14");
            onAdminLoadUsers(true);
        } else {
            if (adminIdx >= 0) {
                mainTabs.removeTabAt(adminIdx);
            }
            if (txtSearchFirebaseUser != null) txtSearchFirebaseUser.setText("");
            if (!cardService.isPinVerifiedSession()) {
                syncEditFieldsFromCurrentMember();
                showMemberCardState(MEMBER_STATE_LOCKED);
            }
            btnAdminAuth.setText("Đăng nhập Admin");
            btnAdminAuth.setIcon(new UiTheme.VectorIcon(UiTheme.IconType.SHIELD, 15, UiTheme.TEXT_SECONDARY));
            btnAdminAuth.putClientProperty("FlatLaf.style",
                    "background:#FFFFFF; hoverBackground:#F1F5F9; pressedBackground:#E2E8F0;"
                            + "foreground:#0F172A; borderColor:#CBD5E1; hoverBorderColor:#94A3B8;"
                            + "borderWidth:1; arc:8; margin:6,12,6,12");
        }
        revalidate();
        repaint();
    }

    private void onAdminReplaceLostCard() {
        List<CardModels.AdminUserCardRow> selected = getSelectedAdminRows();
        if (selected.size() != 1 || !selected.get(0).hasCard()) {
            showError("Hãy chọn đúng 1 người dùng ĐÃ CÓ THẺ để cấp lại thẻ mới (giữ nguyên số dư & điểm)!");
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
            showError("Mã PIN khởi tạo phải có từ 4 đến " + CardConstants.PIN_MAX_SIZE + " ký tự!");
            return;
        }

        // Đọc số dư/điểm mới nhất nếu có file EEPROM cũ
        Path oldFile = SmartCardService.getCardFilePath(ADMIN_CARDS_DIR, oldCardId);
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

        int confirm = JOptionPane.showConfirmDialog(this,
                String.format(
                        "Xác nhận CẤP LẠI THẺ MỚI cho khách hàng?\n"
                                + "- Chủ thẻ: %s\n"
                                + "- Khóa vĩnh viễn thẻ cũ: %s\n"
                                + "- Mã thẻ mới: %s (PIN mặc định: %s | PUK mặc định: 888888)\n"
                                + "- Bảo mật: Chủ thẻ bắt buộc đổi PIN & PUK ở lần đăng nhập đầu tiên\n"
                                + "- Chuyển nguyên vẹn: Số dư %s VND | %d điểm | Hạng %s",
                        row.displayName, oldCardId, newCardId, initPin,
                        vndFormat.format(curBal), curPts, row.getTierDisplay()),
                "Xác nhận cấp lại thẻ bị mất", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
        if (confirm != JOptionPane.YES_OPTION) return;

        try {
            // Nếu thẻ cũ đang cắm trên đầu đọc POS -> khóa & rút ra ngay
            if (cardService.isCardInserted()) {
                try {
                    if (oldCardId.equalsIgnoreCase(cardService.getCardId())) {
                        cardService.lockCardEmergency();
                        onEjectCard();
                    }
                } catch (Exception ignored) {
                }
            }

            Path newFile = SmartCardService.getCardFilePath(ADMIN_CARDS_DIR, newCardId);
            CardModels.MemberInfo newInfo = new CardModels.MemberInfo(
                    newCardId, row.uid, row.displayName, row.phoneNumber,
                    (row.dateOfBirth == null || row.dateOfBirth.isEmpty()) ? "01/01/2000" : row.dateOfBirth,
                    "Thành viên Sân Bóng"
            );

            SmartCardService.IssuedCardResult res = SmartCardService.replaceLostCardForUser(
                    oldFile, newInfo, initPin, curBal, curPts, curSpent, newFile);

            if (firebaseService.isConnected() && row.uid != null && !row.uid.startsWith("local_")) {
                firebaseService.syncCardToUser(row.uid, newCardId, res.summary, res.rsaPublicKeyBase64);
                firebaseService.recordCardTransaction(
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

            JOptionPane.showMessageDialog(this,
                    String.format(
                            "CẤP LẠI THẺ THÀNH CÔNG!\n- Thẻ cũ %s đã bị khóa vĩnh viễn\n- Thẻ mới: %s (PIN: %s)\n- Số dư đã chuyển: %s VND | Điểm: %d điểm",
                            oldCardId, newCardId, initPin, vndFormat.format(res.summary.balance), res.summary.loyaltyPoints),
                    "Cấp lại thẻ thành công", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            showError("Lỗi cấp lại thẻ: " + ex.getMessage());
        }
    }

    private void onAdminExportCsv() {
        List<CardModels.AdminUserCardRow> rowsToExport = adminFilteredUsers.isEmpty() ? adminAllUsers : adminFilteredUsers;
        if (rowsToExport.isEmpty()) {
            showError("Không có dữ liệu người dùng để xuất!");
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Lưu danh sách thẻ thành viên (CSV)");
        chooser.setSelectedFile(new File("danh_sach_the_thanh_vien.csv"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File target = chooser.getSelectedFile();
        if (!target.getName().toLowerCase(Locale.ROOT).endsWith(".csv")) {
            target = new File(target.getParentFile(), target.getName() + ".csv");
        }
        try (BufferedWriter bw = Files.newBufferedWriter(target.toPath(), StandardCharsets.UTF_8)) {
            // Ghi UTF-8 BOM để Microsoft Excel mở tiếng Việt có dấu không bị lỗi font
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
            JOptionPane.showMessageDialog(this,
                    "Đã xuất " + rowsToExport.size() + " dòng dữ liệu ra file:\n" + target.getAbsolutePath(),
                    "Xuất CSV thành công", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            showError("Lỗi xuất file CSV: " + ex.getMessage());
        }
    }

    private static String csvEscape(String val) {
        if (val == null) return "";
        String s = val.replace("\"", "\"\"");
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            return "\"" + s + "\"";
        }
        return s;
    }

    private void setAdminControlsEnabled(boolean enabled) {
        if (btnBatchIssue != null) btnBatchIssue.setEnabled(enabled);
        if (btnAdminTopUpSelected != null) btnAdminTopUpSelected.setEnabled(enabled);
        if (btnAdminLockSelected != null) btnAdminLockSelected.setEnabled(enabled);
        if (btnAdminUnlockSelected != null) btnAdminUnlockSelected.setEnabled(enabled);
        if (btnAdminReplaceCard != null) btnAdminReplaceCard.setEnabled(enabled);
        if (btnAdminQrConfig != null) btnAdminQrConfig.setEnabled(enabled);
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

    private void refreshCardSummary() {
        if (!cardService.isCardInserted())
            return;
        try {
            CardModels.CardSummary s = cardService.getSummary();
            lblVisualTries.setText("Số lần thử PIN: " + s.pinTriesRemaining + " | PUK: " + s.pukTriesRemaining
                    + (s.locked ? " (ĐÃ KHÓA)" : ""));

            if (s.locked) {
                lblPinStatus.updateState("Thẻ đã khóa", UiTheme.RED_BG, UiTheme.RED, UiTheme.RED_TEXT);
            }

            // Chưa nhập PIN -> ẩn toàn bộ thông tin tài chính, hạng, lịch sử và hồ sơ chủ thẻ
            if (!cardService.isPinVerifiedSession()) {
                lblVisualCardId.setText("ID: ••••••••");
                lblVisualHolder.setText(s.locked ? "Thẻ đã bị khóa" : "Vui lòng nhập PIN");
                lblVisualHolder.setForeground(s.locked ? new Color(0xFCA5A5) : new Color(0xFDE68A));
                lblVisualTier.setText("Hạng: •••");
                lblVisualBalance.setText("•••••• VND");
                lblVisualPoints.setText("Điểm tích lũy: •••");
                lblVisualSpent.setText("Tổng chi tiêu: •••");
                if (prgTierProgress != null) {
                    prgTierProgress.setValue(0);
                    prgTierProgress.setString("•••");
                }
                if (lblTierNextHint != null) {
                    lblTierNextHint.setText(s.locked
                            ? "Thẻ đang bị khóa — Vui lòng dùng mã PUK để mở khóa"
                            : "Nhập mã PIN để xem thông tin chi tiết của thẻ");
                }
                txTableModel.setRowCount(0);
                bookingTableModel.setRowCount(0);
                loadedBookings.clear();
                memberTableLoaded = false;
                if (cardAvatarView != null) cardAvatarView.clearAvatar();
                if (viewAvatarView != null) viewAvatarView.clearAvatar();
                if (lblViewAvatarInfo != null) lblViewAvatarInfo.setText("Chưa đọc từ thẻ");
                if (memberInfoTableModel != null) memberInfoTableModel.setRowCount(0);
                updateViewTableStatus();
                updateLockedStatePrompt();
                showMemberCardState(MEMBER_STATE_LOCKED);
                return;
            }

            lblVisualBalance.setText(vndFormat.format(s.balance) + " VND");
            lblVisualPoints.setText("Điểm tích lũy: " + s.loyaltyPoints + " điểm");
            lblVisualSpent.setText("Tổng chi tiêu: " + vndFormat.format(s.totalSpent) + " VND");
            lblVisualTier.setText("Hạng " + s.getTierName());
            updateTierProgress(s.totalSpent);
            refreshMemberInfoTable();

            List<CardModels.CardTxRecord> history = cardService.getOnCardTxHistory();
            txTableModel.setRowCount(0);
            for (CardModels.CardTxRecord r : history) {
                txTableModel.addRow(new Object[] {
                        r.getTypeLabel(),
                        r.amount > 0 ? vndFormat.format(r.amount) : "-",
                        r.pointsDelta > 0 ? ("+" + r.pointsDelta)
                                : (r.pointsDelta < 0 ? String.valueOf(r.pointsDelta) : "0"),
                        r.getFormattedTime()
                });
            }
        } catch (Exception ignored) {
        }
    }

    private void updateTierProgress(int totalSpent) {
        if (prgTierProgress == null || lblTierNextHint == null) return;
        int pct;
        String hint;
        if (totalSpent >= 10_000_000) {
            pct = 100;
            hint = "Đã đạt hạng cao nhất: VIP (x2.0 điểm)";
        } else if (totalSpent >= 5_000_000) {
            pct = (int) Math.min(100, Math.round(((totalSpent - 5_000_000) * 100.0) / 5_000_000));
            hint = "Còn " + vndFormat.format(10_000_000 - totalSpent) + " VND để lên hạng VIP (x2.0 điểm)";
        } else if (totalSpent >= 2_000_000) {
            pct = (int) Math.min(100, Math.round(((totalSpent - 2_000_000) * 100.0) / 3_000_000));
            hint = "Còn " + vndFormat.format(5_000_000 - totalSpent) + " VND để lên hạng Vàng (x1.5 điểm)";
        } else {
            pct = (int) Math.min(100, Math.round((totalSpent * 100.0) / 2_000_000));
            hint = "Còn " + vndFormat.format(2_000_000 - totalSpent) + " VND để lên hạng Bạc (x1.2 điểm)";
        }
        prgTierProgress.setValue(pct);
        prgTierProgress.setString(pct + "%");
        lblTierNextHint.setText(hint);
    }

    private void syncCardStateToFirebase(boolean includePubKey) {
        if (!firebaseService.isConnected())
            return;
        String uid = currentMember.firebaseUid;
        if (uid == null || uid.isEmpty()) {
            uid = txtFirebaseUid.getText().trim();
        }
        if (uid.isEmpty())
            return;
        try {
            CardModels.CardSummary summary = cardService.getSummary();
            String pub = includePubKey ? cardService.getCardRsaPublicKeyBase64() : null;
            firebaseService.syncCardToUser(uid, txtCardId.getText().trim(), summary, pub);
        } catch (Exception ignored) {
        }
    }

    private void reloadServicesAndRewards() {
        cboServices.removeAllItems();
        for (CardModels.ServiceItem s : firebaseService.fetchServices()) {
            cboServices.addItem(s);
        }
        rewardListModel.clear();
        for (CardModels.RewardItem r : firebaseService.fetchRewards()) {
            rewardListModel.addElement(r);
        }
    }

    private void updateCardAndPinBadges() {
        if (cardService.isCardInserted()) {
            lblCardStatus.updateState("Đã cắm thẻ", UiTheme.EMERALD_BG, UiTheme.EMERALD, UiTheme.EMERALD_TEXT);
        } else {
            lblCardStatus.updateState("Chưa cắm thẻ", UiTheme.SLATE_BADGE_BG, UiTheme.SLATE_BADGE_DOT, UiTheme.TEXT_SECONDARY);
        }

        if (cardService.isPinVerifiedSession()) {
            lblPinStatus.updateState("Đã xác thực", UiTheme.EMERALD_BG, UiTheme.EMERALD, UiTheme.EMERALD_TEXT);
        } else {
            lblPinStatus.updateState("Chưa nhập PIN", UiTheme.RED_BG, UiTheme.RED, UiTheme.RED_TEXT);
        }
        updateLockedStatePrompt();
    }

    private void updateFirebaseBadge() {
        if (firebaseService.isConnected()) {
            lblFirebaseStatus.updateState("Trực tuyến", UiTheme.EMERALD_BG, UiTheme.EMERALD, UiTheme.EMERALD_TEXT);
        } else {
            lblFirebaseStatus.updateState("Ngoại tuyến", UiTheme.AMBER_BG, UiTheme.AMBER, UiTheme.AMBER_TEXT);
        }
    }

    private void appendApduLog(String line) {
        // Da an console ky thuat khoi giao dien nguoi dung
    }

    private void showError(String msg) {
        JOptionPane.showMessageDialog(this, msg, "Thông báo", JOptionPane.ERROR_MESSAGE);
    }

    private static JLabel makeCardLabel(String text, int size, int style, Color color) {
        JLabel lbl = new JLabel(text);
        lbl.setFont(UiTheme.uiFont(style, size));
        lbl.setForeground(color);
        return lbl;
    }

    public static void main(String[] args) {
        try {
            UiTheme.setupLookAndFeel();
        } catch (Exception ignored) {
        }
        SwingUtilities.invokeLater(() -> new MainFrame().setVisible(true));
    }
}
