package com.often591.modify;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** AppOps observations must preserve the scope and whether the value is a platform default. */
final class AppOpPolicy {
    private AppOpPolicy() {}
    enum Source { PACKAGE, UID, DEFAULT, UNKNOWN }
    static final String[] RESTRICTABLE = {
        "VIBRATE", "PLAY_AUDIO", "WAKE_LOCK", "SYSTEM_ALERT_WINDOW", "WRITE_SETTINGS",
        "GET_USAGE_STATS", "REQUEST_INSTALL_PACKAGES", "MANAGE_EXTERNAL_STORAGE", "SCHEDULE_EXACT_ALARM"
    };
    private static final Pattern NAME = Pattern.compile("[A-Z][A-Z0-9_]{0,63}");
    private static final Pattern ROW = Pattern.compile(
            "^([A-Z][A-Z0-9_]{0,63}):[ \\t]*(allow|ignore|deny|default|foreground)(?:[ \\t]*;[^\\r\\n]*)?$");
    private static final Pattern UNSET = Pattern.compile(
            "^No operations\\.?[ \\t]*\\r?\\n[ \\t]*Default mode:[ \\t]*(allow|ignore|deny|default|foreground)$");
    static boolean supported(String op) {
        for (String x : RESTRICTABLE) if (x.equals(op)) return true;
        return false;
    }
    static boolean available(String op, int sdk) {
        if (!supported(op)) return false;
        if ("MANAGE_EXTERNAL_STORAGE".equals(op)) return sdk >= 30;
        if ("SCHEDULE_EXACT_ALARM".equals(op)) return sdk >= 31;
        return sdk >= 26;
    }
    static final class Observation {
        final Source source;
        final String mode;
        Observation(Source source, String mode) { this.source=source; this.mode=mode; }
        boolean canRestrict() { return "allow".equals(mode) && (source==Source.PACKAGE || source==Source.DEFAULT); }
        /** Reset to platform default instead of manufacturing an explicit allow. */
        String inverse() { return canRestrict() ? source==Source.DEFAULT ? "default" : "allow" : null; }
        boolean same(Observation other) { return other!=null && source==other.source && java.util.Objects.equals(mode, other.mode); }
        boolean confirms(String requested) {
            if ("default".equals(requested)) return source==Source.DEFAULT || source==Source.PACKAGE && "default".equals(mode);
            return source==Source.PACKAGE && requested.equals(mode);
        }
    }
    static final Observation UNKNOWN = new Observation(Source.UNKNOWN, null);
    private static boolean clean(String raw) {
        if (!BoundedCommandOutput.isComplete(raw) || raw.length()>200_000) return false;
        String lower=raw.toLowerCase(Locale.ROOT);
        return !lower.contains("exception") && !lower.contains("permission denial") &&
                !lower.contains("error:") && !lower.contains("failure") && !lower.contains("failed:");
    }
    /** A single-op query is the only authorization input for a write. Reject UID/duplicate/mixed replies. */
    static Observation single(String raw, String op) {
        if ((!supported(op) && !"RUN_ANY_IN_BACKGROUND".equals(op)) || !clean(raw)) return UNKNOWN;
        String text=raw.trim();
        Matcher unset=UNSET.matcher(text);
        if (unset.matches()) return new Observation(Source.DEFAULT,unset.group(1));
        Matcher row=ROW.matcher(text);
        if (!row.matches() || !op.equals(row.group(1)) || hasEmbeddedOp(text.substring(op.length()+1))) return UNKNOWN;
        return new Observation(Source.PACKAGE,row.group(2));
    }
    private static boolean hasEmbeddedOp(String value) {
        // AOSP metadata follows semicolons. An embedded operation declaration is not metadata.
        return Pattern.compile("(?:^|[;\\s])(?:Uid mode:[ \\t]*)?[A-Z][A-Z0-9_]{0,63}:[ \\t]*(?:allow|ignore|deny|default|foreground)\\b").matcher(value).find();
    }
    static final class Entry {
        final String name;
        String pkg, uid;
        Entry(String name) { this.name=name; }
    }
    static final class Inventory {
        final boolean complete;
        final Map<String,Entry> entries;
        Inventory(boolean complete, Map<String,Entry> entries) {this.complete=complete;this.entries=Collections.unmodifiableMap(entries);}
    }
    /** Full package query is read-only, with separate UID and package policies, no inferred grants. */
    static Inventory inventory(String raw) {
        Map<String,Entry> rows=new LinkedHashMap<>();
        if (!clean(raw)) return new Inventory(false,rows);
        String text=raw.trim();
        if ("No operations.".equals(text) || "No operations".equals(text)) return new Inventory(true,rows);
        if (text.isEmpty()) return new Inventory(false,rows);
        boolean uidSection=false, complete=true;
        for (String line:text.split("\\r\\n|\\n|\\r")) {
            String part=line.trim();
            if (part.isEmpty()) continue;
            boolean uid=uidSection;
            if (part.equals("Uid mode:")) {uidSection=true;continue;}
            if (part.equals("Package mode:")) {uidSection=false;continue;}
            if (part.startsWith("Uid mode: ")) {uid=true;part=part.substring(10).trim();}
            Matcher row=ROW.matcher(part);
            if (!row.matches() || !NAME.matcher(row.group(1)).matches() || hasEmbeddedOp(part.substring(part.indexOf(':')+1))) {complete=false;continue;}
            String name=row.group(1), mode=row.group(2);
            Entry e=rows.get(name);
            if (e==null) {if (rows.size()>=512) return new Inventory(false,new LinkedHashMap<>());e=new Entry(name);rows.put(name,e);}
            if (uid) {if(e.uid!=null){complete=false;e.uid="?";}else e.uid=mode;}
            else {if(e.pkg!=null){complete=false;e.pkg="?";}else e.pkg=mode;}
        }
        return new Inventory(complete, rows);
    }
}
