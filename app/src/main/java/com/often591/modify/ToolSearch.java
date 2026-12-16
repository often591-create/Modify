package com.often591.modify;

import java.text.Normalizer;
import java.util.Locale;

/** Only indexes tool names, descriptions and format aliases. */
final class ToolSearch {
    private ToolSearch() {}
    static String key(String s) {
        if (s == null) return "";
        String text = Normalizer.normalize(s, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT);
        StringBuilder key = new StringBuilder();
        for (int i = 0; i < text.length();) {
            int cp = text.codePointAt(i);
            if (Character.isLetterOrDigit(cp)) key.appendCodePoint(cp);
            i += Character.charCount(cp);
        }
        return key.toString();
    }
    static String[] terms(String query) {
        if (query == null) return new String[0];
        String[] words = Normalizer.normalize(query, Normalizer.Form.NFKC).split("\\s+");
        int count = 0;
        for (String word : words) {
            String token = key(word);
            if (!token.isEmpty()) words[count++] = token;
        }
        return java.util.Arrays.copyOf(words, count);
    }
    static boolean matches(String haystack, String[] terms) {
        for (String term : terms) if (!haystack.contains(term)) return false;
        return terms.length > 0;
    }
    static String promote(String all, String item, int limit) {
        if (limit < 1 || item == null || item.isEmpty()) return "";
        StringBuilder out = new StringBuilder(item);
        java.util.Set<String> seen = new java.util.HashSet<>();
        seen.add(item);
        for (String s : all.split(",")) {
            if (seen.size() >= limit) break;
            if (!s.isEmpty() && seen.add(s)) out.append(',').append(s);
        }
        return out.toString();
    }
}
