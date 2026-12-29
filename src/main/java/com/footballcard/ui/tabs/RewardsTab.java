package com.footballcard.ui.tabs;

import com.footballcard.card.CardModels;
import com.footballcard.ui.PosContext;
import com.footballcard.ui.UiTheme;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.util.List;

/**
 * Tab 4 — Tich diem & Doi qua tang thanh vien.
 */
public class RewardsTab extends JPanel {

    private final PosContext ctx;
    private final DefaultListModel<CardModels.RewardItem> rewardListModel;
    private final JList<CardModels.RewardItem> lstRewards;

    public RewardsTab(PosContext ctx) {
        super(new MigLayout("fill, insets 14, gapy 14", "[grow, fill]", "[grow, fill][]"));
        this.ctx = ctx;
        setBackground(UiTheme.BG_CANVAS);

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

        add(rewardsCard, "grow, wrap");
        add(btnRedeem, "h 42!");
    }

    public void reloadRewards(List<CardModels.RewardItem> rewards) {
        rewardListModel.clear();
        for (CardModels.RewardItem r : rewards) {
            rewardListModel.addElement(r);
        }
    }

    private void onRedeemReward() {
        CardModels.RewardItem reward = lstRewards.getSelectedValue();
        if (reward == null) {
            ctx.showError("Vui lòng chọn 1 phần quà để đổi!");
            return;
        }
        try {
            if (!ctx.ensureCardNotReportedLostOnCloud()) {
                return;
            }
            int confirm = JOptionPane.showConfirmDialog(ctx.getOwnerFrame(),
                    String.format("Xác nhận ĐỔI QUÀ?\n- Quà tặng: %s\n- Điểm trừ: %d điểm",
                            reward.name, reward.pointsCost),
                    "Xác nhận đổi quà", JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE);
            if (confirm != JOptionPane.YES_OPTION) return;

            int remaining = ctx.getCardService().redeemReward(reward.pointsCost);
            ctx.syncCardStateToFirebase(false);
            CardModels.MemberInfo cur = ctx.getCurrentMember();
            ctx.getFirebaseService().recordCardTransaction(
                    cur != null ? cur.firebaseUid : "",
                    cur != null ? cur.cardId : "",
                    "redeem_reward", 0, -reward.pointsCost,
                    "Đổi quà: " + reward.name, "",
                    ctx.getCardService().getLastVerifiedSignatureBase64());
            ctx.refreshCardSummary();
            ctx.syncAdminRowFromCurrentCard();
            JOptionPane.showMessageDialog(ctx.getOwnerFrame(), String.format(
                    "Đổi quà '%s' thành công!\nTrừ: %d điểm\nĐiểm còn lại: %d điểm",
                    reward.name, reward.pointsCost, remaining));
        } catch (Exception ex) {
            ctx.showError(ex.getMessage());
        }
    }
}
