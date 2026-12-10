package kr.co.eduinsoft.eduops.common.util;

public final class CsvSafeUtil {

    private CsvSafeUtil() {
    }

    public static String escapeCsvCell(String raw) {
        if (raw == null) {
            return "\"\"";
        }
        String sanitized = raw;
        if (!sanitized.isEmpty()) {
            char first = sanitized.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                sanitized = "'" + sanitized;
            }
        }
        return "\"" + sanitized.replace("\"", "\"\"") + "\"";
    }
}
