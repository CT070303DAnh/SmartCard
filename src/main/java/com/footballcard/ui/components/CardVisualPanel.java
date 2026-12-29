package com.footballcard.ui.components;

import com.footballcard.card.CardModels;
import com.footballcard.card.SmartCardService;
import com.footballcard.ui.PosContext;
import com.footballcard.ui.UiTheme;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.text.NumberFormat;
import java.time.Instant;

/**
 * Cot ben trai cua POS: mo phong the thanh vien Fintech (Avatar, ID, Ten, Hang, So du, Diem),
 * tien trinh hang thanh vien, the trang thai Ky so RSA-1024 va 2 nut thao tac nhanh.
 */
public class CardVisualPanel extends JPanel {

    private final NumberFormat vndFormat;

    private final UiTheme.AvatarView cardAvatarView;
    private final JLabel lblVisualCardId;
    private final JLabel lblVisualHolder;
    private final JLabel lblVisualTier;
    private final JLabel lblVisualBalance;
    private final JLabel lblVisualPoints;
    private final JLabel lblVisualSpent;
    private final JLabel lblVisualTries;
    private final JProgressBar prgTierProgress;
    private final JLabel lblTierNextHint;
    private final UiTheme.RoundedPanel rsaStatusCard;
    private final UiTheme.StatusPill lblRsaStatus;
    private final JLabel lblRsaLastDetail;

    public CardVisualPanel(PosContext ctx) {
        super(new MigLayout("fill, insets 0, gapy 10", "[grow, fill]", "[][][][grow, fill][]"));
        this.vndFormat = ctx.getVndFormat();
        setOpaque(false);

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
        btnRefresh.addActionListener(e -> ctx.onManualRefreshCard());

        JButton btnQuickLock = UiTheme.dangerButton("Khóa thẻ khẩn cấp", UiTheme.IconType.LOCK);
        btnQuickLock.addActionListener(e -> ctx.onLockCard());

        quickActions.add(btnRefresh, "h 36!");
        quickActions.add(btnQuickLock, "h 36!");

        add(cardBox, "wrap");
        add(tierCard, "wrap");
        add(rsaStatusCard, "wrap");
        add(Box.createVerticalGlue(), "grow, wrap");
        add(quickActions);
    }

    public void setHolderIdentity(String cardId, String fullName) {
        lblVisualCardId.setText("ID: " + PosContext.safeFieldValue(cardId, "---"));
        lblVisualHolder.setText(PosContext.safeFieldValue(fullName, "Chủ thẻ"));
        lblVisualHolder.setForeground(Color.WHITE);
    }

    public void setBlankCardIdentity() {
        lblVisualCardId.setText("ID: (Thẻ trắng)");
        lblVisualHolder.setText("Thẻ trắng (Chưa gắn chủ thẻ)");
        lblVisualHolder.setForeground(new Color(0xCBD5E1));
    }

    public void setCardIdText(String text) {
        lblVisualCardId.setText(text);
    }

    public void setAvatarBytes(byte[] avatarBytes) {
        if (avatarBytes != null && avatarBytes.length > 0) {
            cardAvatarView.setAvatarBytes(avatarBytes);
        } else {
            cardAvatarView.clearAvatar();
        }
    }

    public void clearAvatar() {
        cardAvatarView.clearAvatar();
    }

    public void showMaskedSummary(CardModels.CardSummary s) {
        lblVisualTries.setText("Số lần thử PIN: " + s.pinTriesRemaining + " | PUK: " + s.pukTriesRemaining
                + (s.locked ? " (ĐÃ KHÓA)" : ""));
        lblVisualCardId.setText("ID: ••••••••");
        lblVisualHolder.setText(s.locked ? "Thẻ đã bị khóa" : "Vui lòng nhập PIN");
        lblVisualHolder.setForeground(s.locked ? new Color(0xFCA5A5) : new Color(0xFDE68A));
        lblVisualTier.setText("Hạng: •••");
        lblVisualBalance.setText("•••••• VND");
        lblVisualPoints.setText("Điểm tích lũy: •••");
        lblVisualSpent.setText("Tổng chi tiêu: •••");
        prgTierProgress.setValue(0);
        prgTierProgress.setString("•••");
        lblTierNextHint.setText(s.locked
                ? "Thẻ đang bị khóa — Vui lòng dùng mã PUK để mở khóa"
                : "Nhập mã PIN để xem thông tin chi tiết của thẻ");
        cardAvatarView.clearAvatar();
    }

    public void showUnlockedSummary(CardModels.CardSummary s) {
        lblVisualTries.setText("Số lần thử PIN: " + s.pinTriesRemaining + " | PUK: " + s.pukTriesRemaining
                + (s.locked ? " (ĐÃ KHÓA)" : ""));
        lblVisualBalance.setText(vndFormat.format(s.balance) + " VND");
        lblVisualPoints.setText("Điểm tích lũy: " + s.loyaltyPoints + " điểm");
        lblVisualSpent.setText("Tổng chi tiêu: " + vndFormat.format(s.totalSpent) + " VND");
        lblVisualTier.setText("Hạng " + s.getTierName());
        updateTierProgress(s.totalSpent);
    }

    public void resetDisplay(boolean resetRsaBadge) {
        lblVisualCardId.setText("ID: ---");
        lblVisualHolder.setText("Chưa cắm thẻ");
        lblVisualHolder.setForeground(Color.WHITE);
        lblVisualTier.setText("Hạng: ---");
        lblVisualBalance.setText("0 VND");
        lblVisualPoints.setText("Điểm tích lũy: 0 điểm");
        lblVisualSpent.setText("Tổng chi tiêu: 0 VND");
        lblVisualTries.setText("Số lần thử PIN: --- | PUK: ---");
        prgTierProgress.setValue(0);
        prgTierProgress.setString("0%");
        lblTierNextHint.setText("Còn 2.000.000 VND để lên hạng Bạc (x1.2 điểm)");
        cardAvatarView.clearAvatar();
        if (resetRsaBadge) {
            updateRsaBadgeState("Chưa xác thực", "Tự động xác thực khi cắm thẻ & mỗi thao tác",
                    UiTheme.SLATE_BADGE_BG, UiTheme.SLATE_BADGE_DOT, UiTheme.TEXT_SECONDARY, null);
        }
    }

    public void updateRsaSecurityBadge(SmartCardService.SignatureVerificationRecord rec) {
        if (rec == null) return;
        String timeStr = PosContext.RSA_TIME_FMT.format(Instant.ofEpochMilli(rec.timestampMs));
        String pillText = rec.verifiedWithServerKey ? "Hợp lệ (Cloud)" : "Hợp lệ";
        String detail = rec.actionLabel + " (" + timeStr + ") • #" + rec.sequenceNumber;
        String tooltip = "<html><b>Xác thực chữ ký số RSA-1024 thành công</b><br>"
                + "Thao tác gần nhất: " + rec.actionLabel + "<br>"
                + "Thời điểm: " + timeStr + " (Lần #" + rec.sequenceNumber + ")<br>"
                + "Dấu vân tay chữ ký: <code>" + rec.shortFingerprint + "</code><br>"
                + "Nguồn khóa công khai: " + (rec.verifiedWithServerKey
                        ? "Khớp khóa đăng ký trên máy chủ"
                        : "Khóa công khai trên chip thẻ (đã ghim phiên)")
                + "</html>";
        updateRsaBadgeState(pillText, detail, UiTheme.EMERALD_BG, UiTheme.EMERALD, UiTheme.EMERALD_TEXT, tooltip);
    }

    public void updateRsaBadgeState(String pillText, String detail, Color bg, Color dot, Color fg, String tooltip) {
        lblRsaStatus.updateState(pillText, bg, dot, fg);
        lblRsaLastDetail.setText(detail);
        rsaStatusCard.setToolTipText(tooltip);
    }

    private void updateTierProgress(int totalSpent) {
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

    private static JLabel makeCardLabel(String text, int size, int style, Color color) {
        JLabel lbl = new JLabel(text);
        lbl.setFont(UiTheme.uiFont(style, size));
        lbl.setForeground(color);
        return lbl;
    }
}
