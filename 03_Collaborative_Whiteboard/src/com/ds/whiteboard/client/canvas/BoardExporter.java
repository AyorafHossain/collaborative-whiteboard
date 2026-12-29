package com.ds.whiteboard.client.canvas;

import com.ds.whiteboard.common.model.DrawOp;
import com.ds.whiteboard.common.protocol.JsonCodec;
import com.ds.whiteboard.common.render.BoardRenderer;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Exports the collaborative whiteboard as a crisp PNG image or a reloadable
 * vector JSON project file (.wb.json).
 */
public final class BoardExporter {

    private BoardExporter() {
    }

    public static void exportPng(Collection<DrawOp> ops, Path file) throws IOException {
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        BufferedImage img = BoardRenderer.renderBoard(ops, 1000, 640);
        if (!ImageIO.write(img, "png", file.toFile())) {
            throw new IOException("PNG image writer unavailable.");
        }
    }

    public static void saveJson(String roomName, Collection<DrawOp> ops, Path file) throws IOException {
        if (file.getParent() != null) {
            Files.createDirectories(file.getParent());
        }
        List<Map<String, Object>> list = ops.stream()
                .filter(o -> !o.isDeleted())
                .sorted(Comparator.comparingLong(DrawOp::getId))
                .map(DrawOp::toMap)
                .toList();
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("format", "nstu-whiteboard-v1");
        root.put("roomName", roomName == null ? "Whiteboard" : roomName);
        root.put("savedAt", System.currentTimeMillis());
        root.put("ops", list);
        Files.writeString(file, JsonCodec.stringifyPretty(root), StandardCharsets.UTF_8);
    }

    @SuppressWarnings("unchecked")
    public static List<DrawOp> loadJson(Path file) throws IOException {
        String raw = Files.readString(file, StandardCharsets.UTF_8);
        Map<String, Object> root = JsonCodec.parseObject(raw);
        Object opsRaw = root.get("ops");
        if (!(opsRaw instanceof List<?> list)) {
            throw new IOException("Invalid whiteboard file: missing \"ops\" list.");
        }
        List<DrawOp> ops = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item instanceof Map<?, ?> m) {
                DrawOp op = DrawOp.fromMap((Map<String, Object>) m);
                if (!op.isDeleted()) {
                    ops.add(op);
                }
            }
        }
        return ops;
    }
}
