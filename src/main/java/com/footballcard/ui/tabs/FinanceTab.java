package com.footballcard.ui.tabs;

import com.footballcard.applet.CardConstants;
import com.footballcard.card.CardModels;
import com.footballcard.card.TopUpQrService;
import com.footballcard.config.EnvConfig;
import com.footballcard.ui.PosContext;
import com.footballcard.ui.UiTheme;
import com.footballcard.ui.dialogs.TopUpQrPayOsDialog;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.List;

/**
 * Tab 2 — Nap & Dich vu:
 * - Cach 1: Nap tien qua ma QR PayOS doi soat ngan hang tu dong (khong co nut tu xac nhan)
 * - Ban dich vu san bong (tru vi the + tu dong cong diem tich luy)
 * - Bang lich su 5 giao dich gan nhat luu trong Ring Buffer tren chip the
 */
public class FinanceTab extends JPanel {

    private final PosContext ctx;
    private final JTextField txtTopUpAmount;
    private final JComboBox<CardModels.ServiceItem> cboServices;
    private final JSpinner spnServiceQty;
    private final DefaultTableModel txTableModel;

    public FinanceTab(PosContext ctx) {
        super(new MigLayout("fill, insets 14, gap 14",
                "[grow, fill, sg fin][grow, fill, sg fin]", "[][grow, fill]"));
        this.ctx = ctx;
        setBackground(UiTheme.BG_CANVAS);

        // Card nạp tiền (Cách 1: Quét mã QR PayOS)
        JPanel topUpBody = new JPanel(new MigLayout("wrap 2, fill, insets 0, gap 8", "[][grow, fill]", "[][][grow]"));
        topUpBody.setOpaque(false);
        txtTopUpAmount = UiTheme.textField("", "Nhập số tiền cần nạp (VND)");

        topUpBody.add(UiTheme.formLabel("Số tiền (VND):"));
        topUpBody.add(txtTopUpAmount, "h 34!");

        int[] quickAmounts = new int[] { 100000, 200000, 500000, 1000000 };
        for (int i = 0; i < quickAmounts.length; i++) {
            int amt = quickAmounts[i];
            JButton b = UiTheme.quickChipButton("+" + ctx.getVndFormat().format(amt));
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

        add(topUpCard);
        add(serviceCard, "wrap");
        add(txCard, "span 2, grow");
    }

    public void clearTopUpInput() {
        txtTopUpAmount.setText("");
    }

    public void reloadServices(List<CardModels.ServiceItem> items) {
        cboServices.removeAllItems();
        for (CardModels.ServiceItem s : items) {
            cboServices.addItem(s);
        }
    }

    public void clearTxHistory() {
        txTableModel.setRowCount(0);
    }

    public void setTxHistory(List<CardModels.CardTxRecord> history) {
        txTableModel.setRowCount(0);
        for (CardModels.CardTxRecord r : history) {
            txTableModel.addRow(new Object[] {
                    r.getTypeLabel(),
                    r.amount > 0 ? ctx.getVndFormat().format(r.amount) : "-",
                    r.pointsDelta > 0 ? ("+" + r.pointsDelta)
                            : (r.pointsDelta < 0 ? String.valueOf(r.pointsDelta) : "0"),
                    r.getFormattedTime()
            });
        }
    }

    private void onTopUp() {
        try {
            if (!ctx.getCardService().isCardInserted()) {
                ctx.showError("Chưa quẹt thẻ thành viên! Hãy bấm 'Quẹt thẻ' ở thanh trên cùng trước.");
                return;
            }
            if (!ctx.getCardService().isPinVerifiedSession()) {
                ctx.showError("Vui lòng nhập mã PIN xác thực thẻ trước khi tạo mã QR nạp tiền!");
                return;
            }
            int amount = PosContext.parseVndAmount(txtTopUpAmount.getText());
            if (amount < TopUpQrService.MIN_PAYOS_AMOUNT_VND) {
                ctx.showError("Số tiền nạp qua mã QR PayOS tối thiểu là "
                        + ctx.getVndFormat().format(TopUpQrService.MIN_PAYOS_AMOUNT_VND) + " VND!");
                return;
            }
            if (!ctx.ensureCardNotReportedLostOnCloud()) {
                return;
            }

            TopUpQrService.AdminPaymentConfig cfg = TopUpQrService.loadConfig(
                    ctx.getFirebaseService().fetchAdminBankInfoFromCloud());
            if (!cfg.hasPayOsCredentials()) {
                ctx.showError("Chưa cấu hình đầy đủ 3 khóa PayOS trong file môi trường (.env)!\n\n"
                        + "Để đảm bảo an toàn (chỉ cộng tiền sau khi ngân hàng Admin thực nhận tiền), "
                        + "chức năng nạp tiền bằng mã QR yêu cầu cấu hình:\n"
                        + "- PAYOS_CLIENT_ID\n- PAYOS_API_KEY\n- PAYOS_CHECKSUM_KEY\n\n"
                        + "File .env: " + EnvConfig.getActiveEnvFilePath().toAbsolutePath() + "\n"
                        + "Hoặc vui lòng nhờ Admin nạp tiền trực tiếp ở Tab Quản trị.");
                return;
            }

            CardModels.MemberInfo cur = ctx.getCurrentMember();
            String cardId = (cur != null && cur.cardId != null && !cur.cardId.trim().isEmpty())
                    ? cur.cardId.trim()
                    : PosContext.safeFieldValue(ctx.getCardService().getCardId(), "CARD");

            ctx.getOwnerFrame().setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            new SwingWorker<TopUpQrService.TopUpQrSession, Void>() {
                @Override
                protected TopUpQrService.TopUpQrSession doInBackground() throws Exception {
                    return TopUpQrService.createVerifiedPayOsSession(cfg, cardId, amount);
                }

                @Override
                protected void done() {
                    ctx.getOwnerFrame().setCursor(Cursor.getDefaultCursor());
                    try {
                        TopUpQrService.TopUpQrSession session = get();
                        JDialog qrDialog = TopUpQrPayOsDialog.create(ctx, amount, session, cfg);
                        qrDialog.setVisible(true);
                    } catch (java.util.concurrent.ExecutionException ee) {
                        Throwable cause = ee.getCause() != null ? ee.getCause() : ee;
                        ctx.showError(cause.getMessage());
                    } catch (Exception ex) {
                        ctx.showError(ex.getMessage());
                    }
                }
            }.execute();
        } catch (NumberFormatException nfe) {
            ctx.showError("Vui lòng nhập số tiền nạp hợp lệ (VND)!");
        } catch (Exception ex) {
            ctx.showError(ex.getMessage());
        }
    }

    private void onPayService() {
        CardModels.ServiceItem srv = (CardModels.ServiceItem) cboServices.getSelectedItem();
        if (srv == null) return;
        int qty = (Integer) spnServiceQty.getValue();
        int total = (int) Math.round(srv.price * qty);
        try {
            if (!ctx.ensureCardNotReportedLostOnCloud()) {
                return;
            }
            int confirm = JOptionPane.showConfirmDialog(ctx.getOwnerFrame(),
                    String.format("Xác nhận THANH TOÁN DỊCH VỤ?\n- Dịch vụ: %s × %d\n- Tổng tiền: %s VND",
                            srv.name, qty, ctx.getVndFormat().format(total)),
                    "Xác nhận thanh toán dịch vụ", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (confirm != JOptionPane.YES_OPTION) return;

            CardModels.PayResult res = ctx.getCardService().pay(total, CardConstants.TX_PAY_SERVICE, srv.serviceId);
            ctx.syncCardStateToFirebase(false);
            CardModels.MemberInfo cur = ctx.getCurrentMember();
            ctx.getFirebaseService().recordCardTransaction(
                    cur != null ? cur.firebaseUid : "",
                    cur != null ? cur.cardId : "",
                    "pay_service", total, res.earnedPoints,
                    "Mua dịch vụ: " + srv.name + " x" + qty, "", res.rsaSignatureBase64);
            ctx.refreshCardSummary();
            ctx.syncAdminRowFromCurrentCard();
            JOptionPane.showMessageDialog(ctx.getOwnerFrame(), String.format(
                    "Thanh toán dịch vụ thành công!\nSố tiền: %s VND\nĐiểm cộng thêm: +%d điểm\nSố dư mới: %s VND",
                    ctx.getVndFormat().format(total), res.earnedPoints, ctx.getVndFormat().format(res.newBalance)));
        } catch (Exception ex) {
            ctx.showError(ex.getMessage());
        }
    }
}
