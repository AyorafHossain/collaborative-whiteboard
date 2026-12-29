package com.ds.whiteboard.server;

import com.ds.whiteboard.client.ui.AuthRoomFrame;
import com.ds.whiteboard.client.ui.Theme;
import com.ds.whiteboard.common.model.RoomSummary;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Clean studio monitor for the Collaborative Whiteboard Server.
 */
public final class ServerDashboardFrame extends JFrame {

    private static final long serialVersionUID = 1L;

    private final WhiteboardServer server;
    private final String lanIp;
    private final AtomicInteger spawnedCount = new AtomicInteger(1);

    private final JLabel lblRooms = new JLabel("0");
    private final JLabel lblUsers = new JLabel("0");
    private final JLabel lblAccounts = new JLabel("0");
    private final JLabel lblShapes = new JLabel("0");
    private final JLabel lblChats = new JLabel("0");

    private final DefaultTableModel roomsModel;
    private final DefaultTableModel logsModel;
    private final Timer refreshTimer;

    public ServerDashboardFrame(WhiteboardServer server) {
        super("Whiteboard Server — Live Monitor");
        this.server = server;
        this.lanIp = WhiteboardServer.detectLanIp();

        Theme.applySystemLookAndFeel();
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(980, 620);
        setMinimumSize(new Dimension(840, 520));
        setLocationRelativeTo(null);

        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBackground(Theme.BG_APP);
        root.setBorder(new EmptyBorder(0, 0, 14, 0));

        // Clean White Studio Header
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setBackground(Color.WHITE);
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER),
                new EmptyBorder(14, 20, 14, 20)));

        JPanel titleBox = new JPanel();
        titleBox.setOpaque(false);
        titleBox.setLayout(new BoxLayout(titleBox, BoxLayout.Y_AXIS));

        JPanel titleRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        titleRow.setOpaque(false);
        titleRow.setAlignmentX(LEFT_ALIGNMENT);
        titleRow.add(new StatusDot(Theme.GREEN));
        JLabel title = new JLabel("Whiteboard Server");
        title.setFont(new Font(Theme.FONT_FAMILY, Font.BOLD, 18));
        title.setForeground(Theme.INK);
        titleRow.add(title);

        JLabel sub = new JLabel(String.format("Port %d   ·   LAN %s:%d",
                server.getPort(), lanIp, server.getPort()));
        sub.setFont(new Font(Theme.FONT_FAMILY, Font.PLAIN, 12));
        sub.setForeground(Theme.TEXT_MUTED);
        sub.setBorder(new EmptyBorder(3, 18, 0, 12));
        sub.setAlignmentX(LEFT_ALIGNMENT);
        titleBox.add(titleRow);
        titleBox.add(sub);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 2));
        actions.setOpaque(false);

        JButton btnCopyIp = Theme.createGhostButton("Copy LAN address");
        btnCopyIp.addActionListener(e -> {
            String text = lanIp + ":" + server.getPort();
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
            JOptionPane.showMessageDialog(this,
                    "Copied " + text + " to clipboard.\n\nPaste IP " + lanIp + " in a teammate's client window.",
                    "Address copied", JOptionPane.INFORMATION_MESSAGE);
        });

        JButton btnOpenUser = Theme.createPrimaryButton("+ Open user window");
        btnOpenUser.addActionListener(e -> openNewClientWindow());

        actions.add(btnCopyIp);
        actions.add(btnOpenUser);
        header.add(titleBox, BorderLayout.CENTER);
        header.add(actions, BorderLayout.EAST);
        root.add(header, BorderLayout.NORTH);

        // Center body: Unified 5-column horizontal telemetry strip
        JPanel body = new JPanel(new BorderLayout(0, 14));
        body.setOpaque(false);
        body.setBorder(new EmptyBorder(0, 20, 0, 20));

        JPanel strip = new JPanel(new GridLayout(1, 5, 0, 0));
        strip.setBackground(Color.WHITE);
        strip.setBorder(BorderFactory.createLineBorder(Theme.BORDER, 1));
        strip.add(metricCell("Active rooms", lblRooms, "Multi-room sessions", true));
        strip.add(metricCell("Connected users", lblUsers, "Live TCP sessions", true));
        strip.add(metricCell("Accounts", lblAccounts, "PBKDF2 salted hashes", true));
        strip.add(metricCell("Vector shapes", lblShapes, "Event-sourced op log", true));
        strip.add(metricCell("Chat messages", lblChats, "Group history", false));
        body.add(strip, BorderLayout.NORTH);

        roomsModel = new DefaultTableModel(new String[]{"Code", "Room name", "Owner", "Users", "Shapes", "Access"}, 0) {
            private static final long serialVersionUID = 1L;
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        JTable roomsTable = new JTable(roomsModel);
        styleTable(roomsTable);
        JPanel roomsPanel = wrapTable("Active rooms", roomsTable, "Share code to join");

        logsModel = new DefaultTableModel(new String[]{"Time", "User", "Event", "Details"}, 0) {
            private static final long serialVersionUID = 1L;
            @Override public boolean isCellEditable(int r, int c) { return false; }
        };
        JTable logsTable = new JTable(logsModel);
        styleTable(logsTable);
        logsTable.getColumnModel().getColumn(0).setPreferredWidth(68);
        logsTable.getColumnModel().getColumn(1).setPreferredWidth(90);
        logsTable.getColumnModel().getColumn(2).setPreferredWidth(92);
        logsTable.getColumnModel().getColumn(3).setPreferredWidth(230);
        JPanel logsPanel = wrapTable("Activity log", logsTable, "Live events");

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, roomsPanel, logsPanel);
        split.setResizeWeight(0.46);
        split.setDividerSize(8);
        split.setBorder(null);
        split.setOpaque(false);
        body.add(split, BorderLayout.CENTER);

        root.add(body, BorderLayout.CENTER);
        setContentPane(root);

        refreshTimer = new Timer(450, e -> refresh());
        refreshTimer.start();
        refresh();

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                refreshTimer.stop();
                server.stop();
            }
        });
    }

    private JPanel metricCell(String title, JLabel val, String sub, boolean rightBorder) {
        JPanel cell = new JPanel(new BorderLayout(0, 4));
        cell.setBackground(Color.WHITE);
        cell.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 0, rightBorder ? 1 : 0, Theme.BORDER),
                new EmptyBorder(13, 15, 13, 15)));
        JLabel t = new JLabel(title);
        t.setFont(new Font(Theme.FONT_FAMILY, Font.PLAIN, 12));
        t.setForeground(Theme.TEXT_MUTED);
        val.setFont(new Font(Theme.FONT_MONO, Font.BOLD, 22));
        val.setForeground(Theme.INK);
        JLabel s = new JLabel(sub);
        s.setFont(Theme.FONT_SMALL);
        s.setForeground(Theme.TEXT_MUTED);
        cell.add(t, BorderLayout.NORTH);
        cell.add(val, BorderLayout.CENTER);
        cell.add(s, BorderLayout.SOUTH);
        return cell;
    }

    private JPanel wrapTable(String title, JTable table, String hint) {
        JPanel p = new JPanel(new BorderLayout(0, 0));
        p.setBackground(Color.WHITE);
        p.setBorder(BorderFactory.createLineBorder(Theme.BORDER, 1));

        JPanel hdr = new JPanel(new BorderLayout());
        hdr.setBackground(Color.WHITE);
        hdr.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER),
                new EmptyBorder(10, 14, 10, 14)));
        JLabel h = new JLabel(title);
        h.setFont(Theme.FONT_HEADING);
        h.setForeground(Theme.INK);
        JLabel f = new JLabel(hint);
        f.setFont(Theme.FONT_SMALL);
        f.setForeground(Theme.TEXT_MUTED);
        f.setBorder(new EmptyBorder(0, 8, 0, 4));
        hdr.add(h, BorderLayout.WEST);
        hdr.add(f, BorderLayout.EAST);
        p.add(hdr, BorderLayout.NORTH);

        JScrollPane sc = new JScrollPane(table);
        sc.setBorder(null);
        sc.getViewport().setBackground(Color.WHITE);
        p.add(sc, BorderLayout.CENTER);
        return p;
    }

    private void styleTable(JTable t) {
        t.setFont(new Font(Theme.FONT_FAMILY, Font.PLAIN, 12));
        t.setRowHeight(28);
        t.setGridColor(new Color(0xEE, 0xF0, 0xF4));
        t.setShowVerticalLines(false);
        t.setSelectionBackground(Theme.INDIGO_SOFT);
        t.setSelectionForeground(Theme.INK);
        t.getTableHeader().setFont(new Font(Theme.FONT_FAMILY, Font.BOLD, 11));
        t.getTableHeader().setBackground(Theme.BG_APP);
        t.getTableHeader().setForeground(Theme.TEXT_MUTED);
        t.getTableHeader().setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER));
        t.setFillsViewportHeight(true);
    }

    private void refresh() {
        List<RoomSummary> rooms = server.getRoomManager().listSummaries();
        lblRooms.setText(String.valueOf(rooms.size()));
        lblUsers.setText(String.valueOf(server.getConnectionCount()));
        lblAccounts.setText(String.valueOf(server.getAuthService().userCount()));
        lblShapes.setText(String.valueOf(server.getRoomManager().totalShapes()));
        lblChats.setText(String.valueOf(server.getRoomManager().totalChats()));

        roomsModel.setRowCount(0);
        for (RoomSummary rs : rooms) {
            roomsModel.addRow(new Object[]{
                    rs.roomId(), rs.name(), rs.owner(), rs.userCount(), rs.shapeCount(),
                    rs.locked() ? "Locked" : "Open"
            });
        }

        logsModel.setRowCount(0);
        for (WhiteboardServer.ActivityEntry e : server.recentLogs(60)) {
            logsModel.addRow(new Object[]{e.time(), e.actor(), e.action(), e.detail()});
        }
    }

    private void openNewClientWindow() {
        int n = spawnedCount.getAndIncrement();
        SwingUtilities.invokeLater(() -> {
            AuthRoomFrame frame = new AuthRoomFrame("127.0.0.1", server.getPort(), false);
            int offset = ((n - 1) % 4) * 36;
            frame.setLocation(70 + offset, 60 + offset);
            frame.setVisible(true);
        });
    }

    private static final class StatusDot extends JPanel {
        private static final long serialVersionUID = 1L;
        private final Color col;
        StatusDot(Color c) {
            this.col = c;
            setOpaque(false);
            setPreferredSize(new Dimension(10, 10));
        }
        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(col);
            g2.fillOval(0, 1, 9, 9);
            g2.dispose();
        }
    }
}
