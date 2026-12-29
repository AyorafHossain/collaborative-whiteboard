package com.ds.whiteboard.common.protocol;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 4-byte big-endian length-prefixed UTF-8 frame reader/writer.
 * Prevents TCP sticky-packet / half-read issues and rejects oversized frames.
 */
public final class ProtocolFrame {

    public static final int MAX_FRAME_BYTES = 1_048_576; // 1 MB hard guard

    private ProtocolFrame() {
    }

    public static void writeFrame(DataOutputStream out, String jsonPayload) throws IOException {
        byte[] bytes = jsonPayload.getBytes(StandardCharsets.UTF_8);
        if (bytes.length == 0 || bytes.length > MAX_FRAME_BYTES) {
            throw new IOException("Frame size out of bounds: " + bytes.length);
        }
        out.writeInt(bytes.length);
        out.write(bytes);
        out.flush();
    }

    public static String readFrame(DataInputStream in) throws IOException {
        int len = in.readInt();
        if (len <= 0 || len > MAX_FRAME_BYTES) {
            throw new IOException("Invalid frame length: " + len);
        }
        byte[] buf = new byte[len];
        in.readFully(buf);
        return new String(buf, StandardCharsets.UTF_8);
    }
}
