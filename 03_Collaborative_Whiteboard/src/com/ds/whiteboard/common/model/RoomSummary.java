package com.ds.whiteboard.common.model;

import com.ds.whiteboard.common.protocol.MapUtil;

import java.util.LinkedHashMap;
import java.util.Map;

/** Row shown in the room browser. */
public record RoomSummary(String roomId, String name, String owner, int userCount, int shapeCount, boolean locked) {

    public Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("roomId", roomId);
        m.put("name", name);
        m.put("owner", owner);
        m.put("userCount", userCount);
        m.put("shapeCount", shapeCount);
        m.put("locked", locked);
        return m;
    }

    public static RoomSummary fromMap(Map<String, Object> m) {
        return new RoomSummary(
                MapUtil.str(m, "roomId", ""),
                MapUtil.str(m, "name", ""),
                MapUtil.str(m, "owner", "-"),
                (int) MapUtil.lng(m, "userCount", 0),
                (int) MapUtil.lng(m, "shapeCount", 0),
                MapUtil.bool(m, "locked", false));
    }
}
