package com.ds.whiteboard.server.room;

import com.ds.whiteboard.common.model.ChatMessage;
import com.ds.whiteboard.common.model.DrawOp;
import com.ds.whiteboard.common.model.Participant;
import com.ds.whiteboard.common.model.RoomSummary;
import com.ds.whiteboard.common.protocol.Message;
import com.ds.whiteboard.common.protocol.Protocol;
import com.ds.whiteboard.server.ClientConnection;
import com.ds.whiteboard.server.auth.AuthService;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Authoritative single-order sequencer for one collaborative whiteboard room.
 *
 * All state mutations serialize on this RoomContext's monitor so every connected
 * peer receives identical operation IDs (total ordering / identical z-order),
 * late joiners get an atomic SYNC_SNAPSHOT, and Owner failover is deterministic.
 */
public final class RoomContext {

    private static final int MAX_CHAT_HISTORY = 200;
    private static final int MAX_OPS_PER_ROOM = 10_000;

    private record Member(ClientConnection conn, AuthService.UserProfile profile, long joinedAt) {
        Participant toParticipant(String ownerConnId) {
            String role = conn.getConnId().equals(ownerConnId) ? "OWNER" : "EDITOR";
            return new Participant(conn.getConnId(), profile.displayName(), profile.color(), role, joinedAt);
        }
    }

    private sealed interface HistoryAction permits CommitAction, EraseAction, MoveAction, ClearAction {
    }

    private record CommitAction(long opId) implements HistoryAction {
    }

    private record EraseAction(long opId) implements HistoryAction {
    }

    private record MoveAction(long opId, int[] oldPts, int[] newPts) implements HistoryAction {
    }

    private record ClearAction(List<Long> clearedIds) implements HistoryAction {
    }

    private final String roomId;
    private final String name;
    private final LinkedHashMap<String, Member> members = new LinkedHashMap<>();
    private final LinkedHashMap<Long, DrawOp> ops = new LinkedHashMap<>();
    private final Deque<ChatMessage> chatHistory = new ArrayDeque<>(MAX_CHAT_HISTORY);
    private final Map<String, Deque<HistoryAction>> undoStacks = new HashMap<>();
    private final Map<String, Deque<HistoryAction>> redoStacks = new HashMap<>();

    private String ownerConnId;
    private boolean locked = false;
    private long nextOpId = 1L;
    private long nextChatId = 1L;
    private long lastActiveAt = System.currentTimeMillis();

    public RoomContext(String roomId, String name) {
        this.roomId = roomId;
        this.name = name;
    }

    public String getRoomId() {
        return roomId;
    }

    public String getName() {
        return name;
    }

    public synchronized RoomSummary summary() {
        int activeShapes = 0;
        for (DrawOp op : ops.values()) {
            if (!op.isDeleted()) {
                activeShapes++;
            }
        }
        String ownerName = "-";
        if (ownerConnId != null) {
            Member m = members.get(ownerConnId);
            if (m != null) {
                ownerName = m.profile().displayName();
            }
        }
        return new RoomSummary(roomId, name, ownerName, members.size(), activeShapes, locked);
    }

    public synchronized boolean isEmpty() {
        return members.isEmpty();
    }

    public synchronized long getLastActiveAt() {
        return lastActiveAt;
    }

    public synchronized int activeShapeCount() {
        int c = 0;
        for (DrawOp op : ops.values()) {
            if (!op.isDeleted()) {
                c++;
            }
        }
        return c;
    }

    public synchronized int chatCount() {
        return chatHistory.size();
    }

    public synchronized void join(ClientConnection conn, AuthService.UserProfile profile) {
        lastActiveAt = System.currentTimeMillis();
        Member member = new Member(conn, profile, lastActiveAt);
        members.put(conn.getConnId(), member);
        if (ownerConnId == null || !members.containsKey(ownerConnId)) {
            ownerConnId = conn.getConnId();
        }
        undoStacks.computeIfAbsent(conn.getConnId(), k -> new ArrayDeque<>());
        redoStacks.computeIfAbsent(conn.getConnId(), k -> new ArrayDeque<>());

        // Send complete atomic SYNC_SNAPSHOT to the joining peer first
        List<Map<String, Object>> opMaps = new ArrayList<>();
        for (DrawOp op : ops.values()) {
            if (!op.isDeleted()) {
                opMaps.add(op.toMap());
            }
        }
        List<Map<String, Object>> chatMaps = new ArrayList<>(chatHistory.size());
        for (ChatMessage cm : chatHistory) {
            chatMaps.add(cm.toMap());
        }
        conn.send(Message.of(Protocol.SYNC_SNAPSHOT)
                .put("roomId", roomId)
                .put("roomName", name)
                .put("selfConnId", conn.getConnId())
                .put("ownerConnId", ownerConnId)
                .put("locked", locked)
                .put("participants", participantMaps())
                .put("ops", opMaps)
                .put("chat", chatMaps));

        broadcastSystemChat(profile.displayName() + " joined the whiteboard.");
        broadcastPresence();
    }

    public synchronized void leave(ClientConnection conn, String reasonText) {
        Member removed = members.remove(conn.getConnId());
        if (removed == null) {
            return;
        }
        lastActiveAt = System.currentTimeMillis();
        undoStacks.remove(conn.getConnId());
        redoStacks.remove(conn.getConnId());

        // Clear any remote cursor / preview ghost for this user
        broadcastExcept(conn.getConnId(), Message.of(Protocol.PREVIEW_END)
                .put("connId", conn.getConnId())
                .put("removeCursor", true), false);

        broadcastSystemChat(removed.profile().displayName() + " " + reasonText);

        // Deterministic Owner Failover: promote the longest-tenured remaining member
        if (conn.getConnId().equals(ownerConnId)) {
            if (members.isEmpty()) {
                ownerConnId = null;
                locked = false;
            } else {
                Member nextOwner = members.values().iterator().next();
                ownerConnId = nextOwner.conn().getConnId();
                broadcastSystemChat(nextOwner.profile().displayName() + " is now the room Owner.");
            }
        }
        broadcastPresence();
    }

    public synchronized boolean commitOp(ClientConnection conn, DrawOp draft) {
        if (!canEdit(conn)) {
            return false;
        }
        if (ops.size() >= MAX_OPS_PER_ROOM) {
            conn.sendError(Protocol.E_BAD_REQUEST, "Board reached the shape limit (" + MAX_OPS_PER_ROOM + "). Ask the Owner to clear.");
            return false;
        }
        String invalid = draft.validate();
        if (invalid != null) {
            conn.sendError(Protocol.E_BAD_REQUEST, invalid);
            return false;
        }
        Member m = members.get(conn.getConnId());
        long seqId = nextOpId++;
        DrawOp committed = draft.withId(seqId, m.profile().displayName(), System.currentTimeMillis()).withDeleted(false);
        ops.put(seqId, committed);
        pushUndo(conn.getConnId(), new CommitAction(seqId));
        lastActiveAt = System.currentTimeMillis();

        // End sender's live preview and broadcast the canonically ordered op to ALL peers
        broadcastExcept(conn.getConnId(), Message.of(Protocol.PREVIEW_END).put("connId", conn.getConnId()), false);
        broadcastOps(List.of(committed), false);
        return true;
    }

    public synchronized void moveOp(ClientConnection conn, long opId, int dx, int dy) {
        if (!canEdit(conn)) {
            return;
        }
        if (dx == 0 && dy == 0) {
            return;
        }
        if (Math.abs(dx) > 20_000 || Math.abs(dy) > 20_000) {
            conn.sendError(Protocol.E_BAD_REQUEST, "Move offset out of range.");
            return;
        }
        DrawOp existing = ops.get(opId);
        if (existing == null || existing.isDeleted()) {
            return;
        }
        int[] oldPts = existing.points();
        DrawOp moved = existing.translated(dx, dy);
        String invalid = moved.validate();
        if (invalid != null) {
            conn.sendError(Protocol.E_BAD_REQUEST, invalid);
            return;
        }
        ops.put(opId, moved);
        pushUndo(conn.getConnId(), new MoveAction(opId, oldPts, moved.points()));
        lastActiveAt = System.currentTimeMillis();
        broadcastOps(List.of(moved), false);
    }

    public synchronized void eraseOp(ClientConnection conn, long opId) {
        if (!canEdit(conn)) {
            return;
        }
        DrawOp existing = ops.get(opId);
        if (existing == null || existing.isDeleted()) {
            return;
        }
        DrawOp tomb = existing.withDeleted(true);
        ops.put(opId, tomb);
        pushUndo(conn.getConnId(), new EraseAction(opId));
        lastActiveAt = System.currentTimeMillis();
        broadcastOps(List.of(tomb), false);
    }

    public synchronized void undo(ClientConnection conn) {
        if (!canEdit(conn)) {
            return;
        }
        Deque<HistoryAction> stack = undoStacks.get(conn.getConnId());
        if (stack == null) {
            return;
        }
        // Skip stale no-op actions (e.g. a shape already erased by someone else)
        while (!stack.isEmpty()) {
            HistoryAction action = stack.pop();
            List<DrawOp> changed = applyUndo(action);
            if (!changed.isEmpty()) {
                redoStacks.computeIfAbsent(conn.getConnId(), k -> new ArrayDeque<>()).push(action);
                broadcastOps(changed, false);
                return;
            }
        }
    }

    public synchronized void redo(ClientConnection conn) {
        if (!canEdit(conn)) {
            return;
        }
        Deque<HistoryAction> stack = redoStacks.get(conn.getConnId());
        if (stack == null) {
            return;
        }
        while (!stack.isEmpty()) {
            HistoryAction action = stack.pop();
            List<DrawOp> changed = applyRedo(action);
            if (!changed.isEmpty()) {
                undoStacks.computeIfAbsent(conn.getConnId(), k -> new ArrayDeque<>()).push(action);
                broadcastOps(changed, false);
                return;
            }
        }
    }

    private List<DrawOp> applyUndo(HistoryAction action) {
        List<DrawOp> changed = new ArrayList<>();
        if (action instanceof CommitAction a) {
            DrawOp op = ops.get(a.opId());
            if (op != null && !op.isDeleted()) {
                DrawOp upd = op.withDeleted(true);
                ops.put(a.opId(), upd);
                changed.add(upd);
            }
        } else if (action instanceof EraseAction a) {
            DrawOp op = ops.get(a.opId());
            if (op != null && op.isDeleted()) {
                DrawOp upd = op.withDeleted(false);
                ops.put(a.opId(), upd);
                changed.add(upd);
            }
        } else if (action instanceof MoveAction a) {
            DrawOp op = ops.get(a.opId());
            if (op != null && !op.isDeleted()) {
                DrawOp upd = op.withPoints(a.oldPts());
                ops.put(a.opId(), upd);
                changed.add(upd);
            }
        } else if (action instanceof ClearAction a) {
            for (long id : a.clearedIds()) {
                DrawOp op = ops.get(id);
                if (op != null && op.isDeleted()) {
                    DrawOp upd = op.withDeleted(false);
                    ops.put(id, upd);
                    changed.add(upd);
                }
            }
        }
        return changed;
    }

    private List<DrawOp> applyRedo(HistoryAction action) {
        List<DrawOp> changed = new ArrayList<>();
        if (action instanceof CommitAction a) {
            DrawOp op = ops.get(a.opId());
            if (op != null && op.isDeleted()) {
                DrawOp upd = op.withDeleted(false);
                ops.put(a.opId(), upd);
                changed.add(upd);
            }
        } else if (action instanceof EraseAction a) {
            DrawOp op = ops.get(a.opId());
            if (op != null && !op.isDeleted()) {
                DrawOp upd = op.withDeleted(true);
                ops.put(a.opId(), upd);
                changed.add(upd);
            }
        } else if (action instanceof MoveAction a) {
            DrawOp op = ops.get(a.opId());
            if (op != null && !op.isDeleted()) {
                DrawOp upd = op.withPoints(a.newPts());
                ops.put(a.opId(), upd);
                changed.add(upd);
            }
        } else if (action instanceof ClearAction a) {
            for (long id : a.clearedIds()) {
                DrawOp op = ops.get(id);
                if (op != null && !op.isDeleted()) {
                    DrawOp upd = op.withDeleted(true);
                    ops.put(id, upd);
                    changed.add(upd);
                }
            }
        }
        return changed;
    }

    public synchronized boolean clearBoard(ClientConnection conn) {
        if (!requireOwner(conn, "Only the room Owner can clear the whiteboard.")) {
            return false;
        }
        List<Long> clearedIds = new ArrayList<>();
        List<DrawOp> changed = new ArrayList<>();
        for (Map.Entry<Long, DrawOp> entry : ops.entrySet()) {
            if (!entry.getValue().isDeleted()) {
                DrawOp tomb = entry.getValue().withDeleted(true);
                entry.setValue(tomb);
                clearedIds.add(entry.getKey());
                changed.add(tomb);
            }
        }
        if (!clearedIds.isEmpty()) {
            // Clear all other users' undo/redo history so a non-owner cannot Ctrl+Z
            // an old EraseAction to resurrect shapes from an Owner-cleared board.
            for (Map.Entry<String, Deque<HistoryAction>> e : undoStacks.entrySet()) {
                if (!e.getKey().equals(conn.getConnId())) {
                    e.getValue().clear();
                }
            }
            redoStacks.values().forEach(Deque::clear);
            pushUndo(conn.getConnId(), new ClearAction(clearedIds));
            broadcastOps(changed, true);
        } else {
            broadcastOps(List.of(), true);
        }
        Member m = members.get(conn.getConnId());
        broadcastSystemChat(m.profile().displayName() + " cleared the whiteboard.");
        return true;
    }

    public synchronized boolean importBoard(ClientConnection conn, List<DrawOp> imported) {
        if (!requireOwner(conn, "Only the room Owner can load a saved board file.")) {
            return false;
        }
        if (imported.size() > 2000) {
            conn.sendError(Protocol.E_BAD_REQUEST, "Saved board file has too many shapes (max 2000).");
            return false;
        }
        for (DrawOp op : imported) {
            String err = op.validate();
            if (err != null) {
                conn.sendError(Protocol.E_BAD_REQUEST, "Invalid shape in file: " + err);
                return false;
            }
        }
        // Soft-delete existing shapes and insert imported ones with fresh canonical IDs
        for (Map.Entry<Long, DrawOp> entry : ops.entrySet()) {
            if (!entry.getValue().isDeleted()) {
                entry.setValue(entry.getValue().withDeleted(true));
            }
        }
        undoStacks.values().forEach(Deque::clear);
        redoStacks.values().forEach(Deque::clear);

        List<DrawOp> fresh = new ArrayList<>(imported.size());
        long now = System.currentTimeMillis();
        Member m = members.get(conn.getConnId());
        for (DrawOp op : imported) {
            long id = nextOpId++;
            String author = (op.getAuthor() == null || op.getAuthor().isBlank()) ? m.profile().displayName() : op.getAuthor();
            DrawOp stored = op.withId(id, author, now).withDeleted(false);
            ops.put(id, stored);
            fresh.add(stored);
        }
        broadcastOps(fresh, true);
        broadcastSystemChat(m.profile().displayName() + " loaded a saved whiteboard (" + fresh.size() + " shapes).");
        return true;
    }

    public synchronized void setLocked(ClientConnection conn, boolean newLocked) {
        if (!requireOwner(conn, "Only the room Owner can lock or unlock guest drawing.")) {
            return;
        }
        if (this.locked == newLocked) {
            return;
        }
        this.locked = newLocked;
        Member m = members.get(conn.getConnId());
        broadcastSystemChat(m.profile().displayName() + (newLocked
                ? " locked guest drawing (view-only mode)."
                : " unlocked guest drawing."));
        broadcastPresence();
    }

    public synchronized ClientConnection kickUser(ClientConnection conn, String targetConnId) {
        if (!requireOwner(conn, "Only the room Owner can remove participants.")) {
            return null;
        }
        if (conn.getConnId().equals(targetConnId)) {
            conn.sendError(Protocol.E_BAD_REQUEST, "You cannot kick yourself.");
            return null;
        }
        Member target = members.get(targetConnId);
        if (target == null) {
            conn.sendError(Protocol.E_NOT_FOUND, "That user is no longer in the room.");
            return null;
        }
        target.conn().send(Message.of(Protocol.KICKED)
                .put("roomId", roomId)
                .put("reason", "Removed from the session by the room Owner."));
        leave(target.conn(), "was removed by the Owner.");
        return target.conn();
    }

    public synchronized void relayPreview(ClientConnection conn, DrawOp draft) {
        if (!members.containsKey(conn.getConnId())) {
            return;
        }
        if (locked && !conn.getConnId().equals(ownerConnId)) {
            return;
        }
        Member m = members.get(conn.getConnId());
        broadcastExcept(conn.getConnId(), Message.of(Protocol.PREVIEW)
                .put("connId", conn.getConnId())
                .put("username", m.profile().displayName())
                .put("color", m.profile().color())
                .put("op", draft.toMap()), true);
    }

    public synchronized void relayPreviewEnd(ClientConnection conn) {
        if (!members.containsKey(conn.getConnId())) {
            return;
        }
        broadcastExcept(conn.getConnId(), Message.of(Protocol.PREVIEW_END)
                .put("connId", conn.getConnId()), true);
    }

    public synchronized void relayCursor(ClientConnection conn, int x, int y, String toolName) {
        Member m = members.get(conn.getConnId());
        if (m == null) {
            return;
        }
        broadcastExcept(conn.getConnId(), Message.of(Protocol.CURSOR)
                .put("connId", conn.getConnId())
                .put("username", m.profile().displayName())
                .put("color", m.profile().color())
                .put("x", x)
                .put("y", y)
                .put("tool", toolName == null ? "PEN" : toolName), true);
    }

    public synchronized void sendChat(ClientConnection conn, String rawText) {
        Member m = members.get(conn.getConnId());
        if (m == null) {
            return;
        }
        String text = rawText == null ? "" : rawText.trim();
        if (text.isEmpty()) {
            return;
        }
        if (text.length() > 500) {
            text = text.substring(0, 500);
        }
        ChatMessage msg = new ChatMessage(
                nextChatId++, m.profile().displayName(), m.profile().color(), text, System.currentTimeMillis(), false);
        appendChat(msg);
        lastActiveAt = System.currentTimeMillis();
        broadcastAll(Message.of(Protocol.CHAT_MSG).put("msg", msg.toMap()), false);
    }

    private boolean canEdit(ClientConnection conn) {
        if (!members.containsKey(conn.getConnId())) {
            conn.sendError(Protocol.E_NOT_IN_ROOM, "You are not currently in this room.");
            return false;
        }
        if (locked && !conn.getConnId().equals(ownerConnId)) {
            conn.sendError(Protocol.E_LOCKED, "Drawing is currently locked by the room Owner.");
            return false;
        }
        return true;
    }

    private boolean requireOwner(ClientConnection conn, String message) {
        if (!members.containsKey(conn.getConnId())) {
            conn.sendError(Protocol.E_NOT_IN_ROOM, "You are not currently in this room.");
            return false;
        }
        if (!conn.getConnId().equals(ownerConnId)) {
            conn.sendError(Protocol.E_FORBIDDEN, message);
            return false;
        }
        return true;
    }

    private void pushUndo(String connId, HistoryAction action) {
        Deque<HistoryAction> undo = undoStacks.computeIfAbsent(connId, k -> new ArrayDeque<>());
        undo.push(action);
        while (undo.size() > 100) {
            undo.removeLast();
        }
        Deque<HistoryAction> redo = redoStacks.get(connId);
        if (redo != null) {
            redo.clear();
        }
    }

    private void appendChat(ChatMessage msg) {
        chatHistory.addLast(msg);
        while (chatHistory.size() > MAX_CHAT_HISTORY) {
            chatHistory.removeFirst();
        }
    }

    private void broadcastSystemChat(String text) {
        ChatMessage msg = new ChatMessage(nextChatId++, "System", "#64748B", text, System.currentTimeMillis(), true);
        appendChat(msg);
        broadcastAll(Message.of(Protocol.CHAT_MSG).put("msg", msg.toMap()), false);
    }

    private void broadcastOps(List<DrawOp> changed, boolean replaceAll) {
        List<Map<String, Object>> maps = new ArrayList<>(changed.size());
        for (DrawOp op : changed) {
            maps.add(op.toMap());
        }
        broadcastAll(Message.of(Protocol.OPS_UPDATE)
                .put("replaceAll", replaceAll)
                .put("ops", maps), false);
    }

    private void broadcastPresence() {
        broadcastAll(Message.of(Protocol.PRESENCE)
                .put("roomId", roomId)
                .put("ownerConnId", ownerConnId)
                .put("locked", locked)
                .put("participants", participantMaps()), false);
    }

    private List<Map<String, Object>> participantMaps() {
        List<Map<String, Object>> list = new ArrayList<>(members.size());
        for (Member m : members.values()) {
            list.add(m.toParticipant(ownerConnId).toMap());
        }
        return list;
    }

    private void broadcastAll(Message msg, boolean droppable) {
        String json = msg.toJson();
        for (Member m : members.values()) {
            m.conn().sendRaw(json, droppable);
        }
    }

    private void broadcastExcept(String excludeConnId, Message msg, boolean droppable) {
        String json = msg.toJson();
        for (Member m : members.values()) {
            if (!m.conn().getConnId().equals(excludeConnId)) {
                m.conn().sendRaw(json, droppable);
            }
        }
    }
}
