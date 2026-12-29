package com.footballcard.ui.components;

import com.footballcard.ui.PosContext;
import com.footballcard.ui.UiTheme;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;

/**
 * Thanh cong cu tren cung cua POS:
 * Quet the, Nhap PIN, Rut the, Dong bo, Dang nhap/Thoat Admin va 3 StatusPill trang thai.
 */
public class TopBarPanel extends UiTheme.RoundedPanel {

    private final JButton btnAdminAuth;
    private final UiTheme.StatusPill lblCardStatus;
    private final UiTheme.StatusPill lblPinStatus;
    private final UiTheme.StatusPill lblFirebaseStatus;

    public TopBarPanel(PosContext ctx) {
        super(new MigLayout("insets 10 16 10 16, fillx", "[left]push[right]", "[]"),
                12, UiTheme.BG_SURFACE, UiTheme.BORDER_SUBTLE);

        JButton btnInsert = UiTheme.primaryButton("Quẹt thẻ", UiTheme.IconType.CARD);
        btnInsert.addActionListener(e -> ctx.onInsertCard());

        JButton btnQuickVerify = UiTheme.infoButton("Nhập PIN", UiTheme.IconType.KEY);
        btnQuickVerify.addActionListener(e -> ctx.onQuickVerifyPin());

        JButton btnEject = UiTheme.secondaryButton("Rút thẻ", UiTheme.IconType.EJECT);
        btnEject.addActionListener(e -> ctx.onEjectCard());

        JButton btnReconnectFb = UiTheme.secondaryButton("Đồng bộ", UiTheme.IconType.CLOUD);
        btnReconnectFb.addActionListener(e -> ctx.onReconnectFirebase());

        btnAdminAuth = UiTheme.secondaryButton("Đăng nhập Admin", UiTheme.IconType.SHIELD);
        btnAdminAuth.addActionListener(e -> ctx.onToggleAdminMode());

        lblCardStatus = new UiTheme.StatusPill(
                "Chưa cắm thẻ", UiTheme.SLATE_BADGE_BG, UiTheme.SLATE_BADGE_DOT, UiTheme.TEXT_SECONDARY);
        lblPinStatus = new UiTheme.StatusPill(
                "Chưa nhập PIN", UiTheme.RED_BG, UiTheme.RED, UiTheme.RED_TEXT);
        lblFirebaseStatus = new UiTheme.StatusPill(
                "Ngoại tuyến", UiTheme.AMBER_BG, UiTheme.AMBER, UiTheme.AMBER_TEXT);

        add(btnInsert, "split 5, gapright 8, h 34!");
        add(btnQuickVerify, "gapright 8, h 34!");
        add(btnEject, "gapright 8, h 34!");
        add(btnReconnectFb, "gapright 8, h 34!");
        add(btnAdminAuth, "h 34!");

        add(lblCardStatus, "split 3, gapright 8");
        add(lblPinStatus, "gapright 8");
        add(lblFirebaseStatus);
    }

    public void updateCardAndPinBadges(boolean inserted, boolean pinVerified) {
        if (inserted) {
            lblCardStatus.updateState("Đã cắm thẻ", UiTheme.EMERALD_BG, UiTheme.EMERALD, UiTheme.EMERALD_TEXT);
        } else {
            lblCardStatus.updateState("Chưa cắm thẻ", UiTheme.SLATE_BADGE_BG, UiTheme.SLATE_BADGE_DOT, UiTheme.TEXT_SECONDARY);
        }
        if (pinVerified) {
            lblPinStatus.updateState("Đã xác thực", UiTheme.EMERALD_BG, UiTheme.EMERALD, UiTheme.EMERALD_TEXT);
        } else {
            lblPinStatus.updateState("Chưa nhập PIN", UiTheme.RED_BG, UiTheme.RED, UiTheme.RED_TEXT);
        }
    }

    public void showPinLockedBadge() {
        lblPinStatus.updateState("Thẻ đã khóa", UiTheme.RED_BG, UiTheme.RED, UiTheme.RED_TEXT);
    }

    public void updateFirebaseBadge(boolean connected) {
        if (connected) {
            lblFirebaseStatus.updateState("Trực tuyến", UiTheme.EMERALD_BG, UiTheme.EMERALD, UiTheme.EMERALD_TEXT);
        } else {
            lblFirebaseStatus.updateState("Ngoại tuyến", UiTheme.AMBER_BG, UiTheme.AMBER, UiTheme.AMBER_TEXT);
        }
    }

    public void setAdminButtonActive(boolean adminMode) {
        if (adminMode) {
            btnAdminAuth.setText("Thoát Admin");
            btnAdminAuth.setIcon(new UiTheme.VectorIcon(UiTheme.IconType.SHIELD, 15, Color.WHITE));
            btnAdminAuth.putClientProperty("FlatLaf.style",
                    "background:#D97706; hoverBackground:#B45309; pressedBackground:#92400E;"
                            + "foreground:#FFFFFF; borderWidth:0; focusWidth:2; arc:8; margin:6,14,6,14");
        } else {
            btnAdminAuth.setText("Đăng nhập Admin");
            btnAdminAuth.setIcon(new UiTheme.VectorIcon(UiTheme.IconType.SHIELD, 15, UiTheme.TEXT_SECONDARY));
            btnAdminAuth.putClientProperty("FlatLaf.style",
                    "background:#FFFFFF; hoverBackground:#F1F5F9; pressedBackground:#E2E8F0;"
                            + "foreground:#0F172A; borderColor:#CBD5E1; hoverBorderColor:#94A3B8;"
                            + "borderWidth:1; arc:8; margin:6,12,6,12");
        }
    }
}
