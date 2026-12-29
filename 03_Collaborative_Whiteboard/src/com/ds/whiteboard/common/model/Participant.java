package com.ds.whiteboard.common.model;

import com.ds.whiteboard.common.protocol.MapUtil;

import java.util.LinkedHashMap;
import java.util.Map;

/** A user currently connected to a board. role is "OWNER" or "EDITOR". */
public record Participant(String connId, String username, String color, String role, long joinedAt) {

    public boolean isOwner() {
        return "OWNER".equals(role);
    }

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("connId", connId);
        m.put("username", username);
        m.put("color", color);
        m.put("role", role);
        m.put("joinedAt", joinedAt);
        return m;
    }

    public static Participant fromMap(Map<String, Object> m) {
        return new Participant(
                MapUtil.str(m, "connId", ""),
                MapUtil.str(m, "username", "?"),
                MapUtil.str(m, "color", "#334155"),
                MapUtil.str(m, "role", "EDITOR"),
                MapUtil.lng(m, "joinedAt", 0));
    }
}
