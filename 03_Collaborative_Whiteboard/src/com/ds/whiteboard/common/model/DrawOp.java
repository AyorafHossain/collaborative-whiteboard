package com.ds.whiteboard.common.model;

import com.ds.whiteboard.common.protocol.MapUtil;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One immutable vector drawing operation (a stroke, shape or text label).
 *
 * The board is EVENT-SOURCED: the server keeps an ordered log of these ops, and every
 * client renders them sorted by {@code id}. The id is assigned by the server's single
 * per-room sequencer, which gives all participants the same total order (same z-order).
 *
 * Points are stored flat: [x0, y0, x1, y1, ...].
 *   PEN   : 1..4000 points          TEXT : 1 anchor point (top-left) + text
 *   shapes: exactly 2 points (start corner, end corner)
 */
public final class DrawOp {

    public static final int MAX_POINTS = 4000;
    public static final int MAX_TEXT = 500;
    private static final Pattern HEX_COLOR = Pattern.compile("#[0-9a-fA-F]{6}");

    private final long id;
    private final String author;
    private final ToolType type;
    private final int[] pts;
    private final String color;
    private final float stroke;
    private final String text;
    private final int fontSize;
    private final boolean deleted;
    private final long createdAt;

    public DrawOp(long id, String author, ToolType type, int[] pts, String color, float stroke,
                  String text, int fontSize, boolean deleted, long createdAt) {
        this.id = id;
        this.author = author == null ? "" : author;
        this.type = Objects.requireNonNull(type, "type");
        this.pts = pts == null ? new int[0] : pts.clone();
        this.color = color == null ? "#000000" : color;
        this.stroke = stroke;
        this.text = text;
        this.fontSize = fontSize;
        this.deleted = deleted;
        this.createdAt = createdAt;
    }

    /** A not-yet-committed shape being drawn locally (id 0). */
    public static DrawOp draft(ToolType type, String color, float stroke) {
        return new DrawOp(0, "", type, new int[0], color, stroke, null, 18, false, 0);
    }

    // ---- getters ----
    public long getId() { return id; }
    public String getAuthor() { return author; }
    public ToolType getType() { return type; }
    public String getColor() { return color; }
    public float getStroke() { return stroke; }
    public String getText() { return text; }
    public int getFontSize() { return fontSize; }
    public boolean isDeleted() { return deleted; }
    public long getCreatedAt() { return createdAt; }
    public int pointCount() { return pts.length / 2; }
    public int x(int i) { return pts[2 * i]; }
    public int y(int i) { return pts[2 * i + 1]; }
    public int[] points() { return pts.clone(); }

    // ---- copy-on-write helpers ----
    public DrawOp withPoints(int[] newPts) {
        return new DrawOp(id, author, type, newPts, color, stroke, text, fontSize, deleted, createdAt);
    }

    public DrawOp withText(String newText, int newFontSize) {
        return new DrawOp(id, author, type, pts, color, stroke, newText, newFontSize, deleted, createdAt);
    }

    public DrawOp withId(long newId, String newAuthor, long newCreatedAt) {
        return new DrawOp(newId, newAuthor, type, pts, color, stroke, text, fontSize, deleted, newCreatedAt);
    }

    public DrawOp withDeleted(boolean newDeleted) {
        return new DrawOp(id, author, type, pts, color, stroke, text, fontSize, newDeleted, createdAt);
    }

    public DrawOp translated(int dx, int dy) {
        int[] moved = pts.clone();
        for (int i = 0; i < moved.length; i += 2) {
            moved[i] += dx;
            moved[i + 1] += dy;
        }
        return withPoints(moved);
    }

    /** Server-side validation. Returns a friendly problem description, or null when valid. */
    public String validate() {
        if (!type.isDrawable()) {
            return "Unsupported tool type: " + type;
        }
        if (pts.length % 2 != 0) {
            return "Point list must contain x,y pairs.";
        }
        for (int v : pts) {
            if (v < -20000 || v > 20000) {
                return "Coordinates are out of range.";
            }
        }
        switch (type) {
            case PEN -> {
                if (pts.length < 2 || pts.length > MAX_POINTS * 2) {
                    return "A pen stroke needs 1 to " + MAX_POINTS + " points.";
                }
            }
            case TEXT -> {
                if (pts.length != 2) {
                    return "Text needs exactly one anchor point.";
                }
                if (text == null || text.isBlank()) {
                    return "Text cannot be empty.";
                }
                if (text.length() > MAX_TEXT) {
                    return "Text is too long (max " + MAX_TEXT + " characters).";
                }
                if (fontSize < 8 || fontSize > 96) {
                    return "Font size must be between 8 and 96.";
                }
            }
            default -> {
                if (pts.length != 4) {
                    return "Shapes need exactly two corner points.";
                }
            }
        }
        if (!HEX_COLOR.matcher(color).matches()) {
            return "Color must look like #RRGGBB.";
        }
        if (!(stroke >= 1f && stroke <= 40f)) {
            return "Stroke width must be between 1 and 40.";
        }
        return null;
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("author", author);
        m.put("type", type.name());
        List<Integer> list = new ArrayList<>(pts.length);
        for (int v : pts) {
            list.add(v);
        }
        m.put("pts", list);
        m.put("color", color);
        m.put("stroke", (double) stroke);
        if (text != null) {
            m.put("text", text);
            m.put("fontSize", fontSize);
        }
        m.put("deleted", deleted);
        m.put("createdAt", createdAt);
        return m;
    }

    public static DrawOp fromMap(Map<String, Object> m) {
        if (m == null) {
            throw new IllegalArgumentException("Missing drawing operation.");
        }
        ToolType type;
        try {
            type = ToolType.valueOf(String.valueOf(m.get("type")).trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unknown tool type: " + m.get("type"));
        }
        int[] pts = new int[0];
        Object raw = m.get("pts");
        if (raw instanceof List<?> list) {
            if (list.size() > MAX_POINTS * 2 + 2) {
                throw new IllegalArgumentException("Too many points.");
            }
            pts = new int[list.size()];
            for (int i = 0; i < list.size(); i++) {
                if (!(list.get(i) instanceof Number n)) {
                    throw new IllegalArgumentException("Points must be numbers.");
                }
                pts[i] = (int) Math.round(n.doubleValue());
            }
        }
        return new DrawOp(
                MapUtil.lng(m, "id", 0),
                MapUtil.str(m, "author", ""),
                type,
                pts,
                MapUtil.str(m, "color", "#000000"),
                (float) MapUtil.dbl(m, "stroke", 3.0),
                m.get("text") == null ? null : String.valueOf(m.get("text")),
                (int) MapUtil.lng(m, "fontSize", 18),
                MapUtil.bool(m, "deleted", false),
                MapUtil.lng(m, "createdAt", 0));
    }
}
