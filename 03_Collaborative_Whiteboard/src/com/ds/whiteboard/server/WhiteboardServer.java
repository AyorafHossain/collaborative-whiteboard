package com.ds.whiteboard.server;

import com.ds.whiteboard.common.protocol.Message;
import com.ds.whiteboard.common.protocol.Protocol;
import com.ds.whiteboard.common.protocol.ProtocolFrame;
import com.ds.whiteboard.server.auth.AuthService;
import com.ds.whiteboard.server.room.RoomManager;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.BindException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Multi-room Collaborative Whiteboard & Chat TCP server (default port 5250).
 * Uses bounded core==max worker pool with allowCoreThreadTimeOut so persistent
 * connections are never starved in the queue.
 */
public final class WhiteboardServer {

    public record ActivityEntry(String time, String actor, String action, String detail) {
    }

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final int MAX_LOGS = 200;

    private final int port;
    private final AuthService authService;
    private final RoomManager roomManager = new RoomManager();
    private final ThreadPoolExecutor executor;
    private final ConcurrentHashMap<String, ClientConnection> connections = new ConcurrentHashMap<>();
    private final Deque<ActivityEntry> activityLog = new ArrayDeque<>(MAX_LOGS);
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicInteger connSeq = new AtomicInteger(1);

    private ServerSocket serverSocket;
    private Thread acceptThread;

    public WhiteboardServer(int port, Path dataDir, int maxClients) throws IOException {
        this.port = port;
        this.authService = new AuthService(dataDir);
        int workers = Math.max(4, maxClients);
        AtomicInteger workerSeq = new AtomicInteger(1);
        ThreadFactory tf = r -> {
            Thread t = new Thread(r, "wb-worker-" + workerSeq.getAndIncrement());
            t.setDaemon(true);
            return t;
        };
        this.executor = new ThreadPoolExecutor(
                workers, workers, 60L, TimeUnit.SECONDS, new ArrayBlockingQueue<>(32), tf);
        this.executor.allowCoreThreadTimeOut(true);
    }

    public void start() throws IOException {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        serverSocket = new ServerSocket(port, 128);
        acceptThread = new Thread(this::acceptLoop, "wb-acceptor");
        acceptThread.start();
        log("Server", "START", "Listening on port " + port + " (LAN " + detectLanIp() + ":" + port + ")");
        System.out.printf("[WhiteboardServer] Listening on port %d | Users=%d | LAN=%s:%d%n",
                port, authService.userCount(), detectLanIp(), port);
    }

    private void acceptLoop() {
        while (running.get()) {
            Socket socket;
            try {
                socket = serverSocket.accept();
            } catch (SocketException e) {
                if (!running.get()) {
                    break;
                }
                continue;
            } catch (IOException e) {
                log("Server", "ACCEPT_ERR", e.getMessage());
                continue;
            }

            try {
                socket.setTcpNoDelay(true);
                socket.setKeepAlive(true);
                socket.setSoTimeout(600_000);
            } catch (SocketException ignored) {
            }

            String id = "U-" + String.format("%03d", connSeq.getAndIncrement());
            try {
                executor.execute(new ClientConnection(id, socket, authService, roomManager, this));
            } catch (RejectedExecutionException ex) {
                sendFullAndClose(socket);
            }
        }
    }

    private void sendFullAndClose(Socket socket) {
        log("Server", "REJECT", "Server full for " + socket.getInetAddress().getHostAddress());
        try (Socket s = socket; DataOutputStream out = new DataOutputStream(s.getOutputStream())) {
            ProtocolFrame.writeFrame(out, Message.of(Protocol.ERROR)
                    .put("code", Protocol.E_SERVER_FULL)
                    .put("message", "Server is currently full. Please retry shortly.")
                    .toJson());
        } catch (IOException ignored) {
        }
    }

    public void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        try {
            if (serverSocket != null) {
                serverSocket.close();
            }
        } catch (IOException ignored) {
        }
        for (ClientConnection c : connections.values()) {
            c.closeQuietly();
        }
        executor.shutdownNow();
        System.out.println("[WhiteboardServer] Shutdown complete.");
    }

    void registerConnection(ClientConnection conn) {
        connections.put(conn.getConnId(), conn);
    }

    void unregisterConnection(ClientConnection conn) {
        connections.remove(conn.getConnId());
    }

    public void log(String actor, String action, String detail) {
        ActivityEntry entry = new ActivityEntry(
                LocalTime.now().format(TIME_FMT),
                actor == null ? "-" : actor,
                action == null ? "-" : action,
                detail == null ? "" : detail);
        synchronized (activityLog) {
            activityLog.addFirst(entry);
            while (activityLog.size() > MAX_LOGS) {
                activityLog.removeLast();
            }
        }
    }

    public List<ActivityEntry> recentLogs(int limit) {
        synchronized (activityLog) {
            List<ActivityEntry> out = new ArrayList<>(Math.min(limit, activityLog.size()));
            int count = 0;
            for (ActivityEntry e : activityLog) {
                if (count++ >= limit) break;
                out.add(e);
            }
            return out;
        }
    }

    public int getPort() { return port; }
    public AuthService getAuthService() { return authService; }
    public RoomManager getRoomManager() { return roomManager; }
    public ThreadPoolExecutor getExecutor() { return executor; }
    public int getConnectionCount() { return connections.size(); }

    public static String detectLanIp() {
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                if (!ni.isUp() || ni.isLoopback() || ni.isVirtual()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress addr = addrs.nextElement();
                    if (addr instanceof Inet4Address && addr.isSiteLocalAddress()) {
                        return addr.getHostAddress();
                    }
                }
            }
        } catch (SocketException ignored) {
        }
        return "127.0.0.1";
    }

    public static void main(String[] args) {
        int port = Protocol.DEFAULT_PORT;
        int maxClients = 64;
        boolean headless = false;
        Path dataDir = Paths.get("data");

        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--port" -> { if (i + 1 < args.length) port = Integer.parseInt(args[++i]); }
                case "--data" -> { if (i + 1 < args.length) dataDir = Paths.get(args[++i]); }
                case "--max-clients" -> { if (i + 1 < args.length) maxClients = Integer.parseInt(args[++i]); }
                case "--headless" -> headless = true;
                default -> { }
            }
        }

        try {
            WhiteboardServer server = new WhiteboardServer(port, dataDir, maxClients);
            Runtime.getRuntime().addShutdownHook(new Thread(server::stop, "wb-shutdown"));
            server.start();
            if (!headless) {
                SwingUtilities.invokeLater(() -> {
                    ServerDashboardFrame frame = new ServerDashboardFrame(server);
                    frame.setVisible(true);
                });
            }
        } catch (IOException e) {
            System.err.println("[WhiteboardServer] Failed to start: " + e.getMessage());
            if (!headless) {
                String msg = (e instanceof BindException)
                        ? "Port " + port + " is already in use.\n\nThe Whiteboard Server is probably already running\n"
                          + "(check your taskbar), or another app is using port " + port + "."
                        : "The Whiteboard Server could not start:\n" + e.getMessage();
                JOptionPane.showMessageDialog(null, msg, "Whiteboard Server", JOptionPane.ERROR_MESSAGE);
            }
            System.exit(1);
        }
    }
}
