package com.footballcard.ui.dialogs;

import com.footballcard.card.TopUpQrService;
import com.footballcard.config.EnvConfig;
import com.footballcard.ui.PosContext;
import com.footballcard.ui.UiTheme;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.util.Map;

/**
 * Hop thoai cau hinh tai khoan ngan hang nhan QR cua Admin & 3 khoa PayOS Live (luu vao .env).
 */
public final class AdminQrConfigDialog {

    private AdminQrConfigDialog() {}

    public static void showDialog(PosContext ctx) {
        if (!ctx.isAdminMode()) {
            return;
        }
        TopUpQrService.AdminPaymentConfig cfg = TopUpQrService.loadConfig(
                ctx.getFirebaseService().fetchAdminBankInfoFromCloud());

        JDialog dlg = new JDialog(ctx.getOwnerFrame(), "Cấu hình mã QR nhận tiền của Admin (VietQR / PayOS)", true);
        dlg.setSize(580, 470);
        dlg.setMinimumSize(new Dimension(540, 440));
        dlg.setLocationRelativeTo(ctx.getOwnerFrame());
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
                if (ctx.getFirebaseService().isConnected()) {
                    ctx.getFirebaseService().saveAdminBankInfoToCloud(bankId, bankName, accNo, accName);
                }
                dlg.dispose();
                JOptionPane.showMessageDialog(ctx.getOwnerFrame(),
                        "Đã lưu cấu hình mã QR & PayOS thành công!\n- Ngân hàng: "
                                + bankName + " (" + bankId + ")\n- Số TK: " + accNo
                                + "\n- Chế độ: " + (next.hasPayOsCredentials() ? "PayOS Live (Tự động)" : "Chưa bật PayOS")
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
}
