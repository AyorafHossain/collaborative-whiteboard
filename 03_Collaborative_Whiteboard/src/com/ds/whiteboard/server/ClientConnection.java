package com.ds.whiteboard.server;

import com.ds.whiteboard.common.model.DrawOp;
import com.ds.whiteboard.common.model.RoomSummary;
import com.ds.whiteboard.common.protocol.Message;
import com.ds.whiteboard.common.protocol.Protocol;
import com.ds.whiteboard.common.protocol.ProtocolFrame;
import com.ds.whiteboard.server.auth.AuthService;
import com.ds.whiteboard.server.room.RoomContext;
import com.ds.whiteboard.server.room.RoomManager;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Handles one client's persistent TCP connection using a dedicated bounded outbound
 * send queue so a slow peer can never block room broadcasts for healthy peers.
 */
public final class ClientConnection implements Runnable {

    private static final int OUTBOUND_CAPACITY = 256;
    private static final int DROPPABLE_HIGH_WATER = 160;

    private final String connId;
    private final Socket socket;
    private final AuthService authService;
    private final RoomManager roomManager;
    private final WhiteboardServer server;

    private final ArrayBlockingQueue<String> outbound = new ArrayBlockingQueue<>(OUTBOUND_CAPACITY);
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private volatile AuthService.UserProfile user;
    private volatile RoomContext currentRoom;

    public ClientConnection(
            String connId,
            Socket socket,
            AuthService authService,
            RoomManager roomManager,
            WhiteboardServer server) {
        this.connId = connId;
        this.socket = socket;
        this.authService = authService;
        this.roomManager = roomManager;
        this.server = server;
    }

    public String getConnId() {
        return connId;
    }

    public String getRemoteAddress() {
        return socket.getInetAddress().getHostAddress() + ":" + socket.getPort();
    }

    public AuthService.UserProfile getUser() {
        return user;
    }

    public void send(Message msg) {
        sendRaw(msg.toJson(), false);
    }

    public void sendError(String code, String text) {
        send(Message.of(Protocol.ERROR).put("code", code).put("message", text));
    }

    /**
     * Enqueues a serialized JSON frame for asynchronous sending.
     * Ephemeral events (CURSOR / PREVIEW) are dropped first if this client falls behind.
     */
    public void sendRaw(String json, boolean droppable) {
        if (closed.get()) {
            return;
        }
        if (droppable && outbound.size() >= DROPPABLE_HIGH_WATER) {
            return;
        }
        if (!outbound.offer(json)) {
            if (!droppable) {
                // Client is severely stalled and cannot drain critical updates: disconnect cleanly
                server.log(connId, "DISCONNECT", "slow outbound queue full");
                closeQuietly();
            }
        }
    }

    public void clearRoomReference(RoomContext kickedFrom) {
        if (this.currentRoom == kickedFrom) {
            this.currentRoom = null;
        }
    }

    @Override
    public void run() {
        server.registerConnection(this);
        Thread writerThread = null;
        try (Socket s = socket;
             DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
             DataOutputStream out = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()))) {

            writerThread = new Thread(() -> runWriterLoop(out), "wb-writer-" + connId);
            writerThread.setDaemon(true);
            writerThread.start();

            while (!closed.get() && !Thread.currentThread().isInterrupted()) {
                String rawJson;
                try {
                    rawJson = ProtocolFrame.readFrame(in);
                } catch (EOFException | SocketException | SocketTimeoutException e) {
                    break;
                } catch (IOException e) {
                    server.log(connId, "BAD_FRAME", e.getMessage());
                    sendError(Protocol.E_BAD_REQUEST, "Malformed frame: " + e.getMessage());
                    Thread.sleep(50);
                    break;
                }

                try {
                    Message msg = Message.fromJson(rawJson);
                    dispatch(msg);
                } catch (IllegalArgumentException e) {
                    server.log(connId, "BAD_JSON", e.getMessage());
                    sendError(Protocol.E_BAD_REQUEST, "Invalid message: " + e.getMessage());
                } catch (Exception e) {
                    server.log(connId, "ERROR", e.getMessage());
                    sendError(Protocol.E_SERVER_ERROR, "Server error: " + e.getMessage());
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {
        } finally {
            closed.set(true);
            RoomContext room = currentRoom;
            currentRoom = null;
            if (room != null) {
                room.leave(this, "disconnected.");
            }
            if (writerThread != null) {
                writerThread.interrupt();
            }
            server.unregisterConnection(this);
        }
    }

    private void runWriterLoop(DataOutputStream out) {
        try {
            while (!closed.get() || !outbound.isEmpty()) {
                String frame = outbound.poll(300, TimeUnit.MILLISECONDS);
                if (frame == null) {
                    if (closed.get()) {
                        break;
                    }
                    continue;
                }
                ProtocolFrame.writeFrame(out, frame);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {
            closeQuietly();
        }
    }

    private void dispatch(Message msg) {
        String type = msg.type();
        switch (type) {
            case Protocol.PING -> send(Message.of(Protocol.PONG)
                    .put("clientTs", msg.getLong("clientTs", 0))
                    .put("serverTs", System.currentTimeMillis()));

            case Protocol.AUTH_REGISTER -> {
                AuthService.AuthResult res = authService.register(
                        msg.getString("username"), msg.getString("password"), msg.getString("color"));
                handleAuthResult(res, "REGISTER");
            }

            case Protocol.AUTH_LOGIN -> {
                AuthService.AuthResult res = authService.login(
                        msg.getString("username"), msg.getString("password"));
                handleAuthResult(res, "LOGIN");
            }

            case Protocol.AUTH_RESUME -> {
                AuthService.AuthResult res = authService.resume(msg.getString("token"));
                handleAuthResult(res, "RESUME");
            }

            case Protocol.ROOM_LIST -> {
                if (!requireAuth()) return;
                List<Map<String, Object>> list = new ArrayList<>();
                for (RoomSummary rs : roomManager.listSummaries()) {
                    list.add(rs.toMap());
                }
                send(Message.of(Protocol.ROOM_LIST_RESULT).put("rooms", list));
            }

            case Protocol.ROOM_CREATE -> {
                if (!requireAuth()) return;
                leaveCurrentRoom("left the whiteboard.");
                RoomContext room = roomManager.createRoom(msg.getString("name"), msg.getString("roomId"));
                currentRoom = room;
                room.join(this, user);
                server.log(user.displayName(), "ROOM_CREATE", room.getRoomId() + " (" + room.getName() + ")");
            }

            case Protocol.ROOM_JOIN -> {
                if (!requireAuth()) return;
                String code = msg.getString("roomId", "");
                RoomContext room = roomManager.getRoom(code);
                if (room == null) {
                    sendError(Protocol.E_NOT_FOUND, "No whiteboard room found with code \"" + code + "\".");
                    return;
                }
                leaveCurrentRoom("left the whiteboard.");
                currentRoom = room;
                room.join(this, user);
                server.log(user.displayName(), "ROOM_JOIN", room.getRoomId());
            }

            case Protocol.ROOM_LEAVE -> {
                if (!requireAuth()) return;
                leaveCurrentRoom("left the whiteboard.");
                send(Message.of(Protocol.LEFT_ROOM));
            }

            case Protocol.OP_PREVIEW -> {
                RoomContext room = requireRoom();
                if (room == null) return;
                DrawOp draft = DrawOp.fromMap(msg.getMap("op"));
                room.relayPreview(this, draft);
            }

            case Protocol.PREVIEW_END -> {
                RoomContext room = requireRoom();
                if (room == null) return;
                room.relayPreviewEnd(this);
            }

            case Protocol.OP_COMMIT -> {
                RoomContext room = requireRoom();
                if (room == null) return;
                DrawOp draft = DrawOp.fromMap(msg.getMap("op"));
                if (room.commitOp(this, draft)) {
                    server.log(user.displayName(), "DRAW", draft.getType().name() + " in " + room.getRoomId());
                }
            }

            case Protocol.OP_MOVE -> {
                RoomContext room = requireRoom();
                if (room == null) return;
                room.moveOp(this, msg.getLong("opId", -1), msg.getInt("dx", 0), msg.getInt("dy", 0));
            }

            case Protocol.OP_ERASE -> {
                RoomContext room = requireRoom();
                if (room == null) return;
                room.eraseOp(this, msg.getLong("opId", -1));
            }

            case Protocol.OP_UNDO -> {
                RoomContext room = requireRoom();
                if (room == null) return;
                room.undo(this);
            }

            case Protocol.OP_REDO -> {
                RoomContext room = requireRoom();
                if (room == null) return;
                room.redo(this);
            }

            case Protocol.BOARD_CLEAR -> {
                RoomContext room = requireRoom();
                if (room == null) return;
                if (room.clearBoard(this)) {
                    server.log(user.displayName(), "CLEAR", room.getRoomId());
                }
            }

            case Protocol.BOARD_IMPORT -> {
                RoomContext room = requireRoom();
                if (room == null) return;
                List<DrawOp> ops = new ArrayList<>();
                for (Map<String, Object> m : msg.getMapList("ops")) {
                    ops.add(DrawOp.fromMap(m));
                }
                if (room.importBoard(this, ops)) {
                    server.log(user.displayName(), "IMPORT", ops.size() + " shapes into " + room.getRoomId());
                }
            }

            case Protocol.ROOM_LOCK -> {
                RoomContext room = requireRoom();
                if (room == null) return;
                room.setLocked(this, msg.getBool("locked", false));
            }

            case Protocol.KICK_USER -> {
                RoomContext room = requireRoom();
                if (room == null) return;
                ClientConnection kicked = room.kickUser(this, msg.getString("targetConnId", ""));
                if (kicked != null) {
                    kicked.clearRoomReference(room);
                }
            }

            case Protocol.CURSOR -> {
                RoomContext room = currentRoom;
                if (room != null) {
                    room.relayCursor(this, msg.getInt("x", 0), msg.getInt("y", 0), msg.getString("tool", "PEN"));
                }
            }

            case Protocol.CHAT_SEND -> {
                RoomContext room = requireRoom();
                if (room == null) return;
                room.sendChat(this, msg.getString("text", ""));
                server.log(user.displayName(), "CHAT", room.getRoomId());
            }

            default -> sendError(Protocol.E_BAD_REQUEST, "Unknown message type: " + type);
        }
    }

    private void handleAuthResult(AuthService.AuthResult res, String action) {
        if (!res.ok()) {
            sendError(res.errorCode(), res.message());
            server.log(connId, action + "_FAIL", res.errorCode());
            return;
        }
        this.user = res.user();
        send(Message.of(Protocol.AUTH_OK)
                .put("connId", connId)
                .put("username", res.user().displayName())
                .put("color", res.user().color())
                .put("token", res.token())
                .put("message", res.message()));
        server.log(res.user().displayName(), action, "from " + getRemoteAddress());
    }

    private boolean requireAuth() {
        if (user == null) {
            sendError(Protocol.E_NOT_AUTHENTICATED, "Please sign in first.");
            return false;
        }
        return true;
    }

    private RoomContext requireRoom() {
        if (!requireAuth()) {
            return null;
        }
        if (currentRoom == null) {
            sendError(Protocol.E_NOT_IN_ROOM, "Join or create a whiteboard room first.");
            return null;
        }
        return currentRoom;
    }

    private void leaveCurrentRoom(String reason) {
        RoomContext room = currentRoom;
        currentRoom = null;
        if (room != null) {
            room.leave(this, reason);
        }
    }

    public void closeQuietly() {
        closed.set(true);
        try {
            socket.close();
        } catch (IOException ignored) {
        }
    }
}
