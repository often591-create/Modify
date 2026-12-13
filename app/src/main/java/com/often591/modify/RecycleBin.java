package com.often591.modify;

import android.content.Context;
import android.content.SharedPreferences;
import java.security.SecureRandom;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Modify's own recycle bin. Items are renamed into
 * Android/data|obb/&lt;package&gt;/.modify-recycle/&lt;id&gt;/ and never copied. The original
 * location comes from the durable change journal, which records the inverse move
 * before the move runs. This is not a recovery tool for files deleted elsewhere.
 */
final class RecycleBin {
    static final long DEFAULT_CAP = 2L * 1024 * 1024 * 1024;
    static final long[] CAP_CHOICES = {512L << 20, 1L << 30, 2L << 30, 5L << 30, 10L << 30, 20L << 30};
    private static final SecureRandom RANDOM = new SecureRandom();

    static final class Item {
        String slot, item, name = "", type = "", original, reason = "";
        long size = -1, modified, deleted = -1;
        boolean empty, unavailable;
        String packageDir() { return FilePolicy.packageDir(slot); }
    }
    static final class Scan {
        final List<Item> items = new ArrayList<>();
        long total; boolean truncated, sizeUnknown;
    }

    private RecycleBin() {}

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("recycle", Context.MODE_PRIVATE); }
    static long cap(Context c) {
        long value = prefs(c).getLong("cap", DEFAULT_CAP);
        for (long choice : CAP_CHOICES) if (choice == value) return value;
        return DEFAULT_CAP;
    }
    static boolean setCap(Context c, long value) {
        for (long choice : CAP_CHOICES) if (choice == value) return prefs(c).edit().putLong("cap", value).commit();
        return false;
    }

    static String newId(long now) {
        String time = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date(now));
        return time + "-" + String.format(Locale.ROOT, "%06x", RANDOM.nextInt(1 << 24));
    }
    /** Deletion time encoded in the slot id (device local time), or -1. */
    static long idTime(String id) {
        if (!FilePolicy.validRecycleId(id)) return -1;
        try {
            SimpleDateFormat format = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT); format.setLenient(false);
            return format.parse(id.substring(0, 15)).getTime();
        } catch (ParseException e) { return -1; }
    }

    /** Original locations recorded by "move to bin" journal entries: bin item → original path. */
    static Map<String, String> originals(Context c) {
        Map<String, String> out = new HashMap<>();
        JSONArray list;
        try { list = ChangeLog.all(c); } catch (RuntimeException corrupt) { return out; }
        for (int i = 0; i < list.length(); i++) {
            JSONObject record = list.optJSONObject(i);
            JSONArray steps = record == null ? null : record.optJSONArray("undoSteps");
            if (steps == null) continue;
            for (int j = 0; j < steps.length(); j++) {
                JSONArray step = steps.optJSONArray(j);
                if (step != null && step.length() == 4 && "modify-file".equals(step.optString(0)) && "restore".equals(step.optString(1))
                        && FilePolicy.validRestore(step.optString(2), step.optString(3)))
                    out.put(step.optString(2), step.optString(3));
            }
        }
        return out;
    }

    /** Background only. Throws with a readable message when the bin cannot be listed. */
    static Scan scanNow(Context c) throws Exception {
        Shell.Result result = Shell.fileOperationNow("recycleScan", "", "");
        if (!result.ok) throw new IllegalStateException(result.output);
        JSONObject root = new JSONObject(result.output);
        JSONArray items = root.getJSONArray("items");
        if (items.length() > 2000) throw new IllegalStateException("回收桶返回的项目过多");
        Map<String, String> originals = originals(c);
        Scan scan = new Scan(); scan.truncated = root.optBoolean("truncated");
        for (int i = 0; i < items.length(); i++) {
            JSONObject o = items.getJSONObject(i);
            Item item = new Item();
            item.slot = o.getString("slot");
            if (!FilePolicy.recycleSlot(item.slot)) continue;
            item.empty = o.optBoolean("empty");
            item.name = o.optString("name");
            item.type = o.optString("type");
            item.reason = o.optString("reason");
            item.deleted = idTime(FilePolicy.name(item.slot));
            if (!item.empty) {
                String path = o.optString("item", null);
                item.item = FilePolicy.recycleItem(path) && item.slot.equals(FilePolicy.parent(path)) ? path : null;
                item.unavailable = item.item == null || "unavailable".equals(item.type);
                item.size = o.optLong("size", -1);
                item.modified = o.optLong("modified");
                if (item.item != null) item.original = originals.get(item.item);
                if (item.size >= 0) scan.total += item.size; else scan.sizeUnknown = true;
            }
            scan.items.add(item);
        }
        return scan;
    }

    static long measureNow(String path) throws Exception {
        Shell.Result result = Shell.fileOperationNow("measure", path, "");
        if (!result.ok) throw new IllegalStateException(result.output);
        return new JSONObject(result.output).getLong("size");
    }

    static String freeNameNow(String desired) throws Exception {
        Shell.Result result = Shell.fileOperationNow("freeName", desired, "");
        if (!result.ok) throw new IllegalStateException(result.output);
        String path = new JSONObject(result.output).getString("path");
        if (!FilePolicy.recyclable(path) || !FilePolicy.parent(path).equals(FilePolicy.parent(desired)))
            throw new IllegalStateException("返回的名称无效");
        return path;
    }

    /** Journaled move into the bin; the inverse is a restore to the same path. */
    static void moveIn(Context c, String source, Shell.Callback callback) {
        final String item = FilePolicy.recycleTarget(source, newId(System.currentTimeMillis()));
        if (item == null) { callback.done(new Shell.Result(false, "这个位置不能放入回收桶")); return; }
        ChangeLog.apply(c, "移入回收桶 " + FilePolicy.name(source), "@file:" + source,
                () -> new ChangeLog.Plan(() -> Shell.fileOperationNow("recycle", source, item),
                        new String[]{"modify-file", "restore", item, source}).withTargets("@file:" + source, "@file:" + item),
                callback);
    }

    /** Journaled restore; the inverse moves it back into the same slot. */
    static void restore(Context c, String item, String destination, Shell.Callback callback) {
        ChangeLog.apply(c, "从回收桶还原 " + FilePolicy.name(destination), "@file:" + item,
                () -> {
                    if (!FilePolicy.validRestore(item, destination)) throw new IllegalStateException("还原目标无效");
                    return new ChangeLog.Plan(() -> Shell.fileOperationNow("restore", item, destination),
                            new String[]{"modify-file", "recycle", destination, item}).withTargets("@file:" + item, "@file:" + destination);
                }, callback);
    }

    /** Irreversible; callers must have asked twice. */
    static void purge(Context c, String slot, String title, Shell.Callback callback) {
        ChangeLog.apply(c, "永久删除（回收桶）" + title, "@file:" + slot,
                () -> {
                    if (!FilePolicy.recycleSlot(slot)) throw new IllegalStateException("只能永久删除回收桶中的项目");
                    return new ChangeLog.Plan(() -> Shell.fileOperationNow("purge", slot, ""), null);
                }, callback);
    }

    static String date(long millis) {
        return millis <= 0 ? "时间未知" : new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(new Date(millis));
    }
}
