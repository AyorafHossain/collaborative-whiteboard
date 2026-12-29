package com.ds.whiteboard.common.protocol;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A typed JSON envelope: {"type": "...", ...fields}. Small fluent builder + safe getters.
 */
public final class Message {

    private final Map<String, Object> fields;

    private Message(Map<String, Object> fields) {
        this.fields = fields;
    }

    public static Message of(String type) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type);
        return new Message(m);
    }

    public static Message fromJson(String json) {
        Map<String, Object> m = JsonCodec.parseObject(json);
        if (!(m.get("type") instanceof String)) {
            throw new IllegalArgumentException("Message is missing its \"type\" field");
        }
        return new Message(m);
    }

    public Message put(String key, Object value) {
        fields.put(key, value);
        return this;
    }

    public String type() {
        return (String) fields.get("type");
    }

    public boolean has(String key) {
        return fields.get(key) != null;
    }

    public String getString(String key) {
        return MapUtil.str(fields, key, null);
    }

    public String getString(String key, String def) {
        return MapUtil.str(fields, key, def);
    }

    public long getLong(String key, long def) {
        return MapUtil.lng(fields, key, def);
    }

    public int getInt(String key, int def) {
        long v = MapUtil.lng(fields, key, def);
        return (int) Math.max(Integer.MIN_VALUE, Math.min(Integer.MAX_VALUE, v));
    }

    public boolean getBool(String key, boolean def) {
        return MapUtil.bool(fields, key, def);
    }

    public Map<String, Object> getMap(String key) {
        return MapUtil.map(fields, key);
    }

    @SuppressWarnings("unchecked")
    public List<Object> getList(String key) {
        Object v = fields.get(key);
        return v instanceof List<?> ? (List<Object>) v : List.of();
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> getMapList(String key) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : getList(key)) {
            if (o instanceof Map<?, ?> m) {
                out.add((Map<String, Object>) m);
            }
        }
        return out;
    }

    public String toJson() {
        return JsonCodec.stringify(fields);
    }

    @Override
    public String toString() {
        return toJson();
    }
}
