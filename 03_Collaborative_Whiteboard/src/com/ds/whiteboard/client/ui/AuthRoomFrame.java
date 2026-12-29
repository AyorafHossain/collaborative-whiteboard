package com.ds.whiteboard.client.ui;

import com.ds.whiteboard.client.net.WhiteboardClient;
import com.ds.whiteboard.common.model.RoomSummary;
import com.ds.whiteboard.common.protocol.Message;
import com.ds.whiteboard.common.protocol.Protocol;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.border.EmptyBorder;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.Map;

/**
 * Screen 1: Clean User Authentication (Login / Sign Up + Quick Demo buttons)
 * transitioning into the Whiteboard Room Browser (Create / Join by Code / Table).
 */
public final class AuthRoomFrame extends JFrame implements WhiteboardClient.Listener {

    private static final long serialVersionUID = 1L;

    private final boolean exitOnClose;
    private final CardLayout cards = new CardLayout();
    private final JPanel cardHost = new JPanel(cards);

    // Server connection fields
    private final JTextField txtHost;
    private final JTextField txtPort;
    private final JLabel lblStatus = new JLabel("Enter username & password, or click a Quick Demo Login button.");

    // Login tab
    private final JTextField txtLoginUser = new JTextField();
    private final JPasswordField txtLoginPass = new JPasswordField();

    // Register tab
    private final JTextField txtRegUser = new JTextField();
    private final JPasswordField txtRegPass = new JPasswordField();

    // Lobby card
    private final JLabel lblWelcome = new JLabel("Signed in");
    private final JTextField txtNewRoomName = new JTextField("Project Whiteboard - NSTU");
    private final JTextField txtJoinCode = new JTextField();
    private final DefaultTableModel roomsModel;
    private final JTable roomsTable;

    private WhiteboardClient client;
    private String signedInUser;

    // Optional automated demo parameters (used by 1_START_DEMO_ALL_IN_ONE.bat)
    private String autoCreateCode;
    private String autoCreateName;
    private String autoJoinCode;
    private int autoJoinRetriesLeft = 0;
    private int targetX = -1;
    private int targetY = -1;

    public AuthRoomFrame(String initialHost, int initialPort, boolean exitOnClose) {
        super("Collaborative Whiteboard — Sign In & Rooms");
        this.exitOnClose = exitOnClose;

        Theme.applySystemLookAndFeel();
        setDefaultCloseOperation(exitOnClose ? JFrame.EXIT_ON_CLOSE : JFrame.DISPOSE_ON_CLOSE);
        setSize(730, 530);
        setMinimumSize(new Dimension(660, 470));
        setLocationRelativeTo(null);

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(Theme.BG_APP);

        // Clean Studio Light Header Bar
        JPanel banner = new JPanel(new BorderLayout(10, 0));
        banner.setBackground(Color.WHITE);
        banner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, Theme.BORDER),
                new EmptyBorder(12, 18, 12, 18)));
        JLabel appTitle = new JLabel("Collaborative Whiteboard");
        appTitle.setFont(new Font(Theme.FONT_FAMILY, Font.BOLD, 17));
        appTitle.setForeground(Theme.INK);

        JPanel srvBox = new JPanel(new FlowLayout(FlowLayout.RIGHT, 5, 0));
        srvBox.setOpaque(false);
        JLabel srvLbl = new JLabel("Server");
        srvLbl.setForeground(Theme.TEXT_MUTED);
        srvLbl.setFont(Theme.FONT_SMALL);
        txtHost = new JTextField(initialHost, 11);
        txtHost.setFont(new Font(Theme.FONT_MONO, Font.PLAIN, 12));
        txtPort = new JTextField(String.valueOf(initialPort), 4);
        txtPort.setFont(new Font(Theme.FONT_MONO, Font.PLAIN, 12));
        srvBox.add(srvLbl);
        srvBox.add(txtHost);
        JLabel c = new JLabel(":");
        c.setForeground(Theme.TEXT_MUTED);
        srvBox.add(c);
        srvBox.add(txtPort);

        banner.add(appTitle, BorderLayout.CENTER);
        banner.add(srvBox, BorderLayout.EAST);
        root.add(banner, BorderLayout.NORTH);

        // ---- Card 1: Auth ----
        cardHost.setOpaque(false);
        cardHost.add(buildAuthCard(), "AUTH");

        // ---- Card 2: Lobby ----
        roomsModel = new DefaultTableModel(new String[]{"Code", "Room Name", "Owner", "Online", "Shapes", "Access"}, 0) {
            @Override
            public boolean isCellEditable(int r, int col) { return false; }
        };
        roomsTable = new JTable(roomsModel);
        cardHost.add(buildLobbyCard(), "LOBBY");

        root.add(cardHost, BorderLayout.CENTER);

        // Bottom Status Strip
        JPanel statusStrip = new JPanel(new BorderLayout());
        statusStrip.setBackground(Color.WHITE);
        statusStrip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.BORDER),
                new EmptyBorder(6, 14, 6, 14)));
        lblStatus.setFont(Theme.FONT_SMALL);
        lblStatus.setForeground(Theme.TEXT_MUTED);
        statusStrip.add(lblStatus, BorderLayout.CENTER);
        root.add(statusStrip, BorderLayout.SOUTH);

        setContentPane(root);
        cards.show(cardHost, "AUTH");

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (client != null) {
                    client.close();
                }
            }
        });
    }

    private JPanel buildAuthCard() {
        JPanel outer = new JPanel(new BorderLayout());
        outer.setOpaque(false);
        outer.setBorder(new EmptyBorder(18, 40, 18, 40));

        JPanel box = new JPanel(new BorderLayout(0, 12));
        box.setBackground(Color.WHITE);
        box.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER),
                new EmptyBorder(16, 20, 16, 20)));

        JTabbedPane tabs = new JTabbedPane();
        tabs.setFont(Theme.FONT_HEADING);

        // Login Tab
        JPanel loginTab = new JPanel();
        loginTab.setBackground(Color.WHITE);
        loginTab.setLayout(new BoxLayout(loginTab, BoxLayout.Y_AXIS));
        loginTab.setBorder(new EmptyBorder(12, 8, 8, 8));
        addLabeledField(loginTab, "Username:", txtLoginUser);
        loginTab.add(Box.createVerticalStrut(10));
        addLabeledField(loginTab, "Password:", txtLoginPass);
        txtLoginPass.addActionListener(e -> submitAuth(false));
        loginTab.add(Box.createVerticalStrut(14));
        JButton btnLogin = Theme.createButton("Sign In", Theme.BLUE, Color.WHITE);
        btnLogin.setAlignmentX(LEFT_ALIGNMENT);
        btnLogin.addActionListener(e -> submitAuth(false));
        loginTab.add(btnLogin);
        tabs.addTab("Sign In", loginTab);

        // Sign Up Tab
        JPanel regTab = new JPanel();
        regTab.setBackground(Color.WHITE);
        regTab.setLayout(new BoxLayout(regTab, BoxLayout.Y_AXIS));
        regTab.setBorder(new EmptyBorder(12, 8, 8, 8));
        addLabeledField(regTab, "Choose a Username (2–24 letters/numbers):", txtRegUser);
        regTab.add(Box.createVerticalStrut(10));
        addLabeledField(regTab, "Choose a Password (min 4 characters):", txtRegPass);
        txtRegPass.addActionListener(e -> submitAuth(true));
        regTab.add(Box.createVerticalStrut(14));
        JButton btnReg = Theme.createButton("Create Account & Sign In", Theme.GREEN, Color.WHITE);
        btnReg.setAlignmentX(LEFT_ALIGNMENT);
        btnReg.addActionListener(e -> submitAuth(true));
        regTab.add(btnReg);
        tabs.addTab("Create Account", regTab);

        box.add(tabs, BorderLayout.CENTER);

        // Quick 1-click Demo Logins (matching PDF Slide 4: Rahim, Karim, Nayeem)
        JPanel quickPanel = new JPanel(new BorderLayout(0, 6));
        quickPanel.setBackground(new Color(0xF8, 0xFA, 0xFC));
        quickPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER),
                new EmptyBorder(10, 12, 10, 12)));
        JLabel qLbl = new JLabel("Quick Demo Login (pre-made accounts, password 1234):");
        qLbl.setFont(new Font(Theme.FONT_FAMILY, Font.BOLD, 11));
        qLbl.setForeground(Theme.NAVY);
        quickPanel.add(qLbl, BorderLayout.NORTH);

        JPanel qBtns = new JPanel(new GridLayout(1, 3, 8, 0));
        qBtns.setOpaque(false);
        String[][] demoUsers = {
                {"Rahim (Blue)", "Rahim", "#2563EB"},
                {"Karim (Teal)", "Karim", "#0891B2"},
                {"Nayeem (Orange)", "Nayeem", "#D97706"}
        };
        for (String[] du : demoUsers) {
            Color accent = new Color(Integer.parseInt(du[2].substring(1), 16));
            JButton b = Theme.createButton("●  " + du[1], Color.WHITE, accent);
            b.setFont(new Font(Theme.FONT_FAMILY, Font.BOLD, 12));
            String uname = du[1];
            b.addActionListener(e -> {
                txtLoginUser.setText(uname);
                txtLoginPass.setText("1234");
                submitAuth(false);
            });
            qBtns.add(b);
        }
        quickPanel.add(qBtns, BorderLayout.CENTER);
        box.add(quickPanel, BorderLayout.SOUTH);

        outer.add(box, BorderLayout.CENTER);
        return outer;
    }

    private JPanel buildLobbyCard() {
        JPanel outer = new JPanel(new BorderLayout(0, 10));
        outer.setOpaque(false);
        outer.setBorder(new EmptyBorder(12, 16, 12, 16));

        // Top greeting + create/join strip
        JPanel topStrip = new JPanel(new BorderLayout(0, 8));
        topStrip.setBackground(Color.WHITE);
        topStrip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER),
                new EmptyBorder(10, 14, 10, 14)));

        JPanel userRow = new JPanel(new BorderLayout());
        userRow.setOpaque(false);
        lblWelcome.setFont(Theme.FONT_HEADING);
        lblWelcome.setForeground(Theme.NAVY);
        JButton btnSignOut = Theme.createButton("Sign Out", new Color(0x64, 0x74, 0x8B), Color.WHITE);
        btnSignOut.addActionListener(e -> signOut());
        userRow.add(lblWelcome, BorderLayout.WEST);
        userRow.add(btnSignOut, BorderLayout.EAST);

        JPanel actionGrid = new JPanel(new GridLayout(2, 1, 0, 6));
        actionGrid.setOpaque(false);

        JPanel createRow = new JPanel(new BorderLayout(6, 0));
        createRow.setOpaque(false);
        JLabel cLbl = new JLabel("New Room Name:");
        cLbl.setFont(new Font(Theme.FONT_FAMILY, Font.BOLD, 12));
        cLbl.setPreferredSize(new Dimension(115, 24));
        txtNewRoomName.setFont(Theme.FONT_BODY);
        JButton btnCreate = Theme.createButton("+ Create & Open", Theme.GREEN, Color.WHITE);
        btnCreate.addActionListener(e -> {
            if (client != null) {
                client.send(Message.of(Protocol.ROOM_CREATE).put("name", txtNewRoomName.getText().trim()));
            }
        });
        createRow.add(cLbl, BorderLayout.WEST);
        createRow.add(txtNewRoomName, BorderLayout.CENTER);
        createRow.add(btnCreate, BorderLayout.EAST);

        JPanel joinRow = new JPanel(new BorderLayout(6, 0));
        joinRow.setOpaque(false);
        JLabel jLbl = new JLabel("Invite Code:");
        jLbl.setFont(new Font(Theme.FONT_FAMILY, Font.BOLD, 12));
        jLbl.setPreferredSize(new Dimension(115, 24));
        txtJoinCode.setFont(Theme.FONT_BODY);
        txtJoinCode.addActionListener(e -> joinByCode(txtJoinCode.getText()));
        JButton btnJoinCode = Theme.createButton("Join by Code", Theme.BLUE, Color.WHITE);
        btnJoinCode.addActionListener(e -> joinByCode(txtJoinCode.getText()));
        joinRow.add(jLbl, BorderLayout.WEST);
        joinRow.add(txtJoinCode, BorderLayout.CENTER);
        joinRow.add(btnJoinCode, BorderLayout.EAST);

        actionGrid.add(createRow);
        actionGrid.add(joinRow);

        topStrip.add(userRow, BorderLayout.NORTH);
        topStrip.add(actionGrid, BorderLayout.CENTER);
        outer.add(topStrip, BorderLayout.NORTH);

        // Room list table
        JPanel tableCard = new JPanel(new BorderLayout(0, 6));
        tableCard.setBackground(Color.WHITE);
        tableCard.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(Theme.BORDER),
                new EmptyBorder(10, 14, 10, 14)));

        JPanel hdr = new JPanel(new BorderLayout());
        hdr.setOpaque(false);
        JLabel tLbl = new JLabel("Active Whiteboard Rooms (double-click to join)");
        tLbl.setFont(Theme.FONT_HEADING);
        tLbl.setForeground(Theme.NAVY);
        JPanel tblBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        tblBtns.setOpaque(false);
        JButton btnRefresh = Theme.createButton("Refresh", new Color(0xE2, 0xE8, 0xF0), Theme.TEXT_MAIN);
        btnRefresh.addActionListener(e -> requestRoomList());
        JButton btnJoinSel = Theme.createButton("Join Selected", Theme.BLUE, Color.WHITE);
        btnJoinSel.addActionListener(e -> joinSelectedRow());
        tblBtns.add(btnRefresh);
        tblBtns.add(btnJoinSel);
        hdr.add(tLbl, BorderLayout.WEST);
        hdr.add(tblBtns, BorderLayout.EAST);
        tableCard.add(hdr, BorderLayout.NORTH);

        roomsTable.setFont(Theme.FONT_BODY);
        roomsTable.setRowHeight(25);
        roomsTable.setFillsViewportHeight(true);
        roomsTable.setShowVerticalLines(false);
        roomsTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    joinSelectedRow();
                }
            }
        });
        JScrollPane sp = new JScrollPane(roomsTable);
        sp.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        tableCard.add(sp, BorderLayout.CENTER);
        outer.add(tableCard, BorderLayout.CENTER);

        return outer;
    }

    private void addLabeledField(JPanel panel, String label, JTextField field) {
        JLabel l = new JLabel(label);
        l.setFont(new Font(Theme.FONT_FAMILY, Font.BOLD, 12));
        l.setForeground(Theme.NAVY);
        l.setAlignmentX(LEFT_ALIGNMENT);
        field.setFont(Theme.FONT_BODY);
        field.setMaximumSize(new Dimension(Integer.MAX_VALUE, 32));
        field.setAlignmentX(LEFT_ALIGNMENT);
        panel.add(l);
        panel.add(Box.createVerticalStrut(4));
        panel.add(field);
    }

    public void runAutoDemo(String user, String pass, String createCode, String createName, String joinCode, int x, int y) {
        this.autoCreateCode = createCode;
        this.autoCreateName = createName;
        this.autoJoinCode = joinCode;
        this.autoJoinRetriesLeft = joinCode == null ? 0 : 8;
        this.targetX = x;
        this.targetY = y;
        txtLoginUser.setText(user);
        txtLoginPass.setText(pass);
        submitAuth(false);
    }

    private void submitAuth(boolean register) {
        String host = txtHost.getText().trim();
        int port;
        try {
            port = Integer.parseInt(txtPort.getText().trim());
        } catch (NumberFormatException ex) {
            JOptionPane.showMessageDialog(this, "Port must be a number (default 5250).", "Invalid Port", JOptionPane.WARNING_MESSAGE);
            return;
        }
        String user = register ? txtRegUser.getText().trim() : txtLoginUser.getText().trim();
        String pass = new String(register ? txtRegPass.getPassword() : txtLoginPass.getPassword());
        if (user.isEmpty() || pass.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Please enter both username and password.", "Missing Details", JOptionPane.WARNING_MESSAGE);
            return;
        }

        lblStatus.setText("Connecting to " + host + ":" + port + "...");
        new Thread(() -> {
            try {
                if (client != null) {
                    client.close();
                }
                client = new WhiteboardClient(host, port, this);
                client.connect();
                client.send(Message.of(register ? Protocol.AUTH_REGISTER : Protocol.AUTH_LOGIN)
                        .put("username", user)
                        .put("password", pass));
            } catch (IOException ex) {
                SwingUtilities.invokeLater(() -> {
                    lblStatus.setText("Could not connect to server " + host + ":" + port + " — make sure the Server is running!");
                    JOptionPane.showMessageDialog(this,
                            "Could not connect to Whiteboard Server at " + host + ":" + port
                                    + "\n\nMake sure the Server is started first.",
                            "Connection Failed", JOptionPane.ERROR_MESSAGE);
                });
            }
        }, "wb-auth-connect").start();
    }

    private void signOut() {
        if (client != null) {
            client.close();
            client = null;
        }
        signedInUser = null;
        cards.show(cardHost, "AUTH");
        lblStatus.setText("Signed out.");
    }

    private void requestRoomList() {
        if (client != null && client.isConnected()) {
            client.send(Message.of(Protocol.ROOM_LIST));
        }
    }

    private void joinByCode(String code) {
        String clean = code == null ? "" : code.trim();
        if (clean.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Enter a room invite code (for example NSTU-01).", "Missing Code", JOptionPane.WARNING_MESSAGE);
            return;
        }
        if (client != null) {
            client.send(Message.of(Protocol.ROOM_JOIN).put("roomId", clean));
        }
    }

    private void joinSelectedRow() {
        int row = roomsTable.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(this, "Click a room row in the table first.", "No Room Selected", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        joinByCode(String.valueOf(roomsModel.getValueAt(row, 0)));
    }

    @Override
    public void onMessage(Message msg) {
        SwingUtilities.invokeLater(() -> handleOnEdt(msg));
    }

    private void handleOnEdt(Message msg) {
        switch (msg.type()) {
            case Protocol.AUTH_OK -> {
                signedInUser = msg.getString("username", "User");
                lblWelcome.setText("Welcome, " + signedInUser + " — Create or Join a Whiteboard");
                lblStatus.setText(msg.getString("message", "Signed in."));
                cards.show(cardHost, "LOBBY");
                requestRoomList();

                // Automated demo flow if launched from 1_START_DEMO_ALL_IN_ONE.bat
                if (autoCreateCode != null) {
                    String code = autoCreateCode;
                    String name = autoCreateName == null ? "Project Whiteboard - NSTU" : autoCreateName;
                    autoCreateCode = null;
                    client.send(Message.of(Protocol.ROOM_CREATE).put("roomId", code).put("name", name));
                } else if (autoJoinCode != null) {
                    client.send(Message.of(Protocol.ROOM_JOIN).put("roomId", autoJoinCode));
                }
            }

            case Protocol.ROOM_LIST_RESULT -> {
                roomsModel.setRowCount(0);
                for (Map<String, Object> m : msg.getMapList("rooms")) {
                    RoomSummary rs = RoomSummary.fromMap(m);
                    roomsModel.addRow(new Object[]{
                            rs.roomId(), rs.name(), rs.owner(), rs.userCount(), rs.shapeCount(),
                            rs.locked() ? "Locked" : "Open"
                    });
                }
                lblStatus.setText("Loaded " + roomsModel.getRowCount() + " active room(s).");
            }

            case Protocol.SYNC_SNAPSHOT -> {
                autoJoinCode = null;
                autoJoinRetriesLeft = 0;
                setVisible(false);
                WhiteboardFrame wb = new WhiteboardFrame(client, signedInUser, msg, exitOnClose, () -> {
                    if (client != null && client.isConnected()) {
                        client.setListener(AuthRoomFrame.this);
                        cards.show(cardHost, "LOBBY");
                        requestRoomList();
                    } else {
                        cards.show(cardHost, "AUTH");
                    }
                    setVisible(true);
                    toFront();
                });
                if (targetX >= 0 && targetY >= 0) {
                    wb.setSize(920, 600);
                    wb.setLocation(targetX, targetY);
                    targetX = -1;
                    targetY = -1;
                } else {
                    wb.setLocationRelativeTo(null);
                }
                wb.setVisible(true);
            }

            case Protocol.ERROR -> {
                String code = msg.getString("code", "");
                if (autoJoinCode != null && Protocol.E_NOT_FOUND.equals(code) && autoJoinRetriesLeft > 0) {
                    autoJoinRetriesLeft--;
                    String retryCode = autoJoinCode;
                    lblStatus.setText("Waiting for host room " + retryCode + "...");
                    javax.swing.Timer retry = new javax.swing.Timer(450, ev -> {
                        if (client != null && client.isConnected() && autoJoinCode != null) {
                            client.send(Message.of(Protocol.ROOM_JOIN).put("roomId", retryCode));
                        }
                    });
                    retry.setRepeats(false);
                    retry.start();
                    return;
                }
                autoJoinCode = null;
                String text = msg.getString("message", "Request failed.");
                lblStatus.setText("Notice: " + text);
                JOptionPane.showMessageDialog(this, text, "Notice", JOptionPane.WARNING_MESSAGE);
            }

            default -> {
            }
        }
    }

    @Override
    public void onDisconnected(String reason) {
        SwingUtilities.invokeLater(() -> {
            lblStatus.setText(reason);
            cards.show(cardHost, "AUTH");
        });
    }
}
