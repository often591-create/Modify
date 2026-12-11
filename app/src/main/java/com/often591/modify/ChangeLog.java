package com.often591.modify;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.Arrays;
import java.util.UUID;

/** Durable write-ahead journal. A failed/unknown mutation is never silently discarded. */
final class ChangeLog {
    interface Operation { Shell.Result run(); }
    interface Planner { Plan prepare() throws Exception; }
    static final class Plan {
        final Operation operation;
        final String[] undo;
        Plan(String[] cmd, String[] undo) { this(() -> Shell.runNow(cmd), undo); }
        Plan(Operation operation, String[] undo) { this.operation = operation; this.undo = undo; }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("changes", Context.MODE_PRIVATE);
    }
    static JSONArray all(Context c) {
        try { return new JSONArray(prefs(c).getString("list", "[]")); }
        catch (JSONException | ClassCastException e) { throw new IllegalStateException("改动记录损坏，禁止继续修改", e); }
    }
    private static void save(Context c, JSONArray a) {
        if (!prefs(c).edit().putString("list", a.toString()).commit())
            throw new IllegalStateException("改动记录写入失败");
    }
    private static Shell.Result fail(String s) { return new Shell.Result(false, s); }
    static boolean primaryUser() { return android.os.Process.myUid() / 100000 == 0; }

    /** All currently supported system mutations must use this entry point. */
    static void apply(Context c, String title, String pkg, Planner planner, Shell.Callback cb) {
        applyInternal(c, title, pkg, planner, false, cb);
    }

    // Only the confirmed APK-install entry may skip disable/uninstall guards.
    // Android Package Manager still enforces signatures and installation policies.
    static void applyInstall(Context c, String pkg, java.io.File apk, Shell.Callback cb) {
        applyInternal(c, "安装 " + pkg, pkg, () -> {
            if (apk == null || !apk.isFile() || apk.length() <= 0)
                throw new IllegalStateException("APK 文件已失效，请重新选择");
            android.content.pm.PackageInfo parsed = c.getApplicationContext().getPackageManager()
                    .getPackageArchiveInfo(apk.getAbsolutePath(), 0);
            if (parsed == null || !pkg.equals(parsed.packageName))
                throw new IllegalStateException("APK 与确认时的包名不一致，已阻止安装");
            return new Plan(() -> Shell.installNow(apk), null);
        }, true, cb);
    }

    private static void applyInternal(Context c, String title, String pkg, Planner planner,
                                      boolean install, Shell.Callback cb) {
        Context app = c.getApplicationContext();
        Shell.background(() -> {
            Shell.Result result;
            try {
                if (!primaryUser()) throw new IllegalStateException("当前版本仅支持主用户，已阻止修改");
                if (!Shell.ready()) throw new IllegalStateException("Shizuku 未连接或授权已失效");
                if (!Guard.validPackage(pkg)) throw new IllegalStateException("无效包名");
                if (!install && Guard.isProtected(app, pkg)) throw new IllegalStateException("关键组件受到保护，禁止修改");
                Plan plan = planner.prepare();
                if (plan == null || plan.operation == null) throw new IllegalStateException("没有可执行的改动");
                JSONArray list = all(app);
                JSONObject item = new JSONObject().put("id", UUID.randomUUID().toString())
                        .put("title", title).put("package", pkg).put("state", "pending")
                        .put("time", System.currentTimeMillis());
                if (install && plan.undo != null) throw new IllegalStateException("安装不得携带其他修改指令");
                if (plan.undo != null) {
                    item.put("undo", new JSONArray(Arrays.asList(plan.undo)));
                    if (validatedUndo(app, item) == null) throw new IllegalStateException("还原指令不安全，已阻止修改");
                } else item.put("irreversible", true);
                list.put(item);
                save(app, list); // Fail closed before sending anything.
                if (!install && Guard.isProtected(app, pkg)) result = fail("关键组件状态发生变化，已阻止修改");
                else result = plan.operation.run();
                item.put("state", result.ok ? "applied" : "uncertain");
                item.put("result", result.output.length() > 500 ? result.output.substring(0, 500) : result.output);
                save(app, list);
            } catch (Exception e) { result = fail("操作未确认完成：" + e.getMessage()); }
            Shell.Result done = result;
            Shell.ui(() -> cb.done(done));
        });
    }

    static boolean outstanding(JSONObject o) {
        return o != null && !o.optBoolean("irreversible") && !"restored".equals(o.optString("state"))
                && o.optJSONArray("undo") != null;
    }
    private static String packageOf(JSONObject o) {
        if (o == null) return "";
        String pkg = o.optString("package");
        if (!pkg.isEmpty()) return pkg;
        JSONArray u = o.optJSONArray("undo");
        if (u == null || u.length() < 3) return "";
        if ("pm".equals(u.optString(0))) return u.optString(u.length()-1);
        if ("cmd".equals(u.optString(0)) && "package".equals(u.optString(1))) return u.optString(u.length()-1);
        if ("cmd".equals(u.optString(0)) && "appops".equals(u.optString(1))) return u.optString(u.length()-3);
        return "";
    }

    // Legacy v0.2 undo arrays are normalized to explicit primary-user commands.
    private static String[] validatedUndo(Context c, JSONObject item) {
        JSONArray u = item.optJSONArray("undo");
        String pkg = packageOf(item);
        if (u == null || !primaryUser() || Guard.isProtected(c, pkg)) return null;
        String[] a = new String[u.length()];
        for (int i = 0; i < a.length; i++) a[i] = u.optString(i, "");
        if (a.length < 3) return null;
        if ("pm".equals(a[0]) && Arrays.asList("enable","disable","disable-user","disable-until-used","default-state").contains(a[1])) {
            if ((a.length == 3 && pkg.equals(a[2])) ||
                    (a.length == 5 && "--user".equals(a[2]) && "0".equals(a[3]) && pkg.equals(a[4])))
                return new String[]{"pm", a[1], "--user", "0", pkg};
        }
        if ("cmd".equals(a[0]) && "package".equals(a[1]) && "install-existing".equals(a[2])) {
            if ((a.length == 4 && pkg.equals(a[3])) ||
                    (a.length == 6 && "--user".equals(a[3]) && "0".equals(a[4]) && pkg.equals(a[5])))
                return new String[]{"cmd", "package", "install-existing", "--user", "0", pkg};
        }
        if ("cmd".equals(a[0]) && "appops".equals(a[1]) && "set".equals(a[2])) {
            int i = a.length == 6 ? 3 : a.length == 8 && "--user".equals(a[3]) && "0".equals(a[4]) ? 5 : -1;
            if (i >= 0 && pkg.equals(a[i]) && "RUN_ANY_IN_BACKGROUND".equals(a[i+1]) &&
                    Arrays.asList("allow","ignore","deny","default","foreground").contains(a[i+2]))
                return new String[]{"cmd", "appops", "set", "--user", "0", pkg, a[i+1], a[i+2]};
        }
        return null;
    }

    static boolean canRestore(JSONArray list, int index) {
        JSONObject o = list.optJSONObject(index);
        if (!outstanding(o)) return false;
        String pkg = packageOf(o);
        // Do not overwrite a newer change to the same package or an ambiguous legacy record.
        for (int i = index + 1; i < list.length(); i++) {
            JSONObject newer = list.optJSONObject(i);
            if (newer == null) return false;
            if ("restored".equals(newer.optString("state"))) continue;
            String np = packageOf(newer);
            if (pkg.isEmpty() || np.isEmpty() || pkg.equals(np)) return false;
        }
        return true;
    }

    private static Shell.Result restore(Context c, JSONArray list, int index) throws JSONException {
        JSONObject item = list.optJSONObject(index);
        if (!canRestore(list, index)) return fail("请先处理该应用较新的改动");
        String[] cmd = validatedUndo(c, item);
        if (cmd == null) return fail("还原指令不安全、关键组件受保护或用户不受支持");
        if (!Shell.ready()) return fail("Shizuku 未连接或授权已失效");
        item.put("state", "restoring"); save(c, list);
        Shell.Result r = Shell.runNow(cmd);
        item.put("state", r.ok ? "restored" : "uncertain");
        save(c, list);
        return r;
    }

    static Shell.Result restoreOne(Context c, int index, String expected) {
        try {
            JSONArray list = all(c);
            JSONObject item = list.optJSONObject(index);
            if (item == null || !item.toString().equals(expected)) return fail("记录已变化，请刷新后重试");
            return restore(c, list, index);
        } catch (Exception e) { return fail("还原未确认完成：" + e.getMessage()); }
    }

    static Shell.Result restoreAll(Context c) {
        try {
            JSONArray list = all(c);
            int restored = 0, skipped = 0;
            for (int i = list.length() - 1; i >= 0; i--) {
                JSONObject item = list.optJSONObject(i);
                if (item == null) return fail("记录损坏，停止还原");
                if (item.optBoolean("irreversible")) { skipped++; continue; }
                if ("restored".equals(item.optString("state"))) continue;
                Shell.Result r = restore(c, list, i);
                if (!r.ok) return fail("已还原 " + restored + " 项；停止于 " + item.optString("title") + "：" + r.output);
                restored++;
            }
            return new Shell.Result(true, "已还原 " + restored + " 项；不可还原记录 " + skipped + " 项");
        } catch (Exception e) { return fail("还原未确认完成：" + e.getMessage()); }
    }
}
