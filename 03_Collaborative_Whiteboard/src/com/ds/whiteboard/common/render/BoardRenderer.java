package com.ds.whiteboard.common.render;

import com.ds.whiteboard.common.model.DrawOp;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;

/**
 * Draws vector ops with Java2D. Shared by the live canvas, PNG export and the headless
 * self-test, so what you see on screen is exactly what gets saved.
 */
public final class BoardRenderer {

    public static final String FONT_FAMILY = "Segoe UI";
    private static final Graphics2D METRICS;

    static {
        BufferedImage img = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
        METRICS = img.createGraphics();
        configure(METRICS);
    }

    private BoardRenderer() {
    }

    public static void configure(Graphics2D g) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
    }

    public static Color parseColor(String hex) {
        try {
            return new Color(Integer.parseInt(hex.substring(1), 16));
        } catch (RuntimeException e) {
            return Color.BLACK;
        }
    }

    public static String toHex(Color c) {
        return String.format("#%02X%02X%02X", c.getRed(), c.getGreen(), c.getBlue());
    }

    public static Font fontFor(DrawOp op) {
        return new Font(FONT_FAMILY, Font.PLAIN, Math.max(8, op.getFontSize()));
    }

    public static void drawOps(Graphics2D g, Collection<DrawOp> ops) {
        for (DrawOp op : ops) {
            if (!op.isDeleted()) {
                drawOp(g, op, 1f);
            }
        }
    }

    public static void drawOp(Graphics2D g, DrawOp op, float alpha) {
        if (op.pointCount() == 0) {
            return;
        }
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            configure(g2);
            if (alpha < 1f) {
                g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, alpha));
            }
            g2.setColor(parseColor(op.getColor()));
            g2.setStroke(new BasicStroke(op.getStroke(), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            switch (op.getType()) {
                case PEN -> {
                    if (op.pointCount() == 1) {
                        double r = Math.max(1.5, op.getStroke() / 2.0);
                        g2.fill(new Ellipse2D.Double(op.x(0) - r, op.y(0) - r, r * 2, r * 2));
                    } else {
                        g2.draw(polyline(op));
                    }
                }
                case LINE -> {
                    if (op.pointCount() >= 2) g2.draw(line(op));
                }
                case ARROW -> {
                    if (op.pointCount() >= 2) {
                        g2.draw(line(op));
                        g2.fill(arrowHead(op));
                    }
                }
                case RECT -> {
                    if (op.pointCount() >= 2) g2.draw(rect(op));
                }
                case ELLIPSE -> {
                    if (op.pointCount() >= 2) {
                        Rectangle2D r = rect(op);
                        g2.draw(new Ellipse2D.Double(r.getX(), r.getY(), r.getWidth(), r.getHeight()));
                    }
                }
                case CLOUD -> {
                    if (op.pointCount() >= 2) g2.draw(cloudShape(rect(op)));
                }
                case TEXT -> drawText(g2, op);
                default -> {
                }
            }
        } finally {
            g2.dispose();
        }
    }

    private static Path2D polyline(DrawOp op) {
        Path2D.Double p = new Path2D.Double();
        p.moveTo(op.x(0), op.y(0));
        for (int i = 1; i < op.pointCount(); i++) {
            p.lineTo(op.x(i), op.y(i));
        }
        return p;
    }

    private static Line2D line(DrawOp op) {
        return new Line2D.Double(op.x(0), op.y(0), op.x(1), op.y(1));
    }

    private static Rectangle2D rect(DrawOp op) {
        double x0 = Math.min(op.x(0), op.x(1));
        double y0 = Math.min(op.y(0), op.y(1));
        double x1 = Math.max(op.x(0), op.x(1));
        double y1 = Math.max(op.y(0), op.y(1));
        return new Rectangle2D.Double(x0, y0, x1 - x0, y1 - y0);
    }

    private static Shape arrowHead(DrawOp op) {
        double x0 = op.x(0), y0 = op.y(0), x1 = op.x(1), y1 = op.y(1);
        double angle = Math.atan2(y1 - y0, x1 - x0);
        double size = 10 + op.getStroke() * 2.5;
        double spread = Math.toRadians(26);
        Path2D.Double head = new Path2D.Double();
        head.moveTo(x1, y1);
        head.lineTo(x1 - size * Math.cos(angle - spread), y1 - size * Math.sin(angle - spread));
        head.lineTo(x1 - size * Math.cos(angle + spread), y1 - size * Math.sin(angle + spread));
        head.closePath();
        return head;
    }

    /** A cartoon cloud built from overlapping ellipses (handy for "Internet" in network diagrams). */
    public static Shape cloudShape(Rectangle2D r) {
        double x = r.getX(), y = r.getY(), w = r.getWidth(), h = r.getHeight();
        if (w < 12 || h < 12) {
            return new Ellipse2D.Double(x, y, w, h);
        }
        Area a = new Area(new Ellipse2D.Double(x + w * 0.08, y + h * 0.38, w * 0.84, h * 0.60));
        a.add(new Area(new Ellipse2D.Double(x, y + h * 0.30, w * 0.42, h * 0.55)));
        a.add(new Area(new Ellipse2D.Double(x + w * 0.18, y + h * 0.05, w * 0.42, h * 0.62)));
        a.add(new Area(new Ellipse2D.Double(x + w * 0.45, y, w * 0.38, h * 0.58)));
        a.add(new Area(new Ellipse2D.Double(x + w * 0.60, y + h * 0.25, w * 0.40, h * 0.55)));
        return a;
    }

    private static String[] lines(DrawOp op) {
        return op.getText() == null ? new String[0] : op.getText().split("\n", -1);
    }

    private static void drawText(Graphics2D g, DrawOp op) {
        g.setFont(fontFor(op));
        FontMetrics fm = g.getFontMetrics();
        int y = op.y(0) + fm.getAscent();
        for (String line : lines(op)) {
            g.drawString(line, op.x(0), y);
            y += fm.getHeight();
        }
    }

    public static Rectangle2D textBounds(DrawOp op) {
        FontMetrics fm;
        synchronized (METRICS) {
            fm = METRICS.getFontMetrics(fontFor(op));
        }
        String[] ls = lines(op);
        int w = 0;
        for (String line : ls) {
            w = Math.max(w, fm.stringWidth(line));
        }
        int h = Math.max(1, ls.length) * fm.getHeight();
        return new Rectangle2D.Double(op.x(0), op.y(0), Math.max(w, 4), h);
    }

    private static Rectangle2D grow(Rectangle2D r, double by) {
        return new Rectangle2D.Double(r.getX() - by, r.getY() - by, r.getWidth() + 2 * by, r.getHeight() + 2 * by);
    }

    /** Area that counts as "touching" this shape — used by the Select and Eraser tools. */
    public static Shape hitShape(DrawOp op) {
        if (op.pointCount() == 0) {
            return new Rectangle2D.Double();
        }
        float tolerance = op.getStroke() + 8f;
        BasicStroke fat = new BasicStroke(tolerance, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
        return switch (op.getType()) {
            case PEN -> op.pointCount() == 1
                    ? new Ellipse2D.Double(op.x(0) - tolerance, op.y(0) - tolerance, tolerance * 2, tolerance * 2)
                    : fat.createStrokedShape(polyline(op));
            case LINE, ARROW -> op.pointCount() >= 2 ? fat.createStrokedShape(line(op)) : new Rectangle2D.Double();
            case RECT, ELLIPSE, CLOUD -> op.pointCount() >= 2 ? grow(rect(op), tolerance / 2.0) : new Rectangle2D.Double();
            case TEXT -> grow(textBounds(op), 4);
            default -> new Rectangle2D.Double();
        };
    }

    public static Rectangle2D bounds(DrawOp op) {
        return hitShape(op).getBounds2D();
    }

    public static Rectangle2D contentBounds(Collection<DrawOp> ops) {
        Rectangle2D union = null;
        for (DrawOp op : ops) {
            if (op.isDeleted() || op.pointCount() == 0) {
                continue;
            }
            Rectangle2D b = bounds(op);
            union = union == null ? b : union.createUnion(b);
        }
        return union;
    }

    /** Renders all live ops onto a white image cropped to the drawing (with padding). */
    public static BufferedImage renderBoard(Collection<DrawOp> ops, int minWidth, int minHeight) {
        List<DrawOp> active = ops.stream()
                .filter(o -> !o.isDeleted())
                .sorted(Comparator.comparingLong(DrawOp::getId))
                .toList();
        Rectangle2D cb = contentBounds(active);
        int pad = 40;
        double ox = 0;
        double oy = 0;
        int w = minWidth;
        int h = minHeight;
        if (cb != null) {
            ox = cb.getX() - pad;
            oy = cb.getY() - pad;
            w = (int) Math.ceil(Math.max(minWidth, cb.getWidth() + 2 * pad));
            h = (int) Math.ceil(Math.max(minHeight, cb.getHeight() + 2 * pad));
        }
        w = Math.min(w, 8000);
        h = Math.min(h, 8000);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        configure(g);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.translate(-ox, -oy);
        drawOps(g, active);
        g.dispose();
        return img;
    }
}
