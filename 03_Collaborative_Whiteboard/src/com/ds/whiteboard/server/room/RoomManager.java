package com.ds.whiteboard.server.room;

import com.ds.whiteboard.common.model.RoomSummary;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Thread-safe registry of active whiteboard rooms.
 */
public final class RoomManager {

    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final Pattern CODE_RE = Pattern.compile("[A-Z0-9\\-]{2,20}");
    private final SecureRandom random = new SecureRandom();
    private final ConcurrentHashMap<String, RoomContext> rooms = new ConcurrentHashMap<>();

    public RoomContext createRoom(String rawName, String requestedCode) {
        String trimmed = (rawName == null || rawName.isBlank()) ? "Untitled Whiteboard" : rawName.trim();
        final String name = trimmed.length() > 60 ? trimmed.substring(0, 60) : trimmed;

        if (requestedCode != null && !requestedCode.isBlank()) {
            String code = requestedCode.trim().toUpperCase(Locale.ROOT);
            if (CODE_RE.matcher(code).matches()) {
                RoomContext existing = rooms.computeIfAbsent(code, c -> new RoomContext(c, name));
                return existing;
            }
        }

        for (int attempt = 0; attempt < 20; attempt++) {
            String code = generateCode();
            RoomContext created = new RoomContext(code, name);
            if (rooms.putIfAbsent(code, created) == null) {
                return created;
            }
        }
        String fallback = "WB-" + System.nanoTime() % 100000;
        RoomContext created = new RoomContext(fallback, name);
        rooms.put(fallback, created);
        return created;
    }

    public RoomContext getRoom(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            return null;
        }
        return rooms.get(rawCode.trim().toUpperCase(Locale.ROOT));
    }

    public List<RoomSummary> listSummaries() {
        List<RoomSummary> list = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (RoomContext ctx : rooms.values()) {
            // Keep rooms alive while occupied, or for 15 minutes after becoming empty
            if (ctx.isEmpty() && (now - ctx.getLastActiveAt()) > 15 * 60_000L) {
                rooms.remove(ctx.getRoomId(), ctx);
                continue;
            }
            list.add(ctx.summary());
        }
        list.sort(Comparator.comparingInt(RoomSummary::userCount).reversed().thenComparing(RoomSummary::roomId));
        return list;
    }

    public int roomCount() {
        return rooms.size();
    }

    public int totalShapes() {
        int total = 0;
        for (RoomContext ctx : rooms.values()) {
            total += ctx.activeShapeCount();
        }
        return total;
    }

    public int totalChats() {
        int total = 0;
        for (RoomContext ctx : rooms.values()) {
            total += ctx.chatCount();
        }
        return total;
    }

    private String generateCode() {
        StringBuilder sb = new StringBuilder("WB-");
        for (int i = 0; i < 4; i++) {
            sb.append(CODE_CHARS.charAt(random.nextInt(CODE_CHARS.length())));
        }
        return sb.toString();
    }
}
