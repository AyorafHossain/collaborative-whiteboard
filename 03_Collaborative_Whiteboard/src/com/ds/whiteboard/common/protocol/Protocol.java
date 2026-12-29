package com.ds.whiteboard.common.protocol;

/**
 * Every message type and error code used on the wire (TCP port 5250).
 * Each frame = 4-byte big-endian length + UTF-8 JSON object with a "type" field.
 */
public final class Protocol {

    private Protocol() {
    }

    public static final int DEFAULT_PORT = 5250;

    // ---- Client -> Server ----
    public static final String PING = "PING";
    public static final String AUTH_LOGIN = "AUTH_LOGIN";
    public static final String AUTH_REGISTER = "AUTH_REGISTER";
    public static final String AUTH_RESUME = "AUTH_RESUME";
    public static final String ROOM_LIST = "ROOM_LIST";
    public static final String ROOM_CREATE = "ROOM_CREATE";
    public static final String ROOM_JOIN = "ROOM_JOIN";
    public static final String ROOM_LEAVE = "ROOM_LEAVE";
    public static final String OP_PREVIEW = "OP_PREVIEW";
    public static final String OP_COMMIT = "OP_COMMIT";
    public static final String OP_MOVE = "OP_MOVE";
    public static final String OP_ERASE = "OP_ERASE";
    public static final String OP_UNDO = "OP_UNDO";
    public static final String OP_REDO = "OP_REDO";
    public static final String BOARD_CLEAR = "BOARD_CLEAR";
    public static final String BOARD_IMPORT = "BOARD_IMPORT";
    public static final String ROOM_LOCK = "ROOM_LOCK";
    public static final String KICK_USER = "KICK_USER";
    public static final String CHAT_SEND = "CHAT_SEND";

    // ---- Both directions (relayed to other room members) ----
    public static final String CURSOR = "CURSOR";
    public static final String PREVIEW_END = "PREVIEW_END";

    // ---- Server -> Client ----
    public static final String PONG = "PONG";
    public static final String AUTH_OK = "AUTH_OK";
    public static final String ERROR = "ERROR";
    public static final String NOTICE = "NOTICE";
    public static final String ROOM_LIST_RESULT = "ROOM_LIST_RESULT";
    public static final String SYNC_SNAPSHOT = "SYNC_SNAPSHOT";
    public static final String OPS_UPDATE = "OPS_UPDATE";
    public static final String PREVIEW = "PREVIEW";
    public static final String PRESENCE = "PRESENCE";
    public static final String CHAT_MSG = "CHAT_MSG";
    public static final String KICKED = "KICKED";
    public static final String LEFT_ROOM = "LEFT_ROOM";

    // ---- Error codes ----
    public static final String E_BAD_REQUEST = "BAD_REQUEST";
    public static final String E_AUTH_FAILED = "AUTH_FAILED";
    public static final String E_USERNAME_TAKEN = "USERNAME_TAKEN";
    public static final String E_NOT_AUTHENTICATED = "NOT_AUTHENTICATED";
    public static final String E_NOT_FOUND = "NOT_FOUND";
    public static final String E_NOT_IN_ROOM = "NOT_IN_ROOM";
    public static final String E_FORBIDDEN = "FORBIDDEN";
    public static final String E_LOCKED = "LOCKED";
    public static final String E_SERVER_FULL = "SERVER_FULL";
    public static final String E_SERVER_ERROR = "SERVER_ERROR";
}
