package com.ds.whiteboard.server.auth;

import com.ds.whiteboard.common.protocol.JsonCodec;
import com.ds.whiteboard.common.protocol.MapUtil;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Salted PBKDF2WithHmacSHA256 user credential store + session token registry.
 * Stores credentials atomically in data/users.json and pre-seeds 3 ready-to-use
 * demo users (Rahim, Karim, Nayeem) on first run matching the lab mockup.
 */
public final class AuthService {

    public record UserProfile(String username, String displayName, String color) {
    }

    public record AuthResult(boolean ok, String errorCode, String message, UserProfile user, String token) {
    }

    private record StoredUser(String username, String displayName, String color, String saltB64, String hashB64, long createdAt) {
    }

    private static final int PBKDF2_ITERATIONS = 65_536;
    private static final int KEY_BITS = 256;
    private static final Pattern USERNAME_RE = Pattern.compile("[a-zA-Z0-9_\\-]{2,24}");
    private static final Pattern HEX_COLOR = Pattern.compile("#[0-9a-fA-F]{6}");
    private static final String[] PALETTE = {
            "#2563EB", "#059669", "#D97706", "#7C3AED", "#DC2626", "#0891B2", "#DB2777", "#4F46E5"
    };

    private final Path usersFile;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, StoredUser> users = new LinkedHashMap<>();
    private final ConcurrentHashMap<String, UserProfile> tokens = new ConcurrentHashMap<>();

    public AuthService(Path dataDir) throws IOException {
        Files.createDirectories(dataDir);
        this.usersFile = dataDir.resolve("users.json");
        loadOrSeed();
    }

    private synchronized void loadOrSeed() throws IOException {
        if (Files.exists(usersFile)) {
            String raw = Files.readString(usersFile, StandardCharsets.UTF_8);
            if (!raw.isBlank()) {
                List<Object> arr = JsonCodec.parseArray(raw);
                for (Object item : arr) {
                    if (item instanceof Map<?, ?> m) {
                        @SuppressWarnings("unchecked")
                        Map<String, Object> map = (Map<String, Object>) m;
                        String uname = MapUtil.str(map, "username", "").toLowerCase(Locale.ROOT);
                        if (!uname.isEmpty()) {
                            users.put(uname, new StoredUser(
                                    uname,
                                    MapUtil.str(map, "displayName", uname),
                                    MapUtil.str(map, "color", "#2563EB"),
                                    MapUtil.str(map, "salt", ""),
                                    MapUtil.str(map, "hash", ""),
                                    MapUtil.lng(map, "createdAt", System.currentTimeMillis())));
                        }
                    }
                }
            }
            return;
        }
        // First run: seed the 3 scenario accounts from LAB Assignments.pdf Slide 4
        seedUser("Rahim", "1234", "#2563EB");
        seedUser("Karim", "1234", "#0891B2");
        seedUser("Nayeem", "1234", "#D97706");
        saveAtomic();
    }

    private void seedUser(String displayName, String password, String color) {
        String key = displayName.toLowerCase(Locale.ROOT);
        byte[] salt = randomBytes(16);
        byte[] hash = pbkdf2(password, salt);
        users.put(key, new StoredUser(
                key,
                displayName,
                color,
                Base64.getEncoder().encodeToString(salt),
                Base64.getEncoder().encodeToString(hash),
                System.currentTimeMillis()));
    }

    public synchronized AuthResult register(String rawUsername, String password, String requestedColor) {
        String trimmed = rawUsername == null ? "" : rawUsername.trim();
        if (!USERNAME_RE.matcher(trimmed).matches()) {
            return new AuthResult(false, "BAD_REQUEST",
                    "Username must be 2–24 letters, digits, _ or - (no spaces).", null, null);
        }
        if (password == null || password.length() < 4 || password.length() > 64) {
            return new AuthResult(false, "BAD_REQUEST",
                    "Password must be 4–64 characters long.", null, null);
        }
        String key = trimmed.toLowerCase(Locale.ROOT);
        if (users.containsKey(key)) {
            return new AuthResult(false, "USERNAME_TAKEN",
                    "Username '" + trimmed + "' is already taken. Try logging in instead.", null, null);
        }

        String color = (requestedColor != null && HEX_COLOR.matcher(requestedColor).matches())
                ? requestedColor.toUpperCase(Locale.ROOT)
                : PALETTE[users.size() % PALETTE.length];

        byte[] salt = randomBytes(16);
        byte[] hash = pbkdf2(password, salt);
        StoredUser stored = new StoredUser(
                key,
                trimmed,
                color,
                Base64.getEncoder().encodeToString(salt),
                Base64.getEncoder().encodeToString(hash),
                System.currentTimeMillis());
        users.put(key, stored);
        try {
            saveAtomic();
        } catch (IOException e) {
            users.remove(key);
            return new AuthResult(false, "SERVER_ERROR", "Could not save account: " + e.getMessage(), null, null);
        }
        UserProfile profile = new UserProfile(stored.username(), stored.displayName(), stored.color());
        String token = issueToken(profile);
        return new AuthResult(true, null, "Account created and signed in.", profile, token);
    }

    public synchronized AuthResult login(String rawUsername, String password) {
        if (rawUsername == null || rawUsername.isBlank() || password == null || password.isEmpty()) {
            return new AuthResult(false, "AUTH_FAILED", "Please enter both username and password.", null, null);
        }
        String key = rawUsername.trim().toLowerCase(Locale.ROOT);
        StoredUser stored = users.get(key);
        if (stored == null) {
            return new AuthResult(false, "AUTH_FAILED", "Invalid username or password.", null, null);
        }
        byte[] salt = Base64.getDecoder().decode(stored.saltB64());
        byte[] expected = Base64.getDecoder().decode(stored.hashB64());
        byte[] actual = pbkdf2(password, salt);
        if (!MessageDigest.isEqual(expected, actual)) {
            return new AuthResult(false, "AUTH_FAILED", "Invalid username or password.", null, null);
        }
        UserProfile profile = new UserProfile(stored.username(), stored.displayName(), stored.color());
        String token = issueToken(profile);
        return new AuthResult(true, null, "Signed in as " + profile.displayName() + ".", profile, token);
    }

    public AuthResult resume(String token) {
        if (token == null || token.isBlank()) {
            return new AuthResult(false, "AUTH_FAILED", "Missing session token.", null, null);
        }
        UserProfile profile = tokens.get(token);
        if (profile == null) {
            return new AuthResult(false, "AUTH_FAILED", "Session expired. Please sign in again.", null, null);
        }
        return new AuthResult(true, null, "Session resumed.", profile, token);
    }

    public synchronized int userCount() {
        return users.size();
    }

    private String issueToken(UserProfile profile) {
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes(24));
        tokens.put(token, profile);
        return token;
    }

    private byte[] randomBytes(int len) {
        byte[] b = new byte[len];
        random.nextBytes(b);
        return b;
    }

    private static byte[] pbkdf2(String password, byte[] salt) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, KEY_BITS);
        try {
            SecretKeyFactory skf = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256");
            return skf.generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("PBKDF2WithHmacSHA256 unavailable", e);
        } finally {
            spec.clearPassword();
        }
    }

    private void saveAtomic() throws IOException {
        List<Map<String, Object>> list = new ArrayList<>(users.size());
        for (StoredUser u : users.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("username", u.username());
            m.put("displayName", u.displayName());
            m.put("color", u.color());
            m.put("salt", u.saltB64());
            m.put("hash", u.hashB64());
            m.put("createdAt", u.createdAt());
            list.add(m);
        }
        Path tmp = usersFile.resolveSibling("users.json.tmp");
        Files.writeString(tmp, JsonCodec.stringifyPretty(list), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
        try {
            Files.move(tmp, usersFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tmp, usersFile, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
