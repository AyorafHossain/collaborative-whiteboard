package com.ds.whiteboard.common.model;

import com.ds.whiteboard.common.protocol.MapUtil;

import java.util.LinkedHashMap;
import java.util.Map;

/** One group-chat line. System messages (joins, leaves, owner changes) have system = true. */
public record ChatMessage(long id, String sender, String color, String text, long timestamp, boolean system) {

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("sender", sender);
        m.put("color", color);
        m.put("text", text);
        m.put("timestamp", timestamp);
        m.put("system", system);
        return m;
    }

    public static ChatMessage fromMap(Map<String, Object> m) {
        return new ChatMessage(
                MapUtil.lng(m, "id", 0),
                MapUtil.str(m, "sender", "?"),
                MapUtil.str(m, "color", "#334155"),
                MapUtil.str(m, "text", ""),
                MapUtil.lng(m, "timestamp", System.currentTimeMillis()),
                MapUtil.bool(m, "system", false));
    }
}
