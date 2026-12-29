package com.ds.whiteboard.client.ui;

import com.ds.whiteboard.client.canvas.BoardExporter;
import com.ds.whiteboard.client.canvas.CanvasPanel;
import com.ds.whiteboard.client.net.WhiteboardClient;
import com.ds.whiteboard.common.model.ChatMessage;
import com.ds.whiteboard.common.model.DrawOp;
import com.ds.whiteboard.common.model.Participant;
import com.ds.whiteboard.common.model.ToolType;
import com.ds.whiteboard.common.protocol.Message;
import com.ds.whiteboard.common.protocol.Protocol;
import com.ds.whiteboard.common.render.BoardRenderer;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.JTextPane;
import javax.swing.JToggleButton;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.text.BadLocationException;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Main Collaborative Whiteboard & Chat window matching LAB Assignments.pdf Slide 4:
 * - Top bar: Room title, Invite Code, online count pill, Save PNG/JSON, Load JSON, Lock, Clear, Leave
 * - Left vertical tool dock: Select, Pen, Text, Line, Arrow, Rect, Ellipse, Cloud, Eraser,
 *   Undo/Redo, Color Swatches, Stroke Slider, Grid toggle
 * - Center: Anti-aliased live Java2D CanvasPanel with remote previews & named cursors
 * - Right sidebar: Top = Participants list (with Owner badge & Kick); Bottom = Real-time Group Chat
 */
public final class WhiteboardFrame extends JFrame implements WhiteboardClient.Listener {

    private static final long serialVersionUID = 1L;
    private static final DateTimeFormatter CHAT_TIME = DateTimeFormatter.ofPattern("h:mm a")
            .withZone(ZoneId.systemDefault());

    private static final String[] SWATCHES = {
            "#0F172A", "#2563EB", "#DC2626", "#16A34A",
            "#EA580C", "#7C3AED", "#0891B2", "#DB2777"
    };

    private final WhiteboardClient client;
    private final String selfUsername;
    private final String selfConnId;
    private final String roomId;
    private final String roomName;
    private final boolean exitOnClose;
    private final Runnable onReturnToLobby;

    private String ownerConnId;
    private boolean roomLocked;

    private final JLabel lblOnlineBadge = new JLabel("● 1 user online");
    private final JLabel lblLockBadge = new JLabel("LOCKED");
    private final JButton btnClear;
    private final JButton btnLock;
    private final JButton btnLoadJson;
    private final JButton btnKick;
    private final JLabel lblStatus = new JLabel("Ready to draw.");

    private final CanvasPanel canvas;
    private final DefaultListModel<Participant> participantsModel = new DefaultListModel<>();
    private final JList<Participant> participantsList = new JList<>(participantsModel);
    private final JTextPane chatPane = new JTextPane();
    private final JTextField txtChatInput = new JTextField();

    private final List<JButton> swatchButtons = new ArrayList<>();
    private boolean leavingToLobby = false;

    public WhiteboardFrame(
            WhiteboardClient client,
            String selfUsername,
            Message syncSnapshot,
            boolean exitOnClose,
            Runnable onReturnToLobby) {
        super(syncSnapshot.getString("roomName", "Project Whiteboard") + " — " + selfUsername);
        this.client = client;
        this.selfUsername = selfUsername;
        this.selfConnId = syncSnapshot.getString("selfConnId", "");
        this.roomId = syncSnapshot.getString("roomId", "");
        this.roomName = syncSnapshot.getString("roomName", "Whiteboard");
        this.ownerConnId = syncSnapshot.getString("ownerConnId", "");
        this.roomLocked = syncSnapshot.getBool("locked", false);
        this.exitOnClose = exitOnClose;
        this.onReturnToLobby = onReturnToLobby;

        Theme.applySystemLookAndFeel();
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setSize(1180, 720);
        setMinimumSize(new Dimension(880, 560));

        JPanel root = new JPanel(new BorderLayout(0, 0));
        root.setBackground(Theme.BG_APP);

        // ---- 1. Clean Studio White Top Bar (canvas stays the focus) ----
        JPanel topBar = new JPanel(new BorderLayout(8, 0));
        topBar.setBackground(Color.WHITE);
        topBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER),
                new EmptyBorder(9, 14, 9, 14)));

        JPanel topLeft = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        topLeft.setOpaque(false);
        JLabel titleLbl = new JLabel(roomName);
        titleLbl.setFont(new Font(Theme.FONT_FAMILY, Font.BOLD, 15));
        titleLbl.setForeground(Theme.INK);

        JLabel codeLbl = new JLabel(roomId);
        codeLbl.setOpaque(true);
        codeLbl.setBackground(Theme.BG_APP);
        codeLbl.setFont(new Font(Theme.FONT_MONO, Font.BOLD, 11));
        codeLbl.setForeground(Theme.INDIGO);
        codeLbl.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER),
                new EmptyBorder(2, 7, 2, 7)));

        JButton btnCopyCode = makeCompactHeaderBtn("Copy code", Color.WHITE, Theme.INK);
        btnCopyCode.setToolTipText("Copy invite code " + roomId);
        btnCopyCode.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(roomId), null);
            lblStatus.setText("Copied room invite code \"" + roomId + "\" to clipboard.");
        });

        lblOnlineBadge.setFont(new Font(Theme.FONT_FAMILY, Font.BOLD, 11));
        lblOnlineBadge.setForeground(Theme.GREEN);

        lblLockBadge.setOpaque(true);
        lblLockBadge.setBackground(Theme.AMBER_BG);
        lblLockBadge.setForeground(Theme.AMBER);
        lblLockBadge.setFont(new Font(Theme.FONT_FAMILY, Font.BOLD, 10));
        lblLockBadge.setBorder(new EmptyBorder(2, 6, 2, 6));
        lblLockBadge.setVisible(roomLocked);

        topLeft.add(titleLbl);
        topLeft.add(codeLbl);
        topLeft.add(btnCopyCode);
        topLeft.add(lblOnlineBadge);
        topLeft.add(lblLockBadge);

        JPanel topRight = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        topRight.setOpaque(false);

        JButton btnSavePng = makeCompactHeaderBtn("Export PNG", Color.WHITE, Theme.INK);
        btnSavePng.setToolTipText("Save whiteboard as PNG image");
        btnSavePng.addActionListener(e -> onSavePng());

        JButton btnSaveJson = makeCompactHeaderBtn("Save", Color.WHITE, Theme.INK);
        btnSaveJson.setToolTipText("Save editable .wb.json board file");
        btnSaveJson.addActionListener(e -> onSaveJson());

        btnLoadJson = makeCompactHeaderBtn("Load", Color.WHITE, Theme.INK);
        btnLoadJson.addActionListener(e -> onLoadJson());

        btnLock = makeCompactHeaderBtn("Lock", Color.WHITE, Theme.AMBER);
        btnLock.addActionListener(e -> client.send(Message.of(Protocol.ROOM_LOCK).put("locked", !roomLocked)));

        btnClear = makeCompactHeaderBtn("Clear", Color.WHITE, Theme.RED);
        btnClear.addActionListener(e -> onClearBoard());

        JButton btnLeave = makeCompactHeaderBtn("Leave", Theme.BG_APP, Theme.INK);
        btnLeave.addActionListener(e -> leaveToLobby());

        topRight.add(btnSavePng);
        topRight.add(btnSaveJson);
        topRight.add(btnLoadJson);
        topRight.add(btnLock);
        topRight.add(btnClear);
        topRight.add(btnLeave);

        topBar.add(topLeft, BorderLayout.WEST);
        topBar.add(topRight, BorderLayout.EAST);
        root.add(topBar, BorderLayout.NORTH);

        // ---- 2. Center Canvas ----
        canvas = new CanvasPanel(new CanvasPanel.Callbacks() {
            @Override
            public void onPreview(DrawOp draft) {
                client.send(Message.of(Protocol.OP_PREVIEW).put("op", draft.toMap()));
            }

            @Override
            public void onPreviewEnd() {
                client.send(Message.of(Protocol.PREVIEW_END));
            }

            @Override
            public void onCommit(DrawOp draft) {
                client.send(Message.of(Protocol.OP_COMMIT).put("op", draft.toMap()));
            }

            @Override
            public void onMove(long opId, int dx, int dy) {
                client.send(Message.of(Protocol.OP_MOVE).put("opId", opId).put("dx", dx).put("dy", dy));
            }

            @Override
            public void onErase(long opId) {
                client.send(Message.of(Protocol.OP_ERASE).put("opId", opId));
            }

            @Override
            public void onCursor(int x, int y, ToolType tool) {
                client.send(Message.of(Protocol.CURSOR).put("x", x).put("y", y).put("tool", tool.name()));
            }
        });

        // ---- 3. Left Vertical Tool Dock ----
        JPanel toolDock = buildToolDock();
        root.add(toolDock, BorderLayout.WEST);

        // ---- 4. Right Split Sidebar (Participants + Chat) ----
        btnKick = Theme.createDangerGhostButton("Kick");
        btnKick.setFont(new Font(Theme.FONT_FAMILY, Font.PLAIN, 11));
        btnKick.addActionListener(e -> onKickSelected());
        JPanel rightSidebar = buildRightSidebar();

        JPanel canvasContainer = new JPanel(new BorderLayout());
        canvasContainer.setBorder(BorderFactory.createMatteBorder(0, 1, 0, 1, Theme.BORDER));
        canvasContainer.add(canvas, BorderLayout.CENTER);

        JSplitPane mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, canvasContainer, rightSidebar);
        mainSplit.setResizeWeight(1.0);
        mainSplit.setDividerSize(5);
        mainSplit.setBorder(null);
        root.add(mainSplit, BorderLayout.CENTER);

        // ---- 5. Bottom Status Strip ----
        JPanel footer = new JPanel(new BorderLayout());
        footer.setBackground(Color.WHITE);
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER),
                new EmptyBorder(5, 14, 5, 14)));
        lblStatus.setFont(Theme.FONT_SMALL);
        lblStatus.setForeground(Theme.TEXT_MUTED);
        JLabel signedLbl = new JLabel("Signed in as " + selfUsername + "  •  Ctrl+Z Undo  •  Ctrl+Y Redo");
        signedLbl.setFont(Theme.FONT_SMALL);
        signedLbl.setForeground(Theme.TEXT_MUTED);
        footer.add(lblStatus, BorderLayout.WEST);
        footer.add(signedLbl, BorderLayout.EAST);
        root.add(footer, BorderLayout.SOUTH);

        setContentPane(root);
        installShortcuts();

        // Load initial SYNC_SNAPSHOT state
        applySnapshot(syncSnapshot);

        // Hand over network listener to this frame
        client.setListener(this);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                client.close();
                dispose();
                if (exitOnClose) {
                    System.exit(0);
                }
            }
        });
    }

    private JPanel buildToolDock() {
        JPanel dock = new JPanel();
        dock.setBackground(Color.WHITE);
        dock.setPreferredSize(new Dimension(136, 600));
        dock.setBorder(new EmptyBorder(12, 10, 12, 10));
        dock.setLayout(new BoxLayout(dock, BoxLayout.Y_AXIS));

        JLabel toolsLbl = new JLabel("Tools");
        toolsLbl.setFont(new Font(Theme.FONT_FAMILY, Font.BOLD, 11));
        toolsLbl.setForeground(Theme.TEXT_MUTED);
        toolsLbl.setAlignmentX(LEFT_ALIGNMENT);
        dock.add(toolsLbl);
        dock.add(Box.createVerticalStrut(6));

        JPanel toolsGrid = new JPanel(new GridLayout(0, 1, 0, 4));
        toolsGrid.setOpaque(false);
        toolsGrid.setMaximumSize(new Dimension(118, 300));
        toolsGrid.setAlignmentX(LEFT_ALIGNMENT);

        ButtonGroup group = new ButtonGroup();
        for (ToolType t : ToolType.values()) {
            JToggleButton btn = Theme.createToolButton(t.label());
            btn.addActionListener(e -> {
                canvas.setActiveTool(t);
                refreshToolHighlight(group);
                lblStatus.setText("Tool: " + t.label() + toolTipFor(t));
            });
            group.add(btn);
            toolsGrid.add(btn);
            if (t == ToolType.PEN) {
                btn.setSelected(true);
            }
        }
        refreshToolHighlight(group);
        dock.add(toolsGrid);

        dock.add(Box.createVerticalStrut(10));
        JPanel undoRow = new JPanel(new GridLayout(1, 2, 4, 0));
        undoRow.setOpaque(false);
        undoRow.setMaximumSize(new Dimension(118, 28));
        undoRow.setAlignmentX(LEFT_ALIGNMENT);
        JButton btnUndo = Theme.createGhostButton("Undo");
        btnUndo.addActionListener(e -> client.send(Message.of(Protocol.OP_UNDO)));
        JButton btnRedo = Theme.createGhostButton("Redo");
        btnRedo.addActionListener(e -> client.send(Message.of(Protocol.OP_REDO)));
        undoRow.add(btnUndo);
        undoRow.add(btnRedo);
        dock.add(undoRow);

        dock.add(Box.createVerticalStrut(14));
        JLabel colLbl = new JLabel("Ink color");
        colLbl.setFont(new Font(Theme.FONT_FAMILY, Font.BOLD, 11));
        colLbl.setForeground(Theme.TEXT_MUTED);
        colLbl.setAlignmentX(LEFT_ALIGNMENT);
        dock.add(colLbl);
        dock.add(Box.createVerticalStrut(6));

        JPanel colorGrid = new JPanel(new GridLayout(2, 4, 4, 4));
        colorGrid.setOpaque(false);
        colorGrid.setMaximumSize(new Dimension(118, 52));
        colorGrid.setAlignmentX(LEFT_ALIGNMENT);
        for (String hex : SWATCHES) {
            Color c = BoardRenderer.parseColor(hex);
            JButton sw = Theme.createSwatchButton(c);
            sw.setPreferredSize(new Dimension(24, 22));
            sw.putClientProperty("hex", hex);
            sw.addActionListener(e -> {
                canvas.setActiveColor(hex);
                highlightSelectedSwatch(hex);
            });
            swatchButtons.add(sw);
            colorGrid.add(sw);
        }
        highlightSelectedSwatch(SWATCHES[0]);
        dock.add(colorGrid);

        dock.add(Box.createVerticalStrut(12));
        JLabel sizeLbl = new JLabel("Stroke: 3 px");
        sizeLbl.setFont(new Font(Theme.FONT_FAMILY, Font.BOLD, 11));
        sizeLbl.setForeground(Theme.TEXT_MUTED);
        sizeLbl.setAlignmentX(LEFT_ALIGNMENT);
        dock.add(sizeLbl);

        JSlider slider = new JSlider(1, 16, 3);
        slider.setOpaque(false);
        slider.setMaximumSize(new Dimension(118, 28));
        slider.setAlignmentX(LEFT_ALIGNMENT);
        slider.addChangeListener(e -> {
            int val = slider.getValue();
            sizeLbl.setText("Stroke: " + val + " px");
            canvas.setActiveStroke(val);
        });
        dock.add(slider);

        dock.add(Box.createVerticalStrut(6));
        JCheckBox chkGrid = new JCheckBox("Dot grid", true);
        chkGrid.setOpaque(false);
        chkGrid.setFont(Theme.FONT_SMALL);
        chkGrid.setForeground(Theme.TEXT_MAIN);
        chkGrid.setAlignmentX(LEFT_ALIGNMENT);
        chkGrid.addActionListener(e -> canvas.setShowGrid(chkGrid.isSelected()));
        dock.add(chkGrid);

        dock.add(Box.createVerticalStrut(12));
        JButton btnSample = Theme.createGhostButton("Sample diagram");
        btnSample.setFont(new Font(Theme.FONT_FAMILY, Font.PLAIN, 11));
        btnSample.setMaximumSize(new Dimension(118, 30));
        btnSample.setAlignmentX(LEFT_ALIGNMENT);
        btnSample.setToolTipText("Draws the NSTU Internet -> Router -> PC/Server diagram live across all users");
        btnSample.addActionListener(e -> insertSampleNetworkDiagram());
        dock.add(btnSample);

        dock.add(Box.createVerticalGlue());
        return dock;
    }

    private JPanel buildRightSidebar() {
        JPanel sidebar = new JPanel(new BorderLayout());
        sidebar.setPreferredSize(new Dimension(275, 600));
        sidebar.setMinimumSize(new Dimension(230, 400));
        sidebar.setBackground(Color.WHITE);

        // Top: Participants
        JPanel partPanel = new JPanel(new BorderLayout(0, 6));
        partPanel.setBackground(Color.WHITE);
        partPanel.setBorder(new EmptyBorder(10, 10, 8, 10));

        JPanel partHeader = new JPanel(new BorderLayout());
        partHeader.setOpaque(false);
        JLabel partTitle = new JLabel("Participants");
        partTitle.setFont(Theme.FONT_HEADING);
        partTitle.setForeground(Theme.NAVY);
        partHeader.add(partTitle, BorderLayout.WEST);
        partHeader.add(btnKick, BorderLayout.EAST);
        partPanel.add(partHeader, BorderLayout.NORTH);

        participantsList.setCellRenderer(new ParticipantRenderer());
        participantsList.setFixedCellHeight(26);
        JScrollPane partScroll = new JScrollPane(participantsList);
        partScroll.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        partPanel.add(partScroll, BorderLayout.CENTER);

        // Bottom: Group Chat
        JPanel chatPanel = new JPanel(new BorderLayout(0, 6));
        chatPanel.setBackground(Color.WHITE);
        chatPanel.setBorder(new EmptyBorder(8, 10, 10, 10));

        JLabel chatTitle = new JLabel("Group Chat");
        chatTitle.setFont(Theme.FONT_HEADING);
        chatTitle.setForeground(Theme.NAVY);
        chatPanel.add(chatTitle, BorderLayout.NORTH);

        chatPane.setEditable(false);
        chatPane.setBackground(new Color(0xF8, 0xFA, 0xFC));
        chatPane.setBorder(new EmptyBorder(6, 8, 6, 8));
        JScrollPane chatScroll = new JScrollPane(chatPane);
        chatScroll.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        chatPanel.add(chatScroll, BorderLayout.CENTER);

        JPanel chatInputRow = new JPanel(new BorderLayout(5, 0));
        chatInputRow.setOpaque(false);
        txtChatInput.setFont(Theme.FONT_BODY);
        txtChatInput.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER),
                new EmptyBorder(5, 8, 5, 8)));
        txtChatInput.addActionListener(e -> sendChatMessage());
        JButton btnSend = Theme.createButton("Send", Theme.BLUE, Color.WHITE);
        btnSend.addActionListener(e -> sendChatMessage());
        chatInputRow.add(txtChatInput, BorderLayout.CENTER);
        chatInputRow.add(btnSend, BorderLayout.EAST);
        chatPanel.add(chatInputRow, BorderLayout.SOUTH);

        JSplitPane sideSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, partPanel, chatPanel);
        sideSplit.setResizeWeight(0.32);
        sideSplit.setDividerSize(4);
        sideSplit.setBorder(null);
        sidebar.add(sideSplit, BorderLayout.CENTER);
        return sidebar;
    }

    private void installShortcuts() {
        JComponent rp = getRootPane();
        rp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, KeyEvent.CTRL_DOWN_MASK), "undo");
        rp.getActionMap().put("undo", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                client.send(Message.of(Protocol.OP_UNDO));
            }
        });
        rp.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_Y, KeyEvent.CTRL_DOWN_MASK), "redo");
        rp.getActionMap().put("redo", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                client.send(Message.of(Protocol.OP_REDO));
            }
        });
    }

    private void refreshToolHighlight(ButtonGroup group) {
        var en = group.getElements();
        while (en.hasMoreElements()) {
            JToggleButton b = (JToggleButton) en.nextElement();
            if (b.isSelected()) {
                b.setBackground(Theme.BLUE);
                b.setForeground(Color.WHITE);
            } else {
                b.setBackground(Color.WHITE);
                b.setForeground(Theme.TEXT_MAIN);
            }
        }
    }

    private void highlightSelectedSwatch(String activeHex) {
        for (JButton b : swatchButtons) {
            String hex = String.valueOf(b.getClientProperty("hex"));
            b.putClientProperty("selectedSwatch", hex.equalsIgnoreCase(activeHex));
            b.repaint();
        }
    }

    private static String toolTipFor(ToolType t) {
        return switch (t) {
            case SELECT -> " — click and drag any shape to move it.";
            case PEN -> " — click and drag to draw freehand.";
            case TEXT -> " — click anywhere on the board to place text.";
            case ERASER -> " — click or drag across shapes to erase them.";
            default -> " — click and drag to place a " + t.label().toLowerCase() + ".";
        };
    }

    private boolean amIOwner() {
        return selfConnId != null && selfConnId.equals(ownerConnId);
    }

    private void updateRoleControls() {
        boolean owner = amIOwner();
        btnClear.setEnabled(owner);
        btnClear.setToolTipText(owner ? "Clear all shapes on the whiteboard" : "Only the room Owner can clear the board");
        btnLock.setEnabled(owner);
        btnLock.setText(roomLocked ? "Unlock" : "Lock");
        btnLock.setToolTipText(owner ? "Lock or unlock drawing for guests" : "Only the room Owner can lock guests");
        btnLoadJson.setEnabled(owner);
        btnLoadJson.setToolTipText(owner ? "Load a saved .wb.json diagram for everyone" : "Only the room Owner can load a board");
        btnKick.setVisible(owner);
        lblLockBadge.setVisible(roomLocked);

        boolean blocked = roomLocked && !owner;
        canvas.setEditingBlocked(blocked);
        if (blocked) {
            lblStatus.setText("View-only mode: the room Owner has locked guest drawing.");
        }
    }

    private void applySnapshot(Message msg) {
        this.ownerConnId = msg.getString("ownerConnId", "");
        this.roomLocked = msg.getBool("locked", false);

        List<DrawOp> ops = new ArrayList<>();
        for (Map<String, Object> m : msg.getMapList("ops")) {
            ops.add(DrawOp.fromMap(m));
        }
        canvas.loadSnapshot(ops);

        updateParticipants(msg.getMapList("participants"));

        chatPane.setText("");
        for (Map<String, Object> cm : msg.getMapList("chat")) {
            appendChat(ChatMessage.fromMap(cm));
        }
        updateRoleControls();
    }

    private static JButton makeCompactHeaderBtn(String text, Color bg, Color fg) {
        JButton b = Theme.createButton(text, bg, fg);
        b.setFont(new Font(Theme.FONT_FAMILY, Font.BOLD, 11));
        b.setBorder(new EmptyBorder(4, 8, 4, 8));
        return b;
    }

    private void updateParticipants(List<Map<String, Object>> maps) {
        participantsModel.clear();
        List<String> ids = new ArrayList<>(maps.size());
        for (Map<String, Object> m : maps) {
            Participant p = Participant.fromMap(m);
            participantsModel.addElement(p);
            ids.add(p.connId());
        }
        canvas.retainRemoteUsers(ids);
        int n = participantsModel.size();
        lblOnlineBadge.setText("● " + n + (n == 1 ? " online" : " online"));
    }

    private void appendChat(ChatMessage cm) {
        StyledDocument doc = chatPane.getStyledDocument();
        try {
            if (cm.system()) {
                SimpleAttributeSet sys = new SimpleAttributeSet();
                StyleConstants.setItalic(sys, true);
                StyleConstants.setForeground(sys, Theme.TEXT_MUTED);
                StyleConstants.setFontFamily(sys, Theme.FONT_FAMILY);
                StyleConstants.setFontSize(sys, 11);
                doc.insertString(doc.getLength(), "• " + cm.text() + "\n", sys);
            } else {
                SimpleAttributeSet nameAttr = new SimpleAttributeSet();
                StyleConstants.setBold(nameAttr, true);
                StyleConstants.setForeground(nameAttr, BoardRenderer.parseColor(cm.color()));
                StyleConstants.setFontFamily(nameAttr, Theme.FONT_FAMILY);
                StyleConstants.setFontSize(nameAttr, 12);

                SimpleAttributeSet timeAttr = new SimpleAttributeSet();
                StyleConstants.setForeground(timeAttr, Theme.TEXT_MUTED);
                StyleConstants.setFontFamily(timeAttr, Theme.FONT_FAMILY);
                StyleConstants.setFontSize(timeAttr, 10);

                SimpleAttributeSet bodyAttr = new SimpleAttributeSet();
                StyleConstants.setForeground(bodyAttr, Theme.TEXT_MAIN);
                StyleConstants.setFontFamily(bodyAttr, Theme.FONT_FAMILY);
                StyleConstants.setFontSize(bodyAttr, 12);

                String tStr = CHAT_TIME.format(Instant.ofEpochMilli(cm.timestamp()));
                doc.insertString(doc.getLength(), cm.sender() + "  ", nameAttr);
                doc.insertString(doc.getLength(), tStr + "\n", timeAttr);
                doc.insertString(doc.getLength(), cm.text() + "\n\n", bodyAttr);
            }
            chatPane.setCaretPosition(doc.getLength());
        } catch (BadLocationException ignored) {
        }
    }

    private void sendChatMessage() {
        String text = txtChatInput.getText().trim();
        if (text.isEmpty()) {
            return;
        }
        txtChatInput.setText("");
        client.send(Message.of(Protocol.CHAT_SEND).put("text", text));
    }

    private void onClearBoard() {
        int choice = JOptionPane.showConfirmDialog(this,
                "Clear the entire whiteboard for ALL connected users?\n(You can press Ctrl+Z right after to undo.)",
                "Confirm Clear Board", JOptionPane.YES_NO_OPTION);
        if (choice == JOptionPane.YES_OPTION) {
            client.send(Message.of(Protocol.BOARD_CLEAR));
        }
    }

    private void onKickSelected() {
        Participant sel = participantsList.getSelectedValue();
        if (sel == null) {
            JOptionPane.showMessageDialog(this, "Click a participant in the list first.", "No User Selected", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (sel.connId().equals(selfConnId)) {
            JOptionPane.showMessageDialog(this, "You cannot kick yourself.", "Notice", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int confirm = JOptionPane.showConfirmDialog(this,
                "Remove " + sel.username() + " from this whiteboard?", "Kick Participant", JOptionPane.YES_NO_OPTION);
        if (confirm == JOptionPane.YES_OPTION) {
            client.send(Message.of(Protocol.KICK_USER).put("targetConnId", sel.connId()));
        }
    }

    private void onSavePng() {
        JFileChooser fc = createBoardChooser("PNG Image (*.png)", "png", roomId.toLowerCase() + ".png");
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            Path target = ensureExtension(fc.getSelectedFile().toPath(), ".png");
            try {
                BoardExporter.exportPng(canvas.getActiveOps(), target);
                lblStatus.setText("Saved PNG image to " + target.getFileName());
                JOptionPane.showMessageDialog(this, "Saved whiteboard image:\n" + target.toAbsolutePath(),
                        "PNG Saved", JOptionPane.INFORMATION_MESSAGE);
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, "Could not save PNG: " + ex.getMessage(), "Save Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void onSaveJson() {
        JFileChooser fc = createBoardChooser("Whiteboard Vector File (*.wb.json)", "json", roomId.toLowerCase() + ".wb.json");
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            Path target = ensureExtension(fc.getSelectedFile().toPath(), ".wb.json");
            try {
                BoardExporter.saveJson(roomName, canvas.getActiveOps(), target);
                lblStatus.setText("Saved vector project to " + target.getFileName());
                JOptionPane.showMessageDialog(this, "Saved editable whiteboard file:\n" + target.toAbsolutePath(),
                        "Board Saved", JOptionPane.INFORMATION_MESSAGE);
            } catch (IOException ex) {
                JOptionPane.showMessageDialog(this, "Could not save file: " + ex.getMessage(), "Save Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private void onLoadJson() {
        JFileChooser fc = createBoardChooser("Whiteboard Vector File (*.wb.json, *.json)", "json", "");
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                List<DrawOp> ops = BoardExporter.loadJson(fc.getSelectedFile().toPath());
                List<Map<String, Object>> maps = ops.stream().map(DrawOp::toMap).toList();
                client.send(Message.of(Protocol.BOARD_IMPORT).put("ops", maps));
                lblStatus.setText("Loaded " + ops.size() + " shapes for all participants.");
            } catch (Exception ex) {
                JOptionPane.showMessageDialog(this, "Could not load file: " + ex.getMessage(), "Load Error", JOptionPane.ERROR_MESSAGE);
            }
        }
    }

    private JFileChooser createBoardChooser(String desc, String ext, String defaultFileName) {
        Path dir = Paths.get("saved_boards");
        dir.toFile().mkdirs();
        JFileChooser fc = new JFileChooser(dir.toFile());
        fc.setFileFilter(new FileNameExtensionFilter(desc, ext));
        if (!defaultFileName.isEmpty()) {
            fc.setSelectedFile(new File(dir.toFile(), defaultFileName));
        }
        return fc;
    }

    private static Path ensureExtension(Path p, String ext) {
        String name = p.getFileName().toString();
        if (!name.toLowerCase().endsWith(ext)) {
            return p.resolveSibling(name + ext);
        }
        return p;
    }

    /** Sends the LAB Assignments.pdf Slide 4 sample network diagram as real vector ops. */
    private void insertSampleNetworkDiagram() {
        if (roomLocked && !amIOwner()) {
            JOptionPane.showMessageDialog(this, "Board is locked by the Owner.", "Locked", JOptionPane.WARNING_MESSAGE);
            return;
        }
        List<DrawOp> demo = List.of(
                DrawOp.draft(ToolType.CLOUD, "#2563EB", 3f).withPoints(new int[]{230, 35, 420, 130}),
                DrawOp.draft(ToolType.TEXT, "#1E3A8A", 3f).withPoints(new int[]{285, 76}).withText("Internet", 20),
                DrawOp.draft(ToolType.ARROW, "#2563EB", 3f).withPoints(new int[]{325, 130, 325, 185}),
                DrawOp.draft(ToolType.RECT, "#2563EB", 3f).withPoints(new int[]{255, 190, 395, 250}),
                DrawOp.draft(ToolType.TEXT, "#0F172A", 3f).withPoints(new int[]{293, 208}).withText("Router", 20),
                DrawOp.draft(ToolType.ARROW, "#2563EB", 3f).withPoints(new int[]{270, 250, 155, 325}),
                DrawOp.draft(ToolType.ARROW, "#2563EB", 3f).withPoints(new int[]{325, 250, 325, 325}),
                DrawOp.draft(ToolType.ARROW, "#2563EB", 3f).withPoints(new int[]{380, 250, 495, 325}),
                DrawOp.draft(ToolType.RECT, "#2563EB", 3f).withPoints(new int[]{85, 330, 210, 390}),
                DrawOp.draft(ToolType.TEXT, "#0F172A", 3f).withPoints(new int[]{126, 348}).withText("PC 1", 20),
                DrawOp.draft(ToolType.RECT, "#16A34A", 3f).withPoints(new int[]{255, 330, 395, 390}),
                DrawOp.draft(ToolType.TEXT, "#15803D", 3f).withPoints(new int[]{293, 348}).withText("Server", 20),
                DrawOp.draft(ToolType.RECT, "#2563EB", 3f).withPoints(new int[]{440, 330, 565, 390}),
                DrawOp.draft(ToolType.TEXT, "#0F172A", 3f).withPoints(new int[]{480, 348}).withText("PC 2", 20),
                DrawOp.draft(ToolType.TEXT, "#DC2626", 3f).withPoints(new int[]{470, 60}).withText("Collaboration\nmakes it easy!", 18),
                DrawOp.draft(ToolType.TEXT, "#DC2626", 3f).withPoints(new int[]{485, 420}).withText("LAN", 22)
        );
        for (DrawOp op : demo) {
            client.send(Message.of(Protocol.OP_COMMIT).put("op", op.toMap()));
        }
        lblStatus.setText("Inserted NSTU sample network diagram across all connected users.");
    }

    private void leaveToLobby() {
        leavingToLobby = true;
        client.send(Message.of(Protocol.ROOM_LEAVE));
        dispose();
        if (onReturnToLobby != null) {
            onReturnToLobby.run();
        }
    }

    @Override
    public void onMessage(Message msg) {
        SwingUtilities.invokeLater(() -> handleMessageOnEdt(msg));
    }

    private void handleMessageOnEdt(Message msg) {
        switch (msg.type()) {
            case Protocol.SYNC_SNAPSHOT -> applySnapshot(msg);
            case Protocol.OPS_UPDATE -> {
                boolean replaceAll = msg.getBool("replaceAll", false);
                List<DrawOp> list = new ArrayList<>();
                for (Map<String, Object> m : msg.getMapList("ops")) {
                    list.add(DrawOp.fromMap(m));
                }
                canvas.applyOpsUpdate(list, replaceAll);
                lblStatus.setText("Board synced (" + canvas.getShapeCount() + " shapes).");
            }
            case Protocol.PREVIEW -> {
                String cid = msg.getString("connId", "");
                Map<String, Object> opMap = msg.getMap("op");
                if (!cid.isEmpty() && opMap != null) {
                    canvas.setRemotePreview(cid, DrawOp.fromMap(opMap));
                }
            }
            case Protocol.PREVIEW_END -> {
                String cid = msg.getString("connId", "");
                boolean rmCur = msg.getBool("removeCursor", false);
                if (!cid.isEmpty()) {
                    canvas.clearRemotePreview(cid, rmCur);
                }
            }
            case Protocol.CURSOR -> canvas.updateRemoteCursor(
                    msg.getString("connId", ""),
                    msg.getString("username", ""),
                    msg.getString("color", "#2563EB"),
                    msg.getInt("x", 0),
                    msg.getInt("y", 0),
                    msg.getString("tool", "PEN"));
            case Protocol.PRESENCE -> {
                this.ownerConnId = msg.getString("ownerConnId", "");
                this.roomLocked = msg.getBool("locked", false);
                updateParticipants(msg.getMapList("participants"));
                updateRoleControls();
            }
            case Protocol.CHAT_MSG -> {
                Map<String, Object> cm = msg.getMap("msg");
                if (cm != null) {
                    appendChat(ChatMessage.fromMap(cm));
                }
            }
            case Protocol.KICKED -> {
                leavingToLobby = true;
                JOptionPane.showMessageDialog(this,
                        msg.getString("reason", "You were removed from the room."),
                        "Removed from Session", JOptionPane.WARNING_MESSAGE);
                dispose();
                if (onReturnToLobby != null) {
                    onReturnToLobby.run();
                }
            }
            case Protocol.ERROR -> {
                String text = msg.getString("message", "Action rejected by server.");
                lblStatus.setText("Notice: " + text);
                String code = msg.getString("code", "");
                if (Protocol.E_FORBIDDEN.equals(code) || Protocol.E_LOCKED.equals(code)) {
                    JOptionPane.showMessageDialog(this, text, "Permission Notice", JOptionPane.WARNING_MESSAGE);
                }
            }
            default -> {
            }
        }
    }

    @Override
    public void onDisconnected(String reason) {
        if (leavingToLobby) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            JOptionPane.showMessageDialog(this, reason + "\nReturning to login screen.",
                    "Disconnected", JOptionPane.WARNING_MESSAGE);
            dispose();
            if (onReturnToLobby != null) {
                onReturnToLobby.run();
            }
        });
    }

    private final class ParticipantRenderer extends DefaultListCellRenderer {
        private static final long serialVersionUID = 1L;

        @Override
        public Component getListCellRendererComponent(JList<?> list, Object value, int index,
                                                      boolean isSelected, boolean cellHasFocus) {
            JLabel lbl = (JLabel) super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
            if (value instanceof Participant p) {
                StringBuilder sb = new StringBuilder("●  ").append(p.username());
                if (p.isOwner()) {
                    sb.append(" (Owner)");
                }
                if (p.connId().equals(selfConnId)) {
                    sb.append(" [You]");
                }
                lbl.setText(sb.toString());
                lbl.setFont(new Font(Theme.FONT_FAMILY, p.isOwner() ? Font.BOLD : Font.PLAIN, 12));
                if (!isSelected) {
                    lbl.setForeground(BoardRenderer.parseColor(p.color()));
                }
                lbl.setBorder(new EmptyBorder(2, 6, 2, 6));
            }
            return lbl;
        }
    }
}
