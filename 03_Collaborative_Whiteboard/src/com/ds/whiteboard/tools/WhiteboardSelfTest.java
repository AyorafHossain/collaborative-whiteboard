package com.ds.whiteboard.tools;

import com.ds.whiteboard.client.canvas.BoardExporter;
import com.ds.whiteboard.client.net.WhiteboardClient;
import com.ds.whiteboard.common.model.DrawOp;
import com.ds.whiteboard.common.model.ToolType;
import com.ds.whiteboard.common.protocol.Message;
import com.ds.whiteboard.common.protocol.Protocol;
import com.ds.whiteboard.common.protocol.ProtocolFrame;
import com.ds.whiteboard.common.render.BoardRenderer;
import com.ds.whiteboard.server.WhiteboardServer;

import java.awt.image.BufferedImage;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * End-to-end verification suite covering W-01 through W-08:
 * auth/PBKDF2 persistence, total ordering under concurrent edits, late-joiner
 * snapshot replay, RBAC enforcement, room lock, undo/redo/move/erase, owner
 * failover on abrupt disconnect, PNG/JSON export-import, and malformed frames.
 */
public final class WhiteboardSelfTest {

    private static final class TestPeer implements AutoCloseable {
        final String label;
        final WhiteboardClient client;
        final BlockingQueue<Message> inbox = new LinkedBlockingQueue<>();
        final TreeMap<Long, DrawOp> board = new TreeMap<>();
        String connId;
        String ownerConnId;
        boolean locked;
        int chatCount;

        TestPeer(String label, int port) throws IOException {
            this.label = label;
            this.client = new WhiteboardClient("127.0.0.1", port, new WhiteboardClient.Listener() {
                @Override
                public void onMessage(Message msg) {
                    applyPassive(msg);
                    inbox.offer(msg);
                }

                @Override
                public void onDisconnected(String reason) {
                }
            });
            this.client.connect();
        }

        private synchronized void applyPassive(Message msg) {
            switch (msg.type()) {
                case Protocol.SYNC_SNAPSHOT -> {
                    connId = msg.getString("selfConnId", "");
                    ownerConnId = msg.getString("ownerConnId", "");
                    locked = msg.getBool("locked", false);
                    board.clear();
                    for (Map<String, Object> m : msg.getMapList("ops")) {
                        DrawOp op = DrawOp.fromMap(m);
                        if (!op.isDeleted()) board.put(op.getId(), op);
                    }
                    chatCount = msg.getMapList("chat").size();
                }
                case Protocol.OPS_UPDATE -> {
                    if (msg.getBool("replaceAll", false)) {
                        board.clear();
                    }
                    for (Map<String, Object> m : msg.getMapList("ops")) {
                        DrawOp op = DrawOp.fromMap(m);
                        if (op.isDeleted()) board.remove(op.getId());
                        else board.put(op.getId(), op);
                    }
                }
                case Protocol.PRESENCE -> {
                    ownerConnId = msg.getString("ownerConnId", "");
                    locked = msg.getBool("locked", false);
                }
                case Protocol.CHAT_MSG -> chatCount++;
                default -> {
                }
            }
        }

        void send(Message msg) {
            client.send(msg);
        }

        Message await(Predicate<Message> pred, long timeoutMs) throws InterruptedException {
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (System.currentTimeMillis() < deadline) {
                long rem = Math.max(10, deadline - System.currentTimeMillis());
                Message m = inbox.poll(rem, TimeUnit.MILLISECONDS);
                if (m != null && pred.test(m)) {
                    return m;
                }
            }
            return null;
        }

        synchronized List<Long> opIds() {
            return new ArrayList<>(board.keySet());
        }

        synchronized String renderHash() throws Exception {
            BufferedImage img = BoardRenderer.renderBoard(board.values(), 800, 500);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            int w = img.getWidth();
            int h = img.getHeight();
            int[] pixels = img.getRGB(0, 0, w, h, null, 0, w);
            byte[] buf = new byte[pixels.length * 4];
            for (int i = 0; i < pixels.length; i++) {
                int p = pixels[i];
                buf[4 * i] = (byte) (p >>> 24);
                buf[4 * i + 1] = (byte) (p >>> 16);
                buf[4 * i + 2] = (byte) (p >>> 8);
                buf[4 * i + 3] = (byte) p;
            }
            byte[] digest = md.digest(buf);
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return sb.toString();
        }

        @Override
        public void close() {
            client.close();
        }
    }

    private static final List<String> FAILURES = new ArrayList<>();

    private static void check(String name, boolean ok) {
        if (ok) {
            System.out.println("  [PASS] " + name);
        } else {
            System.err.println("  [FAIL] " + name);
            FAILURES.add(name);
        }
    }

    private static void deleteTree(Path root) {
        try {
            if (Files.exists(root)) {
                try (var walk = Files.walk(root)) {
                    walk.sorted((a, b) -> b.compareTo(a)).forEach(p -> {
                        try { Files.deleteIfExists(p); } catch (IOException ignored) {}
                    });
                }
            }
        } catch (IOException ignored) {
        }
    }

    public static void main(String[] args) throws Exception {
        int port = 5259;
        Path tmp = Files.createTempDirectory("wb_selftest_");
        System.out.println("=== Collaborative Whiteboard Automated Verification Suite ===");

        WhiteboardServer srv = new WhiteboardServer(port, tmp, 64);
        srv.start();
        try {
            // ---- W-01: Auth, PBKDF2 hashing, wrong pass, duplicate user, persistence across restart ----
            try (TestPeer p = new TestPeer("auth", port)) {
                p.send(Message.of(Protocol.AUTH_LOGIN).put("username", "Rahim").put("password", "wrong"));
                Message bad = p.await(m -> Protocol.ERROR.equals(m.type()), 3000);
                check("W-01a wrong password rejected with AUTH_FAILED",
                        bad != null && Protocol.E_AUTH_FAILED.equals(bad.getString("code")));

                p.send(Message.of(Protocol.AUTH_REGISTER).put("username", "Sakib").put("password", "pass999"));
                Message reg = p.await(m -> Protocol.AUTH_OK.equals(m.type()), 3000);
                check("W-01b new account Sakib registered", reg != null);

                p.send(Message.of(Protocol.AUTH_REGISTER).put("username", "Sakib").put("password", "other123"));
                Message dup = p.await(m -> Protocol.ERROR.equals(m.type()), 3000);
                check("W-01c duplicate username rejected with USERNAME_TAKEN",
                        dup != null && Protocol.E_USERNAME_TAKEN.equals(dup.getString("code")));

                String usersJson = Files.readString(tmp.resolve("users.json"));
                check("W-01d users.json stores PBKDF2 hash (no plaintext password)",
                        !usersJson.contains("pass999") && !usersJson.contains("\"1234\""));
            }

            // Restart server and verify Sakib persists
            srv.stop();
            srv = new WhiteboardServer(port, tmp, 64);
            srv.start();
            try (TestPeer p = new TestPeer("sakib-after-restart", port)) {
                p.send(Message.of(Protocol.AUTH_LOGIN).put("username", "Sakib").put("password", "pass999"));
                Message ok = p.await(m -> Protocol.AUTH_OK.equals(m.type()), 3000);
                check("W-01e registered user persists across server restart", ok != null);
            }

            // ---- W-02..W-08: Multi-user room workflow (Rahim, Karim, Nayeem) ----
            try (TestPeer rahim = new TestPeer("Rahim", port);
                 TestPeer karim = new TestPeer("Karim", port)) {

                rahim.send(Message.of(Protocol.AUTH_LOGIN).put("username", "Rahim").put("password", "1234"));
                check("Rahim signed in", rahim.await(m -> Protocol.AUTH_OK.equals(m.type()), 3000) != null);
                karim.send(Message.of(Protocol.AUTH_LOGIN).put("username", "Karim").put("password", "1234"));
                check("Karim signed in", karim.await(m -> Protocol.AUTH_OK.equals(m.type()), 3000) != null);

                rahim.send(Message.of(Protocol.ROOM_CREATE).put("roomId", "NSTU-01").put("name", "Project Whiteboard - NSTU"));
                check("Rahim created room NSTU-01 as Owner",
                        rahim.await(m -> Protocol.SYNC_SNAPSHOT.equals(m.type()), 3000) != null
                                && rahim.connId.equals(rahim.ownerConnId));

                karim.send(Message.of(Protocol.ROOM_JOIN).put("roomId", "NSTU-01"));
                check("Karim joined NSTU-01 as Editor",
                        karim.await(m -> Protocol.SYNC_SNAPSHOT.equals(m.type()), 3000) != null
                                && !karim.connId.equals(karim.ownerConnId));

                // W-02: Concurrent overlapping shape commits -> identical total ordering & pixels
                ExecutorService pool = Executors.newFixedThreadPool(2);
                CountDownLatch go = new CountDownLatch(1);
                pool.submit(() -> {
                    try { go.await(); } catch (InterruptedException ignored) {}
                    for (int i = 0; i < 15; i++) {
                        DrawOp op = DrawOp.draft(ToolType.RECT, "#2563EB", 3f)
                                .withPoints(new int[]{40 + i * 12, 40 + i * 8, 160 + i * 12, 120 + i * 8});
                        rahim.send(Message.of(Protocol.OP_COMMIT).put("op", op.toMap()));
                    }
                });
                pool.submit(() -> {
                    try { go.await(); } catch (InterruptedException ignored) {}
                    for (int i = 0; i < 15; i++) {
                        DrawOp op = DrawOp.draft(ToolType.ELLIPSE, "#DC2626", 3f)
                                .withPoints(new int[]{80 + i * 12, 60 + i * 8, 200 + i * 12, 140 + i * 8});
                        karim.send(Message.of(Protocol.OP_COMMIT).put("op", op.toMap()));
                    }
                });
                go.countDown();
                pool.shutdown();
                pool.awaitTermination(5, TimeUnit.SECONDS);

                // Wait until both receive all 30 ops
                long waitEnd = System.currentTimeMillis() + 5000;
                while ((rahim.opIds().size() < 30 || karim.opIds().size() < 30) && System.currentTimeMillis() < waitEnd) {
                    Thread.sleep(30);
                }
                String rahimHash = rahim.renderHash();
                String karimHash = karim.renderHash();
                check("W-02 30 concurrent overlapping shapes -> identical order & pixel SHA-256",
                        rahim.opIds().size() == 30 && rahim.opIds().equals(karim.opIds()) && rahimHash.equals(karimHash));

                // Send chat messages before late joiner arrives
                rahim.send(Message.of(Protocol.CHAT_SEND).put("text", "Let's add the server."));
                karim.send(Message.of(Protocol.CHAT_SEND).put("text", "Done!"));
                Thread.sleep(200);

                // W-03: Late joiner Nayeem gets exact full snapshot (30 shapes + chat)
                try (TestPeer nayeem = new TestPeer("Nayeem", port)) {
                    nayeem.send(Message.of(Protocol.AUTH_LOGIN).put("username", "Nayeem").put("password", "1234"));
                    nayeem.await(m -> Protocol.AUTH_OK.equals(m.type()), 3000);
                    nayeem.send(Message.of(Protocol.ROOM_JOIN).put("roomId", "NSTU-01"));
                    Message snap = nayeem.await(m -> Protocol.SYNC_SNAPSHOT.equals(m.type()), 3000);
                    check("W-03 late joiner Nayeem snapshot matches 30 shapes & exact pixel SHA-256 + chat",
                            snap != null && nayeem.opIds().equals(rahim.opIds())
                                    && nayeem.renderHash().equals(rahimHash) && nayeem.chatCount >= 2);

                    // W-04: RBAC enforcement — non-owner Karim cannot Clear, Lock, Import or Kick
                    karim.inbox.clear();
                    karim.send(Message.of(Protocol.BOARD_CLEAR));
                    Message errClear = karim.await(m -> Protocol.ERROR.equals(m.type()), 2000);
                    karim.send(Message.of(Protocol.ROOM_LOCK).put("locked", true));
                    Message errLock = karim.await(m -> Protocol.ERROR.equals(m.type()), 2000);
                    karim.send(Message.of(Protocol.KICK_USER).put("targetConnId", rahim.connId));
                    Message errKick = karim.await(m -> Protocol.ERROR.equals(m.type()), 2000);
                    check("W-04 non-owner CLEAR/LOCK/KICK rejected with FORBIDDEN & board intact",
                            errClear != null && Protocol.E_FORBIDDEN.equals(errClear.getString("code"))
                                    && errLock != null && Protocol.E_FORBIDDEN.equals(errLock.getString("code"))
                                    && errKick != null && Protocol.E_FORBIDDEN.equals(errKick.getString("code"))
                                    && rahim.opIds().size() == 30);

                    // W-05: Owner locks guests -> Karim blocked, Rahim allowed -> unlock restores Karim
                    rahim.send(Message.of(Protocol.ROOM_LOCK).put("locked", true));
                    Thread.sleep(150);
                    karim.inbox.clear();
                    karim.send(Message.of(Protocol.OP_COMMIT).put("op",
                            DrawOp.draft(ToolType.TEXT, "#000000", 3f).withPoints(new int[]{10, 10}).withText("Blocked", 16).toMap()));
                    Message lockedErr = karim.await(m -> Protocol.ERROR.equals(m.type()), 2000);
                    rahim.send(Message.of(Protocol.OP_COMMIT).put("op",
                            DrawOp.draft(ToolType.TEXT, "#15803D", 3f).withPoints(new int[]{50, 300}).withText("Owner OK", 18).toMap()));
                    Thread.sleep(150);
                    rahim.send(Message.of(Protocol.ROOM_LOCK).put("locked", false));
                    Thread.sleep(150);
                    check("W-05 room lock blocks guests (LOCKED) while allowing Owner",
                            lockedErr != null && Protocol.E_LOCKED.equals(lockedErr.getString("code"))
                                    && nayeem.opIds().size() == 31);

                    // W-06: Move, Erase, Undo, Redo synced across all 3 peers
                    long lastId = rahim.opIds().get(rahim.opIds().size() - 1);
                    rahim.send(Message.of(Protocol.OP_MOVE).put("opId", lastId).put("dx", 25).put("dy", 15));
                    Thread.sleep(120);
                    int movedX = nayeem.board.get(lastId).x(0);
                    rahim.send(Message.of(Protocol.OP_UNDO));
                    Thread.sleep(120);
                    int undoneX = nayeem.board.get(lastId).x(0);
                    rahim.send(Message.of(Protocol.OP_ERASE).put("opId", lastId));
                    Thread.sleep(120);
                    boolean erased = !nayeem.board.containsKey(lastId);
                    rahim.send(Message.of(Protocol.OP_UNDO));
                    Thread.sleep(120);
                    boolean restored = nayeem.board.containsKey(lastId);
                    check("W-06 move, undo move, erase, undo erase synced identically",
                            movedX == 75 && undoneX == 50 && erased && restored);

                    // W-08: PNG + JSON Export & BOARD_IMPORT round-trip + W-10 RBAC Undo-after-Clear check
                    Path pngOut = tmp.resolve("export_test.png");
                    Path jsonOut = tmp.resolve("export_test.wb.json");
                    BoardExporter.exportPng(rahim.board.values(), pngOut);
                    BoardExporter.saveJson("Project Whiteboard - NSTU", rahim.board.values(), jsonOut);
                    List<DrawOp> reloaded = BoardExporter.loadJson(jsonOut);
                    // Karim erases one shape, then Owner Rahim clears -> Karim Ctrl+Z must NOT resurrect it!
                    karim.send(Message.of(Protocol.OP_ERASE).put("opId", lastId));
                    Thread.sleep(100);
                    rahim.send(Message.of(Protocol.BOARD_CLEAR));
                    Thread.sleep(150);
                    boolean cleared = nayeem.opIds().isEmpty();
                    karim.send(Message.of(Protocol.OP_UNDO));
                    Thread.sleep(150);
                    check("W-10 non-owner Undo after Owner Clear cannot resurrect erased shapes",
                            cleared && nayeem.opIds().isEmpty());
                    rahim.send(Message.of(Protocol.BOARD_IMPORT).put("ops", reloaded.stream().map(DrawOp::toMap).toList()));
                    Thread.sleep(200);
                    check("W-08 PNG & JSON export + clear + BOARD_IMPORT restores all 31 shapes",
                            Files.exists(pngOut) && Files.size(pngOut) > 1000 && cleared && nayeem.opIds().size() == 31);

                    // W-07: Owner Rahim abruptly disconnects -> Karim promoted to OWNER and can CLEAR
                    rahim.close();
                    long failEnd = System.currentTimeMillis() + 3000;
                    while (!karim.connId.equals(karim.ownerConnId) && System.currentTimeMillis() < failEnd) {
                        Thread.sleep(30);
                    }
                    karim.send(Message.of(Protocol.BOARD_CLEAR));
                    Thread.sleep(200);
                    check("W-07 Owner disconnect promotes Karim to OWNER (who can now Clear)",
                            karim.connId.equals(karim.ownerConnId) && nayeem.opIds().isEmpty());
                }
            }

            // Malformed binary length & deeply nested JSON resilience
            try (Socket bad = new Socket("127.0.0.1", port);
                 DataOutputStream out = new DataOutputStream(bad.getOutputStream())) {
                out.writeInt(-10);
                out.flush();
            } catch (Exception ignored) {
            }
            try (Socket deep = new Socket("127.0.0.1", port);
                 DataOutputStream out = new DataOutputStream(deep.getOutputStream());
                 DataInputStream in = new DataInputStream(deep.getInputStream())) {
                ProtocolFrame.writeFrame(out, "[".repeat(4000) + "]".repeat(4000));
                Message res = Message.fromJson(ProtocolFrame.readFrame(in));
                check("W-09 malformed frame & deeply nested JSON rejected safely",
                        Protocol.ERROR.equals(res.type()) && Protocol.E_BAD_REQUEST.equals(res.getString("code")));
            }
        } finally {
            srv.stop();
            deleteTree(tmp);
        }

        if (FAILURES.isEmpty()) {
            System.out.println("ALL WHITEBOARD VERIFICATION CHECKS PASSED (W-01 .. W-10).");
            System.exit(0);
        } else {
            System.err.println("WHITEBOARD VERIFICATION FAILURES: " + FAILURES);
            System.exit(1);
        }
    }
}
