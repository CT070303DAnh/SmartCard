package com.footballcard.ui.dialogs;

import com.footballcard.card.CardModels;
import com.footballcard.card.TopUpQrService;
import com.footballcard.ui.PosContext;
import com.footballcard.ui.UiTheme;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.image.BufferedImage;
import java.net.URI;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Cach 1: Hop thoai quet ma QR PayOS nap tien vao the voi doi soat ngan hang tu dong 3 giay/lan.
 * Tuyet doi KHONG co nut nguoi dung tu bam xac nhan chuyen tien (chong lo hong nap khong).
 */
public final class TopUpQrPayOsDialog {

    private TopUpQrPayOsDialog() {}

    public static JDialog create(
            PosContext ctx,
            int amount,
            TopUpQrService.TopUpQrSession session,
            TopUpQrService.AdminPaymentConfig cfg) {
        JDialog dlg = new JDialog(ctx.getOwnerFrame(), "Quét mã QR PayOS để nạp tiền vào thẻ", true);
        dlg.setSize(810, 550);
        dlg.setMinimumSize(new Dimension(750, 510));
        dlg.setLocationRelativeTo(ctx.getOwnerFrame());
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

        // Tải ảnh QR quét được từ chuỗi EMVCo qrCode do PayOS trả về (tuyệt đối không vẽ ảnh QR giả)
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

        CardModels.MemberInfo cur = ctx.getCurrentMember();
        String holderName = PosContext.safeFieldValue(cur != null ? cur.fullName : "", "Chủ thẻ thành viên");
        String holderCardId = PosContext.safeFieldValue(cur != null ? cur.cardId : "", "");
        String holderLine = holderCardId.isEmpty() ? holderName : (holderName + " (" + holderCardId + ")");

        UiTheme.RoundedPanel infoBox = new UiTheme.RoundedPanel(
                new MigLayout("wrap 2, fillx, insets 12 16 12 16, gap 10 8", "[124!, right][grow, fill]"),
                12, UiTheme.BG_SUBTLE, UiTheme.BORDER_SUBTLE);

        JLabel lblHolderVal = new JLabel(holderLine);
        lblHolderVal.setFont(UiTheme.uiFont(Font.BOLD, 13));
        lblHolderVal.setForeground(UiTheme.BRAND_NAVY);

        JLabel lblAmountVal = new JLabel(ctx.getVndFormat().format(amount) + " VND");
        lblAmountVal.setFont(UiTheme.uiFont(Font.BOLD, 18));
        lblAmountVal.setForeground(UiTheme.EMERALD_TEXT);

        JLabel lblBankVal = new JLabel(session.bankName + " (" + session.bankId + ")");
        lblBankVal.setFont(UiTheme.uiFont(Font.BOLD, 13));
        lblBankVal.setForeground(UiTheme.TEXT_PRIMARY);

        JLabel lblAccNumVal = new JLabel(session.accountNumber);
        lblAccNumVal.setFont(UiTheme.monoFont(Font.BOLD, 14));
        lblAccNumVal.setForeground(UiTheme.BRAND_NAVY);
        JButton btnCopyAcc = UiTheme.quickChipButton("Sao chép");
        btnCopyAcc.addActionListener(e -> PosContext.copyToClipboard(session.accountNumber, btnCopyAcc));

        JLabel lblAccNameVal = new JLabel(session.accountName);
        lblAccNameVal.setFont(UiTheme.uiFont(Font.BOLD, 13));
        lblAccNameVal.setForeground(UiTheme.TEXT_PRIMARY);

        JLabel lblDescVal = new JLabel(session.description);
        lblDescVal.setFont(UiTheme.monoFont(Font.BOLD, 13));
        lblDescVal.setForeground(UiTheme.BLUE_TEXT);
        JButton btnCopyDesc = UiTheme.quickChipButton("Sao chép");
        btnCopyDesc.addActionListener(e -> PosContext.copyToClipboard(session.description, btnCopyDesc));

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

        // Thanh nút cuối hộp thoại — CHỈ giữ 3 nút an toàn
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
                    String nowStr = PosContext.RSA_TIME_FMT.format(Instant.now());
                    try {
                        TopUpQrService.PaymentVerificationResult res = get();
                        if (res != null && res.isBankConfirmedPaid(session.orderCode, amount)) {
                            if (completed.compareAndSet(false, true)) {
                                stopTimers.run();
                                lblStatusTitle.setText("Ngân hàng Admin đã nhận đủ tiền! Đang cộng tiền vào thẻ...");
                                lblStatusTitle.setForeground(UiTheme.EMERALD_TEXT);
                                lblLastCheck.setText("[" + nowStr + "] ĐÃ THANH TOÁN (PAID • "
                                        + ctx.getVndFormat().format(res.amountPaid) + " VND)");
                                completeUserQrTopUp(ctx, dlg, amount, session, res);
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
                            lblLastCheck.setText("[" + nowStr + "] Đã nhận: " + ctx.getVndFormat().format(res.amountPaid)
                                    + " / " + ctx.getVndFormat().format(amount) + " VND (Còn thiếu: "
                                    + ctx.getVndFormat().format(Math.max(0, amount - res.amountPaid)) + " VND)");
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
                ctx.showError("Không thể mở trình duyệt: " + ex.getMessage());
            }
        });

        btnCancel.addActionListener(e -> {
            stopTimers.run();
            cancelPendingOnPayOsAsync.run();
            dlg.dispose();
        });

        // Bộ đếm ngược 15 phút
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

        // Tự động đối soát PayOS mỗi 3 giây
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

    private static void completeUserQrTopUp(
            PosContext ctx,
            JDialog qrDialog,
            int amount,
            TopUpQrService.TopUpQrSession session,
            TopUpQrService.PaymentVerificationResult verification) {
        if (verification == null || !verification.isBankConfirmedPaid(session.orderCode, amount)) {
            ctx.showError("Giao dịch chưa được ngân hàng xác nhận thanh toán thành công!");
            return;
        }
        if (!ctx.getCreditedPayOsOrders().add(session.orderCode)) {
            return;
        }
        try {
            ctx.getCardService().topUp(amount);
            ctx.syncCardStateToFirebase(false);
            CardModels.MemberInfo cur = ctx.getCurrentMember();
            String effectiveCardId = PosContext.safeFieldValue(cur != null ? cur.cardId : "", "");
            if (effectiveCardId.isEmpty()) {
                try {
                    effectiveCardId = PosContext.safeFieldValue(ctx.getCardService().getCardId(), "");
                } catch (Exception ignored) {
                }
            }
            String txRef = (verification.transactionRef != null && !verification.transactionRef.isEmpty())
                    ? (" | Ref NH: " + verification.transactionRef)
                    : "";
            ctx.getFirebaseService().recordCardTransaction(
                    cur != null ? cur.firebaseUid : "",
                    effectiveCardId,
                    "topup", amount, 0,
                    "Nạp tiền QR PayOS #" + session.orderCode + " (" + session.description + ")" + txRef, "",
                    ctx.getCardService().getLastVerifiedSignatureBase64());
            ctx.refreshCardSummary();
            ctx.syncAdminRowFromCurrentCard();
            ctx.clearTopUpAmountInput();

            CardModels.CardSummary s = ctx.getCardService().getSummary();
            if (qrDialog != null) {
                qrDialog.dispose();
            }
            JOptionPane.showMessageDialog(ctx.getOwnerFrame(), String.format(
                    "NGÂN HÀNG ĐÃ NHẬN TIỀN — NẠP THẺ THÀNH CÔNG!\n"
                            + "- Số tiền đã nhận: +%s VND\n"
                            + "- Mã đơn PayOS: #%d\n"
                            + "%s"
                            + "- Số dư ví thẻ mới: %s VND",
                    ctx.getVndFormat().format(amount),
                    session.orderCode,
                    (verification.transactionRef != null && !verification.transactionRef.isEmpty())
                            ? ("- Mã giao dịch ngân hàng: " + verification.transactionRef + "\n")
                            : "",
                    ctx.getVndFormat().format(s.balance)),
                    "Nạp tiền thành công", JOptionPane.INFORMATION_MESSAGE);
        } catch (Exception ex) {
            ctx.getCreditedPayOsOrders().remove(session.orderCode);
            ctx.showError("Đã nhận tiền PayOS nhưng lỗi khi ghi vào thẻ: " + ex.getMessage());
        }
    }
}
