package com.footballcard.ui.tabs;

import com.footballcard.ui.PosContext;
import com.footballcard.ui.UiTheme;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;

/**
 * Tab 5 — Bao mat the: Xac thuc & Doi PIN, Doi PUK, Mo khoa bang PUK & Khoa khan cap.
 */
public class SecurityTab extends JPanel {

    private final PosContext ctx;
    private final UiTheme.RoundedPanel changePukCard;
    private final JPasswordField txtPinVerify;
    private final JPasswordField txtNewPin;
    private final JPasswordField txtConfirmNewPin;
    private final JPasswordField txtOldPuk;
    private final JPasswordField txtNewPuk;
    private final JPasswordField txtConfirmNewPuk;
    private final JPasswordField txtPuk;
    private final JPasswordField txtResetPin;

    public SecurityTab(PosContext ctx) {
        super(new MigLayout("fill, insets 14, gap 14, hidemode 3", "[grow, fill][grow, fill]", "[][grow, fill]"));
        this.ctx = ctx;
        setBackground(UiTheme.BG_CANVAS);

        // Card 1: Xác thực & Đổi PIN
        JPanel pinBody = new JPanel(new MigLayout("wrap 2, fillx, insets 4 0 0 0, gap 10 10", "[right, 130!][grow, fill]"));
        pinBody.setOpaque(false);
        txtPinVerify = UiTheme.passwordField("", "Nhập PIN hiện tại");
        JButton btnVerify = UiTheme.secondaryButton("Xác thực PIN", UiTheme.IconType.KEY);
        btnVerify.addActionListener(e -> ctx.doVerifyPin(new String(txtPinVerify.getPassword())));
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

        // Card 3: Mở khóa thẻ & Khóa khẩn cấp
        JPanel pukBody = new JPanel(new MigLayout("fillx, insets 4 0 0 0, gap 12 12",
                "[right, 130!][grow, fill][right, 130!][grow, fill]", "[][]"));
        pukBody.setOpaque(false);
        txtPuk = UiTheme.passwordField("", "Nhập mã PUK để mở khóa");
        txtResetPin = UiTheme.passwordField("", "Mã PIN mới sau khi mở khóa");
        JButton btnUnblock = UiTheme.infoButton("Mở khóa thẻ & Đặt lại PIN", UiTheme.IconType.UNLOCK);
        btnUnblock.addActionListener(e -> onUnblockWithPuk());
        JButton btnLock = UiTheme.dangerButton("Khóa thẻ khẩn cấp (Báo mất)", UiTheme.IconType.LOCK);
        btnLock.addActionListener(e -> ctx.onLockCard());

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

        add(pinCard, "growx");
        add(changePukCard, "growx, wrap");
        add(pukCard, "newline, span 2, growx, aligny top");
    }

    public void clearPinVerifyField() {
        txtPinVerify.setText("");
    }

    public void syncPinPukFields(String newPin, String newPuk) {
        if (newPin != null) {
            txtPinVerify.setText(newPin);
        }
        if (newPuk != null) {
            txtOldPuk.setText(newPuk);
        }
    }

    public void setChangePukVisible(boolean visible) {
        changePukCard.setVisible(visible);
    }

    private void onChangePin() {
        String oldPin = new String(txtPinVerify.getPassword());
        String newPin = new String(txtNewPin.getPassword());
        String confirmPin = new String(txtConfirmNewPin.getPassword());
        if (!newPin.equals(confirmPin)) {
            ctx.showError("Mã PIN mới và xác nhận mã PIN không khớp!");
            return;
        }
        try {
            ctx.getCardService().changePin(oldPin, newPin);
            txtPinVerify.setText(newPin);
            txtNewPin.setText("");
            txtConfirmNewPin.setText("");
            ctx.updateCardAndPinBadges();
            ctx.refreshCardSummary();
            JOptionPane.showMessageDialog(ctx.getOwnerFrame(), "Đổi mã PIN thành công!", "Thành công",
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            ctx.updateCardAndPinBadges();
            ctx.refreshCardSummary();
            ctx.showError(ex.getMessage());
        }
    }

    private void onChangePuk() {
        String oldPuk = new String(txtOldPuk.getPassword());
        String newPuk = new String(txtNewPuk.getPassword());
        String confirmPuk = new String(txtConfirmNewPuk.getPassword());
        if (!newPuk.equals(confirmPuk)) {
            ctx.showError("Mã PUK mới và xác nhận mã PUK không khớp!");
            return;
        }
        try {
            ctx.getCardService().changePuk(oldPuk, newPuk);
            txtOldPuk.setText(newPuk);
            txtPuk.setText(newPuk);
            txtNewPuk.setText("");
            txtConfirmNewPuk.setText("");
            ctx.refreshCardSummary();
            JOptionPane.showMessageDialog(ctx.getOwnerFrame(), "Đổi mã PUK thành công!", "Thành công",
                    JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            ctx.refreshCardSummary();
            ctx.showError(ex.getMessage());
        }
    }

    private void onUnblockWithPuk() {
        try {
            ctx.getCardService().unblockPinWithPuk(
                    new String(txtPuk.getPassword()),
                    new String(txtResetPin.getPassword()));
            txtPinVerify.setText("");
            ctx.updateCardAndPinBadges();
            ctx.refreshCardSummary();
            ctx.authenticateInsertedCardWithRsa();
            ctx.syncCardStateToFirebase(false);
            ctx.syncAdminRowFromCurrentCard();
            JOptionPane.showMessageDialog(ctx.getOwnerFrame(),
                    "Mở khóa thẻ & đặt lại PIN thành công! Hãy xác thực lại bằng PIN mới.");
        } catch (Exception ex) {
            ctx.showError(ex.getMessage());
        }
    }
}
