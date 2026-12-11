package com.often591.modify;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** 每个改动都连同“怎么改回去”一起记下来。 */
final class ChangeLog {
    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("changes", Context.MODE_PRIVATE);
    }

    static synchronized JSONArray all(Context c) {
        try { return new JSONArray(prefs(c).getString("list", "[]")); }
        catch (JSONException e) { return new JSONArray(); }
    }

    private static void save(Context c, JSONArray a) {
        prefs(c).edit().putString("list", a.toString()).commit();
    }

    /** 以后各功能改系统时一律用这个，不要直接用 Shell.run。 */
    static void apply(Context c, String title, String[] cmd, String[] undo, Shell.Callback cb) {
        Context app = c.getApplicationContext();
        Shell.background(() -> {
            Shell.Result r = Shell.runNow(cmd);
            if (r.ok) add(app, title, undo);
            Shell.ui(() -> cb.done(r));
        });
    }

    private static synchronized void add(Context c, String title, String[] undo) {
        try {
            save(c, all(c).put(new JSONObject()
                    .put("title", title).put("undo", new JSONArray(java.util.Arrays.asList(undo)))));
        } catch (JSONException e) { throw new IllegalStateException(e); }
    }

    /** 从最新的开始还原，失败的保留下来。回传失败数量。须在背景线程呼叫。 */
    static synchronized int restoreAll(Context c) {
        JSONArray list = all(c), left = new JSONArray();
        for (int i = list.length() - 1; i >= 0; i--) {
            JSONObject o = list.optJSONObject(i);
            JSONArray u = o.optJSONArray("undo");
            String[] cmd = new String[u.length()];
            for (int j = 0; j < cmd.length; j++) cmd[j] = u.optString(j);
            if (!Shell.runNow(cmd).ok) left.put(o);
        }
        JSONArray ordered = new JSONArray();
        for (int i = left.length() - 1; i >= 0; i--) ordered.put(left.opt(i));
        save(c, ordered);
        return ordered.length();
    }
}
