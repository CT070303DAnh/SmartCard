package com.footballcard.ui.tabs;

import com.footballcard.applet.CardConstants;
import com.footballcard.card.CardModels;
import com.footballcard.ui.PosContext;
import com.footballcard.ui.UiTheme;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * Tab 3 — Dat san & Check-in:
 * - Khoi 1: Don dat san truoc tu ung dung Android (chon don -> Thanh toan & Check-in)
 * - Khoi 2: Thu tien san vang lai truc tiep tai quay (o trong tu nhap)
 */
public class BookingsTab extends JPanel {

    private final PosContext ctx;
    private final DefaultTableModel bookingTableModel;
    private final JTable tblBookings;
    private final JTextField txtManualBookingAmount;
    private List<CardModels.BookingItem> loadedBookings = new ArrayList<>();

    public BookingsTab(PosContext ctx) {
        super(new MigLayout("fill, insets 14, gapy 10", "[grow, fill]", "[grow, fill][][]"));
        this.ctx = ctx;
        setBackground(UiTheme.BG_CANVAS);

        // Khối 1: Đơn đặt sân trước từ ứng dụng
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

        // Đường phân tách trực quan
        JPanel dividerRow = new JPanel(new MigLayout("fillx, insets 2 4 2 4, gap 10", "[grow, fill][][grow, fill]", "[]"));
        dividerRow.setOpaque(false);
        JLabel lblDivider = new JLabel("HOẶC — Dành riêng cho khách vãng lai không đặt trước qua ứng dụng");
        lblDivider.setFont(UiTheme.uiFont(Font.BOLD, 11));
        lblDivider.setForeground(UiTheme.TEXT_MUTED);
        dividerRow.add(new JSeparator(), "growx");
        dividerRow.add(lblDivider);
        dividerRow.add(new JSeparator(), "growx");

        // Khối 2: Thu tiền sân vãng lai trực tiếp tại quầy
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

        add(bookingsCard, "grow, wrap");
        add(dividerRow, "growx, wrap");
        add(manualCard, "growx");
    }

    public void clearBookings() {
        bookingTableModel.setRowCount(0);
        loadedBookings.clear();
    }

    public void loadBookingsSilently() {
        if (!ctx.getFirebaseService().isConnected()) return;
        String uid = ctx.getActiveFirebaseUidFallback();
        if (uid.isEmpty()) return;
        try {
            loadedBookings = ctx.getFirebaseService().fetchUnpaidBookingsForUser(uid);
            renderBookingsTable();
        } catch (Exception ignored) {
        }
    }

    private void renderBookingsTable() {
        bookingTableModel.setRowCount(0);
        for (CardModels.BookingItem b : loadedBookings) {
            bookingTableModel.addRow(new Object[] {
                    b.bookingId, b.pitchName, b.bookingDate,
                    b.startTime + " - " + b.endTime,
                    ctx.getVndFormat().format(b.totalAmount),
                    formatBookingStatus(b.bookingStatus, b.paymentStatus)
            });
        }
    }

    private void onLoadBookingsFromFirebase() {
        if (!ctx.getFirebaseService().isConnected()) {
            ctx.showError("Đang ở chế độ ngoại tuyến. Bạn có thể dùng mục 'Thanh toán tiền sân nhanh tại quầy' bên dưới.");
            return;
        }
        String uid = ctx.getActiveFirebaseUidFallback();
        if (uid.isEmpty()) {
            ctx.showError("Chưa có thông tin tài khoản chủ thẻ! Hãy nhập PIN hoặc tìm khách hàng ở Tab 'Chủ thẻ' trước.");
            return;
        }
        try {
            loadedBookings = ctx.getFirebaseService().fetchUnpaidBookingsForUser(uid);
            renderBookingsTable();
            if (loadedBookings.isEmpty()) {
                JOptionPane.showMessageDialog(ctx.getOwnerFrame(), "Khách hàng này không có đơn đặt sân nào chờ thanh toán.");
            }
        } catch (Exception ex) {
            ctx.showError("Lỗi tải đơn đặt sân: " + ex.getMessage());
        }
    }

    private void onPaySelectedBooking() {
        int row = tblBookings.getSelectedRow();
        if (row < 0 || row >= loadedBookings.size()) {
            ctx.showError("Hãy chọn 1 đơn đặt sân trong bảng trước!");
            return;
        }
        CardModels.BookingItem b = loadedBookings.get(row);
        int amount = (int) Math.round(b.totalAmount);
        try {
            if (!ctx.ensureCardNotReportedLostOnCloud()) {
                return;
            }
            int confirm = JOptionPane.showConfirmDialog(ctx.getOwnerFrame(),
                    String.format("Xác nhận THANH TOÁN & CHECK-IN?\n- Sân: %s\n- Ngày / Giờ: %s (%s - %s)\n- Tổng tiền: %s VND",
                            b.pitchName, b.bookingDate, b.startTime, b.endTime, ctx.getVndFormat().format(amount)),
                    "Xác nhận thanh toán đặt sân", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (confirm != JOptionPane.YES_OPTION) return;

            CardModels.PayResult res = ctx.getCardService().pay(amount, CardConstants.TX_PAY_BOOKING, b.bookingId);
            CardModels.MemberInfo cur = ctx.getCurrentMember();
            ctx.getFirebaseService().markBookingPaidAndCheckedIn(
                    b.bookingId, cur != null ? cur.cardId : "", res.rsaSignatureBase64);
            ctx.syncCardStateToFirebase(false);
            ctx.getFirebaseService().recordCardTransaction(
                    cur != null ? cur.firebaseUid : "",
                    cur != null ? cur.cardId : "",
                    "pay_booking", amount, res.earnedPoints,
                    "Check-in & Thanh toán sân: " + b.pitchName, b.bookingId, res.rsaSignatureBase64);
            ctx.refreshCardSummary();
            ctx.syncAdminRowFromCurrentCard();
            loadBookingsSilently();
            JOptionPane.showMessageDialog(ctx.getOwnerFrame(), String.format(
                    "CHECK-IN & THANH TOÁN THÀNH CÔNG!\nSân: %s\nSố tiền: %s VND\nĐiểm tích lũy: +%d điểm\nSố dư mới: %s VND",
                    b.pitchName, ctx.getVndFormat().format(amount), res.earnedPoints, ctx.getVndFormat().format(res.newBalance)));
        } catch (Exception ex) {
            ctx.showError(ex.getMessage());
        }
    }

    private void onPayManualPitch() {
        String raw = txtManualBookingAmount.getText().trim();
        if (raw.isEmpty()) {
            ctx.showError("Vui lòng nhập số tiền sân vãng lai cần thu!\n(Nếu khách đã đặt trước trên ứng dụng, hãy chọn đơn ở mục 1 phía trên.)");
            txtManualBookingAmount.requestFocusInWindow();
            return;
        }
        try {
            int amount = PosContext.parseVndAmount(raw);
            if (amount <= 0) {
                ctx.showError("Số tiền thanh toán phải lớn hơn 0!");
                return;
            }
            if (!ctx.ensureCardNotReportedLostOnCloud()) {
                return;
            }
            String extraWarning = loadedBookings.isEmpty()
                    ? ""
                    : ("\n\nLưu ý: Khách đang có " + loadedBookings.size()
                            + " đơn đặt trước ở bảng trên — thao tác này thu tiền vãng lai, KHÔNG gạch nợ đơn đặt trước.");
            int confirm = JOptionPane.showConfirmDialog(ctx.getOwnerFrame(),
                    String.format("Xác nhận THU TIỀN SÂN VÃNG LAI tại quầy?\n- Số tiền: %s VND%s",
                            ctx.getVndFormat().format(amount), extraWarning),
                    "Xác nhận thu tiền sân vãng lai", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (confirm != JOptionPane.YES_OPTION) return;

            CardModels.PayResult res = ctx.getCardService().pay(amount, CardConstants.TX_PAY_BOOKING, "LOCAL-BOOKING");
            txtManualBookingAmount.setText("");
            ctx.syncCardStateToFirebase(false);
            CardModels.MemberInfo cur = ctx.getCurrentMember();
            ctx.getFirebaseService().recordCardTransaction(
                    cur != null ? cur.firebaseUid : "",
                    cur != null ? cur.cardId : "",
                    "pay_booking", amount, res.earnedPoints,
                    "Thanh toán tiền sân vãng lai trực tiếp tại quầy", "", res.rsaSignatureBase64);
            ctx.refreshCardSummary();
            ctx.syncAdminRowFromCurrentCard();
            JOptionPane.showMessageDialog(ctx.getOwnerFrame(), String.format(
                    "Thu tiền sân vãng lai thành công!\nSố tiền: %s VND\nĐiểm cộng thêm: +%d điểm\nSố dư mới: %s VND",
                    ctx.getVndFormat().format(amount), res.earnedPoints, ctx.getVndFormat().format(res.newBalance)));
        } catch (NumberFormatException nfe) {
            ctx.showError("Số tiền không hợp lệ! Vui lòng chỉ nhập số nguyên (VD: 200000).");
        } catch (Exception ex) {
            ctx.showError(ex.getMessage());
        }
    }

    private static String formatBookingStatus(String bookingStatus, String paymentStatus) {
        String bs;
        if ("approved".equalsIgnoreCase(bookingStatus)) {
            bs = "Đã duyệt";
        } else if ("pending".equalsIgnoreCase(bookingStatus)) {
            bs = "Chờ duyệt";
        } else {
            bs = PosContext.safeFieldValue(bookingStatus, "---");
        }
        String ps = "unpaid".equalsIgnoreCase(paymentStatus)
                ? "Chờ thanh toán"
                : ("paid".equalsIgnoreCase(paymentStatus) ? "Đã thanh toán" : PosContext.safeFieldValue(paymentStatus, "---"));
        return bs + " • " + ps;
    }
}
