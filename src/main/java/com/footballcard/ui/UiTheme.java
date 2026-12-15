package com.footballcard.ui;

import com.footballcard.card.CardModels;
import com.formdev.flatlaf.FlatClientProperties;
import com.formdev.flatlaf.FlatLightLaf;
import net.miginfocom.swing.MigLayout;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.JTableHeader;
import java.awt.*;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

/**
 * He thong Design System cho Football Member SmartCard POS.
 * Ap dung FlatLaf + MigLayout: bang mau Fintech Navy + Stadium Emerald + Gold,
 * tuong phan cao (WCAG >= 4.5:1), icon vector Graphics2D (khong dung emoji).
 */
public final class UiTheme {

    private UiTheme() {}

    // ===== BANG MAU CHINH (Fintech Navy + Stadium Emerald + Slate) =====
    public static final Color BG_CANVAS        = new Color(0xF1F5F9); // Slate-100
    public static final Color BG_SURFACE       = Color.WHITE;
    public static final Color BG_SUBTLE        = new Color(0xF8FAFC); // Slate-50
    public static final Color BORDER_SUBTLE    = new Color(0xE2E8F0); // Slate-200
    public static final Color BORDER_STRONG    = new Color(0xCBD5E1); // Slate-300

    public static final Color TEXT_PRIMARY     = new Color(0x0F172A); // Slate-900
    public static final Color TEXT_SECONDARY   = new Color(0x334155); // Slate-700
    public static final Color TEXT_MUTED       = new Color(0x475569); // Slate-600

    public static final Color BRAND_NAVY_DARK  = new Color(0x0F172A);
    public static final Color BRAND_NAVY       = new Color(0x1E3A8A);
    public static final Color BRAND_GOLD       = new Color(0xF59E0B);
    public static final Color BRAND_GOLD_SOFT  = new Color(0xFBBF24);

    public static final Color EMERALD          = new Color(0x059669);
    public static final Color EMERALD_BG       = new Color(0xECFDF5);
    public static final Color EMERALD_TEXT     = new Color(0x065F46);

    public static final Color BLUE             = new Color(0x2563EB);
    public static final Color BLUE_BG          = new Color(0xEFF6FF);
    public static final Color BLUE_TEXT        = new Color(0x1E40AF);

    public static final Color VIOLET           = new Color(0x7C3AED);

    public static final Color AMBER            = new Color(0xD97706);
    public static final Color AMBER_BG         = new Color(0xFFFBEB);
    public static final Color AMBER_TEXT       = new Color(0x92400E);

    public static final Color RED              = new Color(0xDC2626);
    public static final Color RED_BG           = new Color(0xFEF2F2);
    public static final Color RED_TEXT         = new Color(0x991B1B);

    public static final Color SLATE_BADGE_BG   = new Color(0xF1F5F9);
    public static final Color SLATE_BADGE_DOT  = new Color(0x64748B);

    public static final Color CONSOLE_BG       = new Color(0x0F172A);
    public static final Color CONSOLE_FG       = new Color(0x34D399);

    // ===== TYPOGRAPHY =====
    public static final String FONT_UI   = "Segoe UI";
    public static final String FONT_MONO = "Consolas";

    public static Font uiFont(int style, int size) {
        return new Font(FONT_UI, style, size);
    }

    public static Font monoFont(int style, int size) {
        return new Font(FONT_MONO, style, size);
    }

    /**
     * Khoi tao FlatLightLaf va cac thuoc tinh giao dien hien dai toan cuc.
     */
    public static void setupLookAndFeel() {
        FlatLightLaf.setup();

        UIManager.put("defaultFont", uiFont(Font.PLAIN, 13));
        UIManager.put("Component.arc", 10);
        UIManager.put("Button.arc", 10);
        UIManager.put("TextComponent.arc", 8);
        UIManager.put("ProgressBar.arc", 10);
        UIManager.put("ScrollBar.thumbArc", 999);
        UIManager.put("ScrollBar.width", 10);
        UIManager.put("ScrollBar.trackInsets", new Insets(2, 2, 2, 2));
        UIManager.put("ScrollBar.thumbInsets", new Insets(2, 2, 2, 2));

        UIManager.put("Component.focusWidth", 2);
        UIManager.put("Component.innerFocusWidth", 0);
        UIManager.put("Component.focusColor", new Color(0x93C5FD));
        UIManager.put("Component.borderColor", BORDER_STRONG);
        UIManager.put("TextField.background", Color.WHITE);
        UIManager.put("PasswordField.background", Color.WHITE);
        UIManager.put("PasswordField.showRevealButton", true);

        UIManager.put("TabbedPane.tabHeight", 38);
        UIManager.put("TabbedPane.selectedForeground", BRAND_NAVY);
        UIManager.put("TabbedPane.underlineColor", EMERALD);
        UIManager.put("TabbedPane.hoverColor", new Color(0xE2E8F0));
        UIManager.put("TabbedPane.contentAreaColor", BORDER_SUBTLE);
        UIManager.put("TabbedPane.showTabSeparators", false);
        UIManager.put("TabbedPane.tabInsets", new Insets(6, 10, 6, 10));

        UIManager.put("Table.rowHeight", 34);
        UIManager.put("Table.showHorizontalLines", true);
        UIManager.put("Table.showVerticalLines", false);
        UIManager.put("Table.gridColor", BORDER_SUBTLE);
        UIManager.put("Table.selectionBackground", BLUE_BG);
        UIManager.put("Table.selectionForeground", TEXT_PRIMARY);
        UIManager.put("TableHeader.background", BG_SUBTLE);
        UIManager.put("TableHeader.foreground", TEXT_SECONDARY);
        UIManager.put("TableHeader.separatorColor", BORDER_SUBTLE);
        UIManager.put("TableHeader.bottomSeparatorColor", BORDER_SUBTLE);
        UIManager.put("TableHeader.font", uiFont(Font.BOLD, 12));

        UIManager.put("OptionPane.background", Color.WHITE);
        UIManager.put("Panel.background", BG_CANVAS);
    }

    // =========================================================================
    // BUTTON FACTORIES (High contrast, hover state, HAND_CURSOR)
    // =========================================================================

    public static JButton primaryButton(String text, IconType icon) {
        return styledSolidButton(text, icon, "#059669", "#047857", "#065F46", "#FFFFFF");
    }

    public static JButton infoButton(String text, IconType icon) {
        return styledSolidButton(text, icon, "#2563EB", "#1D4ED8", "#1E40AF", "#FFFFFF");
    }

    public static JButton purpleButton(String text, IconType icon) {
        return styledSolidButton(text, icon, "#7C3AED", "#6D28D9", "#5B21B6", "#FFFFFF");
    }

    public static JButton warningButton(String text, IconType icon) {
        return styledSolidButton(text, icon, "#D97706", "#B45309", "#92400E", "#FFFFFF");
    }

    public static JButton dangerButton(String text, IconType icon) {
        return styledSolidButton(text, icon, "#DC2626", "#B91C1C", "#991B1B", "#FFFFFF");
    }

    private static JButton createPaddedButton(String text) {
        return new JButton(text) {
            @Override
            public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                return new Dimension(d.width + 14, d.height);
            }
        };
    }

    public static JButton secondaryButton(String text, IconType icon) {
        JButton btn = createPaddedButton(text);
        if (icon != null) {
            btn.setIcon(new VectorIcon(icon, 15, TEXT_SECONDARY));
            btn.setIconTextGap(7);
        }
        btn.setFont(uiFont(Font.BOLD, 12));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.putClientProperty(FlatClientProperties.STYLE,
                "background:#FFFFFF; hoverBackground:#F1F5F9; pressedBackground:#E2E8F0;"
                        + "foreground:#0F172A; borderColor:#CBD5E1; hoverBorderColor:#94A3B8;"
                        + "borderWidth:1; arc:8; margin:6,12,6,12");
        return btn;
    }

    public static JButton quickChipButton(String text) {
        JButton btn = createPaddedButton(text);
        btn.setFont(uiFont(Font.BOLD, 12));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.putClientProperty(FlatClientProperties.STYLE,
                "background:#F8FAFC; hoverBackground:#EFF6FF; pressedBackground:#DBEAFE;"
                        + "foreground:#1E40AF; borderColor:#BFDBFE; borderWidth:1; arc:8; margin:4,8,4,8");
        return btn;
    }

    private static JButton styledSolidButton(String text, IconType icon,
                                             String bg, String hoverBg, String pressedBg, String fg) {
        JButton btn = createPaddedButton(text);
        if (icon != null) {
            btn.setIcon(new VectorIcon(icon, 15, Color.WHITE));
            btn.setIconTextGap(7);
        }
        btn.setFont(uiFont(Font.BOLD, 12));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        btn.putClientProperty(FlatClientProperties.STYLE,
                "background:" + bg + "; hoverBackground:" + hoverBg + "; pressedBackground:" + pressedBg
                        + "; foreground:" + fg + "; borderWidth:0; focusWidth:2; arc:8; margin:6,14,6,14");
        return btn;
    }

    // =========================================================================
    // INPUT & TABLE HELPERS
    // =========================================================================

    public static JTextField textField(String initialText, String placeholder) {
        JTextField tf = new JTextField(initialText);
        tf.setFont(uiFont(Font.PLAIN, 13));
        if (placeholder != null && !placeholder.isEmpty()) {
            tf.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, placeholder);
        }
        tf.putClientProperty(FlatClientProperties.STYLE, "arc:8; margin:4,8,4,8");
        return tf;
    }

    public static JPasswordField passwordField(String initialText, String placeholder) {
        JPasswordField pf = new JPasswordField(initialText);
        pf.setFont(uiFont(Font.PLAIN, 13));
        if (placeholder != null && !placeholder.isEmpty()) {
            pf.putClientProperty(FlatClientProperties.PLACEHOLDER_TEXT, placeholder);
        }
        pf.putClientProperty(FlatClientProperties.STYLE, "arc:8; margin:4,8,4,8; showRevealButton:true");
        return pf;
    }

    public static JLabel formLabel(String text) {
        JLabel lbl = new JLabel(text) {
            @Override
            public Dimension getPreferredSize() {
                Dimension d = super.getPreferredSize();
                return new Dimension(d.width + 10, d.height);
            }
        };
        lbl.setFont(uiFont(Font.BOLD, 12));
        lbl.setForeground(TEXT_SECONDARY);
        return lbl;
    }

    public static void styleTable(JTable table) {
        table.setFont(uiFont(Font.PLAIN, 13));
        table.setRowHeight(34);
        table.setShowHorizontalLines(true);
        table.setShowVerticalLines(false);
        table.setGridColor(BORDER_SUBTLE);
        table.setIntercellSpacing(new Dimension(0, 1));
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        JTableHeader header = table.getTableHeader();
        header.setFont(uiFont(Font.BOLD, 12));
        header.setForeground(TEXT_SECONDARY);
        header.setBackground(BG_SUBTLE);
        header.setPreferredSize(new Dimension(0, 34));
        header.setReorderingAllowed(false);

        DefaultTableCellRenderer cellRenderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable t, Object value, boolean isSelected,
                                                           boolean hasFocus, int row, int column) {
                super.getTableCellRendererComponent(t, value, isSelected, hasFocus, row, column);
                setBorder(new EmptyBorder(0, 10, 0, 10));
                if (!isSelected) {
                    setBackground(row % 2 == 0 ? Color.WHITE : BG_SUBTLE);
                    setForeground(TEXT_PRIMARY);
                } else {
                    setBackground(BLUE_BG);
                    setForeground(TEXT_PRIMARY);
                }
                return this;
            }
        };
        table.setDefaultRenderer(Object.class, cellRenderer);
    }

    public static JScrollPane cleanScrollPane(Component view) {
        JScrollPane sp = new JScrollPane(view);
        sp.setBorder(BorderFactory.createLineBorder(BORDER_SUBTLE));
        sp.getViewport().setBackground(Color.WHITE);
        return sp;
    }

    // =========================================================================
    // ROUNDED SURFACE CARD & SECTION CONTAINER
    // =========================================================================

    public static class RoundedPanel extends JPanel {
        private final int radius;
        private Color borderColor;

        public RoundedPanel(LayoutManager layout, int radius, Color bg, Color borderColor) {
            super(layout);
            this.radius = radius;
            this.borderColor = borderColor;
            setBackground(bg);
            setOpaque(false);
        }

        public void setBorderColor(Color borderColor) {
            this.borderColor = borderColor;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Shape shape = new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1.0, getHeight() - 1.0, radius, radius);
            g2.setColor(getBackground());
            g2.fill(shape);
            if (borderColor != null) {
                g2.setColor(borderColor);
                g2.setStroke(new BasicStroke(1f));
                g2.draw(shape);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /**
     * Tao card hien dai co tieu de + mo ta ngan, thay the cho TitledBorder cu ky.
     */
    public static RoundedPanel createSectionCard(String title, String subtitle, IconType icon, JComponent body) {
        RoundedPanel card = new RoundedPanel(
                new MigLayout("fill, insets 12 14 14 14, gapy 8", "[grow, fill]", "[][grow, fill]"),
                12, BG_SURFACE, BORDER_SUBTLE);

        JPanel header = new JPanel(new MigLayout("insets 0 0 6 0, fillx, gapy 2", "[grow, fill]", "[]"));
        header.setOpaque(false);
        header.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, BORDER_SUBTLE));

        JLabel lblTitle = new JLabel(title);
        lblTitle.setFont(uiFont(Font.BOLD, 13));
        lblTitle.setForeground(TEXT_PRIMARY);
        if (icon != null) {
            lblTitle.setIcon(new VectorIcon(icon, 15, BRAND_NAVY));
            lblTitle.setIconTextGap(7);
        }
        header.add(lblTitle, "wrap");

        if (subtitle != null && !subtitle.isEmpty()) {
            JLabel lblSub = new JLabel(subtitle);
            lblSub.setFont(uiFont(Font.PLAIN, 11));
            lblSub.setForeground(TEXT_MUTED);
            header.add(lblSub);
        }

        card.add(header, "growx, wrap");
        card.add(body, "grow");
        return card;
    }

    // =========================================================================
    // VISUAL SMART CARD (Gradient Fintech Navy + Gold EMV Chip + NFC Waves)
    // =========================================================================

    public static class GradientCardPanel extends JPanel {
        public GradientCardPanel(LayoutManager layout) {
            super(layout);
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            int w = getWidth();
            int h = getHeight();
            Shape cardShape = new RoundRectangle2D.Double(0, 0, w - 1, h - 1, 18, 18);

            // Gradient nen the: Deep Navy -> Royal Indigo
            GradientPaint gp = new GradientPaint(0, 0, BRAND_NAVY_DARK, w, h, BRAND_NAVY);
            g2.setPaint(gp);
            g2.fill(cardShape);

            // Họa tiết hình học sân bóng tinh tế (clip trong thẻ)
            g2.setClip(cardShape);
            g2.setColor(new Color(255, 255, 255, 16));
            g2.fill(new Ellipse2D.Double(w - 110, -45, 160, 160));
            g2.setColor(new Color(52, 211, 153, 20));
            g2.fill(new Ellipse2D.Double(-40, h - 90, 150, 150));

            // Đường tròn trung tâm sân bóng mờ
            g2.setColor(new Color(255, 255, 255, 22));
            g2.setStroke(new BasicStroke(1.2f));
            g2.draw(new Ellipse2D.Double(w - 86, h - 86, 110, 110));

            // Chip EMV ánh vàng kim (góc phải trên)
            int chipX = w - 58;
            int chipY = 18;
            GradientPaint chipGrad = new GradientPaint(chipX, chipY, new Color(0xFDE68A), chipX + 38, chipY + 28, new Color(0xD97706));
            g2.setPaint(chipGrad);
            g2.fill(new RoundRectangle2D.Double(chipX, chipY, 38, 28, 6, 6));
            g2.setColor(new Color(0x92400E));
            g2.setStroke(new BasicStroke(0.9f));
            g2.draw(new RoundRectangle2D.Double(chipX, chipY, 38, 28, 6, 6));
            g2.drawLine(chipX + 12, chipY, chipX + 12, chipY + 28);
            g2.drawLine(chipX + 26, chipY, chipX + 26, chipY + 28);
            g2.drawLine(chipX, chipY + 14, chipX + 38, chipY + 14);

            // Sóng NFC Contactless bên cạnh chip
            g2.setColor(new Color(255, 255, 255, 175));
            g2.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int nfcX = chipX - 24;
            int nfcY = chipY + 5;
            g2.draw(new Arc2D.Double(nfcX, nfcY + 4, 8, 10, -45, 90, Arc2D.OPEN));
            g2.draw(new Arc2D.Double(nfcX + 3, nfcY + 1, 11, 16, -45, 90, Arc2D.OPEN));
            g2.draw(new Arc2D.Double(nfcX + 6, nfcY - 2, 14, 22, -45, 90, Arc2D.OPEN));

            // Viền sáng tinh tế
            g2.setClip(null);
            g2.setColor(new Color(255, 255, 255, 45));
            g2.setStroke(new BasicStroke(1f));
            g2.draw(cardShape);

            g2.dispose();
            super.paintComponent(g);
        }
    }

    // =========================================================================
    // STATUS PILL BADGE (Tinted pill + colored dot + high-contrast text)
    // =========================================================================

    public static class StatusPill extends JPanel {
        private final JLabel label;
        private Color pillBg;
        private Color dotColor;
        private Color borderColor;

        public StatusPill(String text, Color pillBg, Color dotColor, Color textColor) {
            super(new FlowLayout(FlowLayout.CENTER, 0, 0));
            setOpaque(false);
            setBorder(new EmptyBorder(5, 12, 5, 12));
            this.pillBg = pillBg;
            this.dotColor = dotColor;
            this.borderColor = new Color(dotColor.getRed(), dotColor.getGreen(), dotColor.getBlue(), 75);

            label = new JLabel(text) {
                @Override
                public Dimension getPreferredSize() {
                    Dimension d = super.getPreferredSize();
                    return new Dimension(d.width + 12, d.height);
                }
            };
            label.setFont(uiFont(Font.BOLD, 11));
            label.setForeground(textColor);
            label.setIcon(new StatusDotIcon(dotColor));
            label.setIconTextGap(6);
            add(label);
        }

        public void updateState(String text, Color pillBg, Color dotColor, Color textColor) {
            this.pillBg = pillBg;
            this.dotColor = dotColor;
            this.borderColor = new Color(dotColor.getRed(), dotColor.getGreen(), dotColor.getBlue(), 80);
            label.setText(text);
            label.setForeground(textColor);
            label.setIcon(new StatusDotIcon(dotColor));
            revalidate();
            if (getParent() != null) {
                getParent().revalidate();
                getParent().repaint();
            }
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int h = getHeight();
            Shape pill = new RoundRectangle2D.Double(0.5, 0.5, getWidth() - 1.0, h - 1.0, h, h);
            g2.setColor(pillBg);
            g2.fill(pill);
            g2.setColor(borderColor);
            g2.draw(pill);
            g2.dispose();
            super.paintComponent(g);
        }

        private static class StatusDotIcon implements Icon {
            private final Color color;
            StatusDotIcon(Color color) { this.color = color; }
            @Override public int getIconWidth() { return 8; }
            @Override public int getIconHeight() { return 8; }
            @Override public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(color);
                g2.fillOval(x, y, 8, 8);
                g2.dispose();
            }
        }
    }

    // =========================================================================
    // REWARD LIST CARD RENDERER (Tab 4)
    // =========================================================================

    public static class RewardCardRenderer extends JPanel implements ListCellRenderer<CardModels.RewardItem> {
        private final JLabel lblName = new JLabel();
        private final JLabel lblDesc = new JLabel();
        private final JLabel lblPoints = new JLabel();
        private boolean selected;

        public RewardCardRenderer() {
            super(new MigLayout("insets 10 14 10 14, fillx", "[grow, fill][right]", "[][]"));
            setOpaque(false);

            lblName.setFont(uiFont(Font.BOLD, 13));
            lblName.setForeground(TEXT_PRIMARY);
            lblName.setIcon(new VectorIcon(IconType.GIFT, 16, VIOLET));
            lblName.setIconTextGap(8);

            lblDesc.setFont(uiFont(Font.PLAIN, 12));
            lblDesc.setForeground(TEXT_MUTED);

            lblPoints.setFont(uiFont(Font.BOLD, 12));
            lblPoints.setForeground(VIOLET);
            lblPoints.setOpaque(true);
            lblPoints.setBackground(new Color(0xF5F3FF));
            lblPoints.setBorder(new EmptyBorder(4, 10, 4, 10));

            add(lblName);
            add(lblPoints, "spany 2, aligny center, wrap");
            add(lblDesc, "gapleft 24");
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends CardModels.RewardItem> list,
                                                      CardModels.RewardItem value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            this.selected = isSelected;
            lblName.setText(value.name);
            lblDesc.setText(value.description == null || value.description.isEmpty() ? "Đổi trực tiếp tại quầy POS" : value.description);
            lblPoints.setText(value.pointsCost + " điểm");
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Shape card = new RoundRectangle2D.Double(4, 3, getWidth() - 8, getHeight() - 6, 10, 10);
            g2.setColor(selected ? new Color(0xF5F3FF) : Color.WHITE);
            g2.fill(card);
            g2.setColor(selected ? VIOLET : BORDER_SUBTLE);
            g2.setStroke(new BasicStroke(selected ? 1.5f : 1f));
            g2.draw(card);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    // =========================================================================
    // AVATAR PREVIEW COMPONENT (Circular or Rounded Square with User Placeholder)
    // =========================================================================

    public static class AvatarView extends JComponent {
        private final int size;
        private final int radius; // <= 0 => circle
        private final Color bgColor;
        private final Color borderColor;
        private final Color placeholderColor;
        private BufferedImage image;

        public AvatarView(int size, int radius, Color bgColor, Color borderColor, Color placeholderColor) {
            this.size = size;
            this.radius = radius;
            this.bgColor = bgColor;
            this.borderColor = borderColor;
            this.placeholderColor = placeholderColor;
            Dimension d = new Dimension(size, size);
            setPreferredSize(d);
            setMinimumSize(d);
            setMaximumSize(d);
            setOpaque(false);
        }

        public void setAvatarBytes(byte[] jpegBytes) {
            if (jpegBytes == null || jpegBytes.length == 0) {
                this.image = null;
            } else {
                try {
                    this.image = ImageIO.read(new ByteArrayInputStream(jpegBytes));
                } catch (Exception ignored) {
                    this.image = null;
                }
            }
            repaint();
        }

        public void clearAvatar() {
            this.image = null;
            repaint();
        }

        public boolean hasImage() {
            return this.image != null;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);

            int w = getWidth();
            int h = getHeight();
            Shape shape = (radius <= 0)
                    ? new Ellipse2D.Double(1, 1, w - 2.0, h - 2.0)
                    : new RoundRectangle2D.Double(1, 1, w - 2.0, h - 2.0, radius, radius);

            g2.setColor(bgColor);
            g2.fill(shape);

            if (image != null) {
                Shape oldClip = g2.getClip();
                g2.setClip(shape);
                g2.drawImage(image, 1, 1, w - 2, h - 2, null);
                g2.setClip(oldClip);
            } else {
                int iconSize = Math.max(18, Math.round(size * 0.44f));
                VectorIcon placeholder = new VectorIcon(IconType.USER, iconSize, placeholderColor);
                placeholder.paintIcon(this, g2, (w - iconSize) / 2, (h - iconSize) / 2);
            }

            if (borderColor != null) {
                g2.setColor(borderColor);
                g2.setStroke(new BasicStroke(1.5f));
                g2.draw(shape);
            }
            g2.dispose();
        }
    }

    // =========================================================================
    // CRISP GRAPHICS2D VECTOR ICONS (Zero emojis, consistent 15-16px sizing)
    // =========================================================================

    public enum IconType {
        CARD, KEY, EJECT, CLOUD, REFRESH, USER, USERS, WALLET, CALENDAR, GIFT, SHIELD, LOCK, UNLOCK, SEARCH, TERMINAL, SAVE, DOWNLOAD, PLUS, IMAGE, EDIT
    }

    public static class VectorIcon implements Icon {
        private final IconType type;
        private final int size;
        private final Color color;

        public VectorIcon(IconType type, int size, Color color) {
            this.type = type;
            this.size = size;
            this.color = color;
        }

        @Override public int getIconWidth() { return size; }
        @Override public int getIconHeight() { return size; }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.translate(x, y);
            double scale = size / 16.0;
            g2.scale(scale, scale);
            g2.setColor(color);
            g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

            switch (type) {
                case CARD:
                    g2.draw(new RoundRectangle2D.Double(1.5, 3, 13, 10, 2.5, 2.5));
                    g2.draw(new Line2D.Double(2, 6, 14, 6));
                    g2.draw(new Line2D.Double(4, 10, 7, 10));
                    break;
                case KEY:
                    g2.draw(new Ellipse2D.Double(2, 5, 5.5, 5.5));
                    g2.draw(new Line2D.Double(7.5, 8, 14, 8));
                    g2.draw(new Line2D.Double(12, 8, 12, 10.5));
                    g2.draw(new Line2D.Double(14, 8, 14, 10));
                    break;
                case EJECT:
                    Path2D tri = new Path2D.Double();
                    tri.moveTo(8, 3);
                    tri.lineTo(13, 9.5);
                    tri.lineTo(3, 9.5);
                    tri.closePath();
                    g2.draw(tri);
                    g2.draw(new Line2D.Double(3, 12.5, 13, 12.5));
                    break;
                case CLOUD:
                    g2.draw(new Arc2D.Double(2, 6.5, 5, 5, 90, 180, Arc2D.OPEN));
                    g2.draw(new Arc2D.Double(5, 3.5, 6.5, 6.5, 0, 180, Arc2D.OPEN));
                    g2.draw(new Arc2D.Double(9.5, 6.5, 4.5, 5, -90, 180, Arc2D.OPEN));
                    g2.draw(new Line2D.Double(4.5, 11.5, 11.5, 11.5));
                    break;
                case REFRESH:
                    g2.draw(new Arc2D.Double(2.5, 2.5, 11, 11, 35, 285, Arc2D.OPEN));
                    g2.draw(new Line2D.Double(11.5, 2.5, 13.5, 5.5));
                    g2.draw(new Line2D.Double(10.5, 5.8, 13.5, 5.5));
                    break;
                case USER:
                    g2.draw(new Ellipse2D.Double(5.2, 2, 5.6, 5.6));
                    g2.draw(new Arc2D.Double(2.5, 9, 11, 8, 0, 180, Arc2D.OPEN));
                    break;
                case USERS:
                    g2.draw(new Ellipse2D.Double(3.5, 2.5, 4.5, 4.5));
                    g2.draw(new Arc2D.Double(1.2, 8.5, 9, 7, 0, 180, Arc2D.OPEN));
                    g2.draw(new Ellipse2D.Double(9, 3.2, 3.8, 3.8));
                    g2.draw(new Arc2D.Double(8.2, 8.8, 6.8, 6.2, 0, 130, Arc2D.OPEN));
                    break;
                case WALLET:
                    g2.draw(new RoundRectangle2D.Double(2, 3.5, 12, 9.5, 2.5, 2.5));
                    g2.draw(new RoundRectangle2D.Double(9.5, 7, 4.5, 3, 1.2, 1.2));
                    break;
                case CALENDAR:
                    g2.draw(new RoundRectangle2D.Double(2, 3, 12, 11, 2, 2));
                    g2.draw(new Line2D.Double(2, 6.5, 14, 6.5));
                    g2.draw(new Line2D.Double(5.5, 1.5, 5.5, 4));
                    g2.draw(new Line2D.Double(10.5, 1.5, 10.5, 4));
                    break;
                case GIFT:
                    g2.draw(new RoundRectangle2D.Double(2, 6, 12, 8, 1.5, 1.5));
                    g2.draw(new Line2D.Double(8, 6, 8, 14));
                    g2.draw(new Line2D.Double(2, 9.2, 14, 9.2));
                    g2.draw(new Ellipse2D.Double(4.5, 2.5, 3.5, 3.5));
                    g2.draw(new Ellipse2D.Double(8, 2.5, 3.5, 3.5));
                    break;
                case SHIELD:
                    Path2D sh = new Path2D.Double();
                    sh.moveTo(8, 1.8);
                    sh.lineTo(13.2, 4);
                    sh.lineTo(13.2, 8.2);
                    sh.quadTo(13.2, 12, 8, 14.2);
                    sh.quadTo(2.8, 12, 2.8, 8.2);
                    sh.lineTo(2.8, 4);
                    sh.closePath();
                    g2.draw(sh);
                    break;
                case LOCK:
                    g2.draw(new RoundRectangle2D.Double(3, 7, 10, 7, 2, 2));
                    g2.draw(new Arc2D.Double(5, 2.5, 6, 6, 0, 180, Arc2D.OPEN));
                    break;
                case UNLOCK:
                    g2.draw(new RoundRectangle2D.Double(3, 7, 10, 7, 2, 2));
                    g2.draw(new Arc2D.Double(5, 2.5, 6, 6, 20, 160, Arc2D.OPEN));
                    break;
                case PLUS:
                    g2.draw(new Line2D.Double(8, 3, 8, 13));
                    g2.draw(new Line2D.Double(3, 8, 13, 8));
                    break;
                case IMAGE:
                    g2.draw(new RoundRectangle2D.Double(1.8, 2.5, 12.4, 11, 2, 2));
                    g2.draw(new Ellipse2D.Double(4.5, 5, 2.2, 2.2));
                    Path2D mt = new Path2D.Double();
                    mt.moveTo(2.5, 12);
                    mt.lineTo(6.2, 8.5);
                    mt.lineTo(9, 11);
                    mt.lineTo(11.3, 8.8);
                    mt.lineTo(13.8, 12);
                    g2.draw(mt);
                    break;
                case SEARCH:
                    g2.draw(new Ellipse2D.Double(2.5, 2.5, 8.5, 8.5));
                    g2.draw(new Line2D.Double(10, 10, 13.5, 13.5));
                    break;
                case TERMINAL:
                    g2.draw(new RoundRectangle2D.Double(1.5, 2.5, 13, 11, 2, 2));
                    g2.draw(new Line2D.Double(4.5, 6.5, 7, 8.5));
                    g2.draw(new Line2D.Double(7, 8.5, 4.5, 10.5));
                    g2.draw(new Line2D.Double(8.5, 10.5, 11.5, 10.5));
                    break;
                case SAVE:
                    g2.draw(new RoundRectangle2D.Double(2, 2, 12, 12, 2, 2));
                    g2.draw(new Rectangle2D.Double(5, 2, 6, 4));
                    g2.draw(new Rectangle2D.Double(4.5, 9, 7, 5));
                    break;
                case DOWNLOAD:
                    g2.draw(new Line2D.Double(8, 2.5, 8, 10.5));
                    g2.draw(new Line2D.Double(5, 8, 8, 11));
                    g2.draw(new Line2D.Double(11, 8, 8, 11));
                    g2.draw(new Line2D.Double(3, 13.5, 13, 13.5));
                    break;
                case EDIT:
                    Path2D pen = new Path2D.Double();
                    pen.moveTo(10.8, 2.4);
                    pen.lineTo(13.6, 5.2);
                    pen.lineTo(5.6, 13.2);
                    pen.lineTo(2.4, 13.6);
                    pen.lineTo(2.8, 10.4);
                    pen.closePath();
                    g2.draw(pen);
                    g2.draw(new Line2D.Double(9.2, 4.0, 12.0, 6.8));
                    break;
            }
            g2.dispose();
        }
    }
}
