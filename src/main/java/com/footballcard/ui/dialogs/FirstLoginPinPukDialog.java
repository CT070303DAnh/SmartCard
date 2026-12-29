package com.footballcard.ui.dialogs;

import com.footballcard.card.CardModels;
import com.footballcard.ui.PosContext;
import com.footballcard.ui.UiTheme;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;

/**
 * Hop thoai bat buoc doi ma PIN (123456) va ma PUK (888888) o lan dang nhap dau tien cua the moi cap.
 */
public final class FirstLoginPinPukDialog {

    private FirstLoginPinPukDialog() {}

    public static boolean showAndPrompt(PosContext ctx, String currentPin, CardModels.CardSummary summary) {
        boolean[] activated = new boolean[] { false };
        JDialog dlg = create(ctx, currentPin, summary, activated);
        dlg.setVisible(true);
        return activated[0];
    }

    public static JDialog create(
            PosContext ctx, String currentPin, CardModels.CardSummary summary, boolean[] activatedOut) {
        boolean needPin = summary == null || summary.mustChangePin;
        boolean needPuk = summary == null || summary.mustChangePuk;

        JDialog dlg = new JDialog(ctx.getOwnerFrame(), "Kích hoạt thẻ lần đầu — Bắt buộc đổi PIN & PUK", true);
        dlg.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        int dlgHeight = (needPin && needPuk) ? 600 : 440;
        dlg.setSize(560, dlgHeight);
        dlg.setMinimumSize(new Dimension(520, dlgHeight - 15));
        dlg.setLocationRelativeTo(ctx.getOwnerFrame());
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
                ctx.getCardService().completeFirstLoginChange(currentPin, newPin, oldPuk, newPuk);
                ctx.syncPinPukFieldsAfterFirstLogin(needPin ? newPin : null, needPuk ? newPuk : null);
                activatedOut[0] = true;
                dlg.dispose();
                JOptionPane.showMessageDialog(ctx.getOwnerFrame(),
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
}
