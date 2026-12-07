package io.agentresume.agent.tool;

import java.util.Map;

final class Args {

    private Args() {
    }

    static String str(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value == null || String.valueOf(value).isBlank()) {
            throw new IllegalArgumentException("missing tool argument: " + key);
        }
        return String.valueOf(value);
    }

    static long number(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value != null) {
            try {
                return Long.parseLong(String.valueOf(value));
            } catch (NumberFormatException ignored) {
                // fall through to the error below
            }
        }
        throw new IllegalArgumentException("missing numeric tool argument: " + key);
    }
}
