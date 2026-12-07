package io.agentresume.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Deterministic key = hash(runId, stepId, tool, canonical(args)).
 *
 * <p>Retries use the same key; a different step or different arguments use a
 * different key. Canonicalization matters: {@code {a:1,b:2}} and
 * {@code {b:2,a:1}} must produce one key, otherwise a retry looks like a new
 * side effect.</p>
 */
public final class IdempotencyKeys {

    private IdempotencyKeys() {
    }

    public static String of(String runId, String stepId, String tool, Map<String, Object> args) {
        String material = runId + "\n" + stepId + "\n" + tool + "\n" + JsonCodec.write(canonical(args));
        return "idem_" + sha256Hex(material);
    }

    static Object canonical(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new TreeMap<>();
            map.forEach((k, v) -> sorted.put(String.valueOf(k), canonical(v)));
            return sorted;
        }
        if (value instanceof List<?> list) {
            List<Object> values = new ArrayList<>(list.size());
            for (Object item : list) {
                values.add(canonical(item));
            }
            return values;
        }
        return value;
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                out.append(Character.forDigit((b >> 4) & 0xf, 16));
                out.append(Character.forDigit(b & 0xf, 16));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is required", e);
        }
    }

    /**
     * Useful in docs/tests to show what is actually hashed.
     */
    public static Map<String, Object> canonicalMap(Map<String, Object> args) {
        @SuppressWarnings("unchecked")
        Map<String, Object> value = (Map<String, Object>) canonical(new LinkedHashMap<>(args));
        return value;
    }
}
