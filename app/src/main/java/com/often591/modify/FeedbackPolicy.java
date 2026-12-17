package com.often591.modify;

/** Only fixed error categories and public build metadata may be attached automatically. */
final class FeedbackPolicy {
    static final int MAX_DESCRIPTION = 1500;
    static final String ISSUE_URL = "https://github.com/often591-create/Modify/issues/new";
    enum Category { GENERAL, SHIZUKU_AUTH_FAILED, SHIZUKU_TEST_FAILED, LOG_OPEN_FAILED, LOG_READ_FAILED, LOG_CANCELLED, LOG_SUMMARY_READY }

    private static final java.util.regex.Pattern PRIVATE=java.util.regex.Pattern.compile(
        "(?i)\\b(?:https?|content|file)://[^\\s]+"
        +"|\\b(?:authorization|password|token|api[_-]?key|cookie)\\s*[:=][^\\n]*"
        +"|[\\p{L}\\p{N}._%+\\-]+@[\\p{L}\\p{N}.\\-]+\\.[\\p{L}]{2,}"
        +"|(?<![0-9a-f])(?:[0-9a-f]{2}[:-]){5}[0-9a-f]{2}(?![0-9a-f])"
        +"|(?<![\\d.])(?:\\d{1,3}\\.){3}\\d{1,3}(?![\\d.])"
        +"|\\d{9,}");
    static String masked(String description){
        return PRIVATE.matcher(cleanDescription(description)).replaceAll("***");
    }

    static String report(String version, int code, String release, int api, String maker, String model,
                         Category category, String description) {
        String body = cleanDescription(description);
        if (body.isEmpty()) throw new IllegalArgumentException("Empty description");
        return "Modify: " + metadata(version) + " (" + code + ")\nAndroid: " + metadata(release)
                + " (API " + api + ")\nDevice: " + metadata(maker) + " / " + metadata(model)
                + "\nSummary: " + (category == null ? Category.GENERAL : category).name()
                + "\n\nDescription:\n" + body;
    }

    // Do not take values from settings, serials, exception messages, logs or device names.
    // Reject unexpected build fields, rather than attempting to clean arbitrary identifiers.
    static String metadata(String value) {
        if (value == null || value.length() > 80) return "unknown";
        String s = value.trim();
        if (s.isEmpty() || !s.matches("[\\p{L}\\p{N} ._+()\\-]+")
                || s.matches(".*[0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,3}\\.[0-9]{1,3}.*")
                || s.matches("(?i).*[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}.*")
                || s.matches(".*[0-9]{10,}.*")) return "unknown";
        return s;
    }

    static String cleanDescription(String input) {
        if (input == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < input.length() && out.length() < MAX_DESCRIPTION;) {
            int cp = input.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == '\r') {
                if (i < input.length() && input.charAt(i) == '\n') i++;
                cp = '\n';
            }
            if (cp != '\n' && (Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT
                    || Character.getType(cp) == Character.SURROGATE)) cp = ' ';
            if (out.length() + Character.charCount(cp) > MAX_DESCRIPTION) break;
            out.appendCodePoint(cp);
        }
        return out.toString().trim();
    }
    private FeedbackPolicy() {}
}
