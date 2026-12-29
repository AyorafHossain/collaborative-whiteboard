package com.ds.whiteboard;

import com.ds.whiteboard.client.ui.AuthRoomFrame;
import com.ds.whiteboard.common.protocol.Protocol;

import javax.swing.SwingUtilities;

/**
 * Client entry point. Supports normal manual login or automated multi-window demo args.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) {
        String host = "127.0.0.1";
        int port = Protocol.DEFAULT_PORT;
        String autoUser = null;
        String autoPass = "1234";
        String autoCreateCode = null;
        String autoCreateName = "Project Whiteboard - NSTU";
        String autoJoinCode = null;
        int x = -1;
        int y = -1;

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--host" -> { if (i + 1 < args.length) host = args[++i]; }
                case "--port" -> { if (i + 1 < args.length) port = Integer.parseInt(args[++i]); }
                case "--auto-user" -> { if (i + 1 < args.length) autoUser = args[++i]; }
                case "--auto-pass" -> { if (i + 1 < args.length) autoPass = args[++i]; }
                case "--auto-create-code" -> { if (i + 1 < args.length) autoCreateCode = args[++i]; }
                case "--auto-create-name" -> { if (i + 1 < args.length) autoCreateName = args[++i]; }
                case "--auto-join-code" -> { if (i + 1 < args.length) autoJoinCode = args[++i]; }
                case "--x" -> { if (i + 1 < args.length) x = Integer.parseInt(args[++i]); }
                case "--y" -> { if (i + 1 < args.length) y = Integer.parseInt(args[++i]); }
                default -> {
                    if (!args[i].startsWith("--") && host.equals("127.0.0.1")) {
                        host = args[i];
                    }
                }
            }
        }

        String fHost = host;
        int fPort = port;
        String fUser = autoUser;
        String fPass = autoPass;
        String fCreateCode = autoCreateCode;
        String fCreateName = autoCreateName;
        String fJoinCode = autoJoinCode;
        int fX = x;
        int fY = y;

        SwingUtilities.invokeLater(() -> {
            AuthRoomFrame frame = new AuthRoomFrame(fHost, fPort, true);
            frame.setVisible(true);
            if (fUser != null) {
                frame.runAutoDemo(fUser, fPass, fCreateCode, fCreateName, fJoinCode, fX, fY);
            }
        });
    }
}
