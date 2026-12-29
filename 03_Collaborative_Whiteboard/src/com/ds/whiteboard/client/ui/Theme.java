package com.ds.whiteboard.client.ui;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JToggleButton;
import javax.swing.UIManager;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

/**
 * Tactile Drafting Studio (Excalidraw / Figma light) visual system for the
 * Collaborative Whiteboard. Pure white tool rails, crisp 1px hairlines, and
 * Studio Indigo active tool selection so the drawing canvas stays the focus.
 */
public final class Theme {

    public static final String FONT_FAMILY = "Segoe UI";
    public static final String FONT_MONO = "Consolas";

    public static final Color INK = new Color(0x18, 0x18, 0x1B);
    public static final Color NAVY = INK;                                  // Unified crisp ink
    public static final Color NAVY_DARK = new Color(0x09, 0x09, 0x0B);
    public static final Color INDIGO = new Color(0x4F, 0x46, 0xE5);        // Studio Indigo primary
    public static final Color INDIGO_SOFT = new Color(0xEE, 0xF2, 0xFF);
    public static final Color BLUE = INDIGO;
    public static final Color BLUE_LIGHT = INDIGO_SOFT;

    public static final Color BG_APP = new Color(0xF4, 0xF5, 0xF7);
    public static final Color BG_CARD = Color.WHITE;
    public static final Color BORDER = new Color(0xE2, 0xE5, 0xEB);
    public static final Color BORDER_STRONG = new Color(0xC9, 0xCE, 0xD8);
    public static final Color TEXT_MAIN = INK;
    public static final Color TEXT_MUTED = new Color(0x64, 0x6A, 0x73);

    public static final Color GREEN = new Color(0x15, 0x80, 0x3D);
    public static final Color GREEN_BG = new Color(0xE6, 0xF6, 0xEC);
    public static final Color AMBER = new Color(0xB4, 0x53, 0x09);
    public static final Color AMBER_BG = new Color(0xFE, 0xF3, 0xC7);
    public static final Color RED = new Color(0xDC, 0x26, 0x26);
    public static final Color RED_BG = new Color(0xFE, 0xE2, 0xE2);

    public static final Font FONT_TITLE = new Font(FONT_FAMILY, Font.BOLD, 16);
    public static final Font FONT_HEADING = new Font(FONT_FAMILY, Font.BOLD, 13);
    public static final Font FONT_BODY = new Font(FONT_FAMILY, Font.PLAIN, 13);
    public static final Font FONT_SMALL = new Font(FONT_FAMILY, Font.PLAIN, 11);

    private Theme() {
    }

    public static void applySystemLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
        } catch (Exception ignored) {
        }
        UIManager.put("Table.focusCellHighlightBorder", BorderFactory.createEmptyBorder());
    }

    public static JButton createPrimaryButton(String text) {
        return createButton(text, INDIGO, Color.WHITE);
    }

    public static JButton createGhostButton(String text) {
        return createButton(text, Color.WHITE, INK);
    }

    public static JButton createDangerGhostButton(String text) {
        return createButton(text, Color.WHITE, RED);
    }

    public static JButton createButton(String text, Color bg, Color fg) {
        JButton btn = new JButton(text) {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color fill = getBackground();
                Color textCol = getForeground();
                boolean isGhost = fill.equals(Color.WHITE) || fill.equals(BG_APP);
                Color stroke = isGhost
                        ? (textCol.equals(RED) ? new Color(0xF0, 0xC4, 0xC4) : BORDER_STRONG)
                        : fill;
                if (!isEnabled()) {
                    fill = new Color(0xEC, 0xEE, 0xF2);
                    textCol = new Color(0x9C, 0xA3, 0xAF);
                    stroke = BORDER;
                } else if (getModel().isPressed()) {
                    fill = darken(fill, 14);
                } else if (getModel().isRollover()) {
                    fill = isGhost ? new Color(0xF5, 0xF6, 0xF9) : darken(fill, 8);
                }
                g2.setColor(fill);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 7, 7);
                g2.setColor(stroke);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 7, 7);

                g2.setColor(textCol);
                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                int tx = (getWidth() - fm.stringWidth(getText())) / 2;
                int ty = (getHeight() + fm.getAscent() - fm.getDescent()) / 2;
                g2.drawString(getText(), tx, ty);
                g2.dispose();
            }
        };
        boolean isGhost = bg.equals(Color.WHITE) || bg.equals(BG_APP);
        btn.setFont(new Font(FONT_FAMILY, isGhost ? Font.PLAIN : Font.BOLD, 12));
        btn.setBackground(bg);
        btn.setForeground(fg);
        btn.setFocusPainted(false);
        btn.setOpaque(false);
        btn.setContentAreaFilled(false);
        btn.setBorderPainted(false);
        btn.setRolloverEnabled(true);
        btn.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return btn;
    }

    public static JButton createSwatchButton(Color swatchColor) {
        JButton btn = new JButton() {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                boolean selected = Boolean.TRUE.equals(getClientProperty("selectedSwatch"));
                int pad = selected ? 3 : 2;
                g2.setColor(getBackground());
                g2.fillOval(pad, pad, getWidth() - pad * 2 - 1, getHeight() - pad * 2 - 1);
                if (selected) {
                    g2.setColor(INDIGO);
                    g2.drawOval(0, 0, getWidth() - 1, getHeight() - 1);
                } else {
                    g2.setColor(BORDER_STRONG);
                    g2.drawOval(pad, pad, getWidth() - pad * 2 - 1, getHeight() - pad * 2 - 1);
                }
                g2.dispose();
            }
        };
        btn.setBackground(swatchColor);
        btn.setFocusPainted(false);
        btn.setOpaque(false);
        btn.setContentAreaFilled(false);
        btn.setBorderPainted(false);
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return btn;
    }

    public static JToggleButton createToolButton(String text) {
        JToggleButton btn = new JToggleButton(text) {
            private static final long serialVersionUID = 1L;

            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Color fill = isSelected() ? INDIGO : (getModel().isRollover() ? INDIGO_SOFT : Color.WHITE);
                Color stroke = isSelected() ? INDIGO : BORDER;
                g2.setColor(fill);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 7, 7);
                g2.setColor(stroke);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 7, 7);

                g2.setColor(isSelected() ? Color.WHITE : TEXT_MAIN);
                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                int tx = (getWidth() - fm.stringWidth(getText())) / 2;
                int ty = (getHeight() + fm.getAscent() - fm.getDescent()) / 2;
                g2.drawString(getText(), tx, ty);
                g2.dispose();
            }
        };
        btn.setFont(new Font(FONT_FAMILY, Font.BOLD, 11));
        btn.setFocusPainted(false);
        btn.setOpaque(false);
        btn.setContentAreaFilled(false);
        btn.setBorderPainted(false);
        btn.setRolloverEnabled(true);
        btn.setForeground(TEXT_MAIN);
        btn.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return btn;
    }

    private static Color darken(Color c, int delta) {
        return new Color(
                Math.max(0, c.getRed() - delta),
                Math.max(0, c.getGreen() - delta),
                Math.max(0, c.getBlue() - delta));
    }
}
