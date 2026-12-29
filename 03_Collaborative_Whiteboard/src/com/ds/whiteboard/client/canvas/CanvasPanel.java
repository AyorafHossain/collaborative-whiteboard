package com.ds.whiteboard.client.canvas;

import com.ds.whiteboard.common.model.DrawOp;
import com.ds.whiteboard.common.model.ToolType;
import com.ds.whiteboard.common.render.BoardRenderer;

import javax.swing.JOptionPane;
import javax.swing.JPanel;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Interactive anti-aliased Java2D whiteboard surface.
 * Renders committed ops in strict canonical server ID order, live remote stroke previews,
 * local drag drafts, selection highlight, and named remote teammate cursors.
 */
public final class CanvasPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    public interface Callbacks {
        void onPreview(DrawOp draft);
        void onPreviewEnd();
        void onCommit(DrawOp draft);
        void onMove(long opId, int dx, int dy);
        void onErase(long opId);
        void onCursor(int x, int y, ToolType tool);
    }

    public record RemoteCursor(String connId, String username, String color, int x, int y, String tool, long seenAt) {
    }

    private static final long CURSOR_THROTTLE_MS = 50L;
    private static final long PREVIEW_THROTTLE_MS = 40L;
    private static final long CURSOR_TTL_MS = 10_000L;

    private final Callbacks callbacks;
    private final TreeMap<Long, DrawOp> opsById = new TreeMap<>();
    private final Map<String, DrawOp> remotePreviews = new HashMap<>();
    private final Map<String, RemoteCursor> remoteCursors = new HashMap<>();

    private ToolType activeTool = ToolType.PEN;
    private String activeColor = "#0F172A";
    private float activeStroke = 3.0f;
    private boolean showGrid = true;
    private boolean editingBlocked = false;

    // Local interaction state
    private DrawOp localDraft;
    private final List<Integer> penCoords = new ArrayList<>();
    private Point dragStart;
    private Long selectedOpId;
    private int moveOffsetX;
    private int moveOffsetY;
    private long lastCursorSentAt = 0L;
    private long lastPreviewSentAt = 0L;

    public CanvasPanel(Callbacks callbacks) {
        this.callbacks = callbacks;
        setBackground(Color.WHITE);
        setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));

        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                handlePress(e);
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                handleDrag(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                handleRelease(e);
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                maybeSendCursor(e.getX(), e.getY());
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    public void setActiveTool(ToolType tool) {
        this.activeTool = tool;
        this.selectedOpId = null;
        setCursor(tool == ToolType.SELECT
                ? Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR)
                : Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
        repaint();
    }

    public ToolType getActiveTool() {
        return activeTool;
    }

    public void setActiveColor(String hex) {
        this.activeColor = hex;
    }

    public String getActiveColor() {
        return activeColor;
    }

    public void setActiveStroke(float stroke) {
        this.activeStroke = Math.max(1f, Math.min(24f, stroke));
    }

    public void setShowGrid(boolean showGrid) {
        this.showGrid = showGrid;
        repaint();
    }

    public void setEditingBlocked(boolean blocked) {
        this.editingBlocked = blocked;
        if (blocked) {
            if (localDraft != null) {
                callbacks.onPreviewEnd();
            }
            localDraft = null;
            selectedOpId = null;
            penCoords.clear();
            repaint();
        }
    }

    public void retainRemoteUsers(Collection<String> activeConnIds) {
        remoteCursors.keySet().retainAll(activeConnIds);
        remotePreviews.keySet().retainAll(activeConnIds);
        repaint();
    }

    public void loadSnapshot(List<DrawOp> snapshotOps) {
        opsById.clear();
        remotePreviews.clear();
        selectedOpId = null;
        for (DrawOp op : snapshotOps) {
            if (!op.isDeleted()) {
                opsById.put(op.getId(), op);
            }
        }
        repaint();
    }

    public void applyOpsUpdate(List<DrawOp> updated, boolean replaceAll) {
        if (replaceAll) {
            opsById.clear();
            selectedOpId = null;
        }
        for (DrawOp op : updated) {
            if (op.isDeleted()) {
                opsById.remove(op.getId());
                if (selectedOpId != null && selectedOpId == op.getId()) {
                    selectedOpId = null;
                }
            } else {
                opsById.put(op.getId(), op);
            }
        }
        repaint();
    }

    public void setRemotePreview(String connId, DrawOp preview) {
        remotePreviews.put(connId, preview);
        repaint();
    }

    public void clearRemotePreview(String connId, boolean removeCursor) {
        remotePreviews.remove(connId);
        if (removeCursor) {
            remoteCursors.remove(connId);
        }
        repaint();
    }

    public void updateRemoteCursor(String connId, String username, String color, int x, int y, String tool) {
        remoteCursors.put(connId, new RemoteCursor(connId, username, color, x, y, tool, System.currentTimeMillis()));
        repaint();
    }

    public Collection<DrawOp> getActiveOps() {
        return new ArrayList<>(opsById.values());
    }

    public int getShapeCount() {
        return opsById.size();
    }

    private void handlePress(MouseEvent e) {
        if (e.getButton() != MouseEvent.BUTTON1) {
            return;
        }
        maybeSendCursor(e.getX(), e.getY());
        if (editingBlocked) {
            return;
        }

        int x = e.getX();
        int y = e.getY();
        dragStart = new Point(x, y);
        moveOffsetX = 0;
        moveOffsetY = 0;

        if (activeTool == ToolType.SELECT) {
            DrawOp hit = hitTestTopmost(x, y);
            selectedOpId = hit == null ? null : hit.getId();
            repaint();
            return;
        }

        if (activeTool == ToolType.ERASER) {
            DrawOp hit = hitTestTopmost(x, y);
            if (hit != null) {
                callbacks.onErase(hit.getId());
            }
            return;
        }

        if (activeTool == ToolType.TEXT) {
            String text = JOptionPane.showInputDialog(this, "Enter text label:", "Add Text on Whiteboard", JOptionPane.PLAIN_MESSAGE);
            if (text != null && !text.isBlank()) {
                int fontSize = Math.round(14 + activeStroke * 2.2f);
                DrawOp op = DrawOp.draft(ToolType.TEXT, activeColor, activeStroke)
                        .withPoints(new int[]{x, y})
                        .withText(text.trim(), Math.min(48, Math.max(12, fontSize)));
                callbacks.onCommit(op);
            }
            return;
        }

        if (activeTool == ToolType.PEN) {
            penCoords.clear();
            penCoords.add(x);
            penCoords.add(y);
            localDraft = DrawOp.draft(ToolType.PEN, activeColor, activeStroke)
                    .withPoints(new int[]{x, y});
            repaint();
            return;
        }

        if (activeTool.isShape()) {
            localDraft = DrawOp.draft(activeTool, activeColor, activeStroke)
                    .withPoints(new int[]{x, y, x, y});
            repaint();
        }
    }

    private void handleDrag(MouseEvent e) {
        int x = e.getX();
        int y = e.getY();
        maybeSendCursor(x, y);
        if (editingBlocked) {
            return;
        }

        if (activeTool == ToolType.SELECT && selectedOpId != null && dragStart != null) {
            moveOffsetX = x - dragStart.x;
            moveOffsetY = y - dragStart.y;
            repaint();
            return;
        }

        if (activeTool == ToolType.ERASER) {
            DrawOp hit = hitTestTopmost(x, y);
            if (hit != null) {
                callbacks.onErase(hit.getId());
            }
            return;
        }

        if (activeTool == ToolType.PEN && localDraft != null) {
            int n = penCoords.size();
            int lx = penCoords.get(n - 2);
            int ly = penCoords.get(n - 1);
            if (Math.hypot(x - lx, y - ly) >= 2.5 && penCoords.size() < DrawOp.MAX_POINTS * 2 - 2) {
                penCoords.add(x);
                penCoords.add(y);
                localDraft = localDraft.withPoints(toIntArray(penCoords));
                maybeSendPreview(localDraft);
                repaint();
            }
            return;
        }

        if (activeTool.isShape() && localDraft != null && dragStart != null) {
            localDraft = localDraft.withPoints(new int[]{dragStart.x, dragStart.y, x, y});
            maybeSendPreview(localDraft);
            repaint();
        }
    }

    private void handleRelease(MouseEvent e) {
        if (editingBlocked) {
            return;
        }

        if (activeTool == ToolType.SELECT && selectedOpId != null) {
            if (moveOffsetX != 0 || moveOffsetY != 0) {
                callbacks.onMove(selectedOpId, moveOffsetX, moveOffsetY);
            }
            moveOffsetX = 0;
            moveOffsetY = 0;
            dragStart = null;
            repaint();
            return;
        }

        if (localDraft != null) {
            DrawOp finished = localDraft;
            localDraft = null;
            penCoords.clear();
            dragStart = null;

            boolean worthCommitting = true;
            if (finished.getType().isShape() && finished.pointCount() >= 2) {
                double dist = Math.hypot(finished.x(1) - finished.x(0), finished.y(1) - finished.y(0));
                worthCommitting = dist >= 4.0;
            }
            if (worthCommitting) {
                callbacks.onCommit(finished);
            } else {
                callbacks.onPreviewEnd();
            }
            repaint();
        }
    }

    private DrawOp hitTestTopmost(int x, int y) {
        List<DrawOp> rev = new ArrayList<>(opsById.values());
        rev.sort(Comparator.comparingLong(DrawOp::getId).reversed());
        for (DrawOp op : rev) {
            if (BoardRenderer.hitShape(op).contains(x, y)) {
                return op;
            }
        }
        return null;
    }

    private void maybeSendCursor(int x, int y) {
        long now = System.currentTimeMillis();
        if (now - lastCursorSentAt >= CURSOR_THROTTLE_MS) {
            lastCursorSentAt = now;
            callbacks.onCursor(x, y, activeTool);
        }
    }

    private void maybeSendPreview(DrawOp draft) {
        long now = System.currentTimeMillis();
        if (now - lastPreviewSentAt >= PREVIEW_THROTTLE_MS) {
            lastPreviewSentAt = now;
            callbacks.onPreview(draft);
        }
    }

    private static int[] toIntArray(List<Integer> list) {
        int[] arr = new int[list.size()];
        for (int i = 0; i < list.size(); i++) {
            arr[i] = list.get(i);
        }
        return arr;
    }

    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            BoardRenderer.configure(g2);

            // Subtle dot grid
            if (showGrid) {
                g2.setColor(new Color(0xE2, 0xE8, 0xF0));
                int w = getWidth();
                int h = getHeight();
                for (int gx = 24; gx < w; gx += 24) {
                    for (int gy = 24; gy < h; gy += 24) {
                        g2.fillRect(gx, gy, 2, 2);
                    }
                }
            }

            // 1. Committed ops in total server order (TreeMap sorted by id)
            for (DrawOp op : opsById.values()) {
                if (selectedOpId != null && selectedOpId == op.getId() && (moveOffsetX != 0 || moveOffsetY != 0)) {
                    BoardRenderer.drawOp(g2, op.translated(moveOffsetX, moveOffsetY), 0.85f);
                } else {
                    BoardRenderer.drawOp(g2, op, 1f);
                }
            }

            // Selection bounding box
            if (selectedOpId != null) {
                DrawOp sel = opsById.get(selectedOpId);
                if (sel != null) {
                    DrawOp display = (moveOffsetX != 0 || moveOffsetY != 0) ? sel.translated(moveOffsetX, moveOffsetY) : sel;
                    Rectangle2D b = BoardRenderer.bounds(display);
                    g2.setColor(new Color(0x25, 0x63, 0xEB));
                    g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER,
                            10f, new float[]{5f, 4f}, 0f));
                    g2.draw(b);
                }
            }

            // 2. Remote live stroke previews (semi-transparent)
            for (DrawOp preview : remotePreviews.values()) {
                BoardRenderer.drawOp(g2, preview, 0.55f);
            }

            // 3. Local in-progress draft
            if (localDraft != null) {
                BoardRenderer.drawOp(g2, localDraft, 0.9f);
            }

            // 4. Remote user cursor pointers & name tags
            long now = System.currentTimeMillis();
            for (RemoteCursor rc : remoteCursors.values()) {
                if (now - rc.seenAt() > CURSOR_TTL_MS) {
                    continue;
                }
                drawRemoteCursor(g2, rc);
            }
        } finally {
            g2.dispose();
        }
    }

    private void drawRemoteCursor(Graphics2D g2, RemoteCursor rc) {
        Color c = BoardRenderer.parseColor(rc.color());
        int x = rc.x();
        int y = rc.y();

        // Crisp cursor arrow
        Path2D.Double arrow = new Path2D.Double();
        arrow.moveTo(x, y);
        arrow.lineTo(x, y + 14);
        arrow.lineTo(x + 4, y + 10);
        arrow.lineTo(x + 10, y + 10);
        arrow.closePath();
        g2.setColor(c);
        g2.fill(arrow);
        g2.setColor(Color.WHITE);
        g2.setStroke(new BasicStroke(1.2f));
        g2.draw(arrow);

        // Name pill beside cursor
        g2.setFont(new Font(BoardRenderer.FONT_FAMILY, Font.BOLD, 11));
        FontMetrics fm = g2.getFontMetrics();
        String label = rc.username();
        int tw = fm.stringWidth(label);
        int rx = x + 11;
        int ry = y + 10;
        g2.setColor(c);
        g2.fillRoundRect(rx, ry, tw + 10, fm.getHeight() + 2, 8, 8);
        g2.setColor(Color.WHITE);
        g2.drawString(label, rx + 5, ry + fm.getAscent() + 1);
    }
}
