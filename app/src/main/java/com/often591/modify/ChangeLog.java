package com.often591.modify;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Durable write-ahead journal. A failed/unknown mutation is never silently discarded. */
final class ChangeLog {
    interface Operation { Shell.Result run(); }
    interface Planner { Plan prepare() throws Exception; }
    interface ExternalCallback { void ready(Shell.Result result, android.content.Intent intent, String id); }
    static final class Plan {
        final Operation operation;
        final String[][] undo;
        private String displayToken;
        private String[] targets;
        private AccessPolicy.Row owner;
        private Operation preflight;
        private String backgroundExpected;
        private SystemUndoPolicy.State systemOriginal;
        private Object systemSession;
        Plan withSystem(SystemUndoPolicy.State original,Object session){
            if(original==null||undo==null||session==null)throw new IllegalArgumentException("Invalid system transition");
            systemOriginal=original;systemSession=session;return this;
        }
        Plan withBackground(String mode){if(!BackgroundPolicy.desired(mode))throw new IllegalArgumentException("Invalid background transition");backgroundExpected=mode;return this;}
        Plan before(Operation check){if(check==null||preflight!=null)throw new IllegalArgumentException("Invalid preflight");preflight=check;return this;}
        Plan withOwner(AccessPolicy.Row row){owner=row;return this;}
        private boolean leavesNoState;
        Plan(String[] cmd, String[] undo) { this(() -> Shell.runNow(cmd), undo); }
        Plan(Operation operation, String[] undo) { this(operation, undo == null ? null : new String[][]{undo}, true); }
        private Plan(Operation operation, String[][] undo, boolean unused) {
            this.operation = operation;
            this.undo = undo;
        }
        static Plan withUndo(Operation operation, String[][] undo) { return new Plan(operation, undo, true); }
        /** Irreversible, but leaves no setting behind (force stop, cache clean). */
        Plan noLastingState() {
            if (undo != null) throw new IllegalStateException("可还原的改动不能标记为无持久状态");
            leavesNoState = true; return this;
        }
        static Plan sequence(String[][] commands, String[][] undo) {
            return withUndo(() -> {
                for (int i = 0; i < commands.length; i++) {
                    Shell.Result r = Shell.runNow(commands[i]);
                    if (!r.ok) return fail("第 " + (i + 1) + " 步未确认完成：" + r.output);
                }
                return new Shell.Result(true, "完成");
            }, undo);
        }
        Plan withDisplayToken(String token) {
            if (token == null || !token.matches("[a-f0-9]{32}")) throw new IllegalArgumentException("无效显示预览编号");
            this.displayToken = token;
            return this;
        }
        Plan withTargets(String... keys) { this.targets = keys == null ? null : keys.clone(); return this; }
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

    private static boolean protectedScope(Context c, String key) {
        if (!UndoPolicy.scope(key)) return true;
        if (UndoPolicy.packageName(key)) return Guard.isProtected(c, key);
        if (key.startsWith("@file:")) {
            String path = key.substring(6);
            String root = path.startsWith("/storage/emulated/0/Android/data/")
                    ? "/storage/emulated/0/Android/data/" : "/storage/emulated/0/Android/obb/";
            String rest = path.substring(root.length()); int slash = rest.indexOf('/');
            String pkg = slash < 0 ? rest : rest.substring(0, slash);
            return Guard.isFileScopeProtected(c, pkg);
        }
        return false;
    }
    private static String protectionReason(Context c, String key) {
        if (UndoPolicy.packageName(key)) return Guard.protectionReason(c, key);
        return protectedScope(c, key) ? "目标路径属于关键组件或范围无效，已阻止修改" : null;
    }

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
            ApkManifest parsed = ApkManifest.read(apk);
            if (!pkg.equals(parsed.packageName) || !parsed.split.isEmpty()
                    || parsed.splitRequired || !parsed.requiredSplitTypes.isEmpty() || parsed.vendingSplitsRequired)
                throw new IllegalStateException("APK 与确认时的包名不一致，已阻止安装");
            ReviewedApk reviewed=ReviewedApk.capture(apk,()->false,n->{});
            ArchiveReader.Part part=new ArchiveReader.Part(apk,parsed,reviewed);
            ApkFacts.Signers signer=ApkFacts.read(apk,android.os.Build.VERSION.SDK_INT).signers;
            Shell.TransferProgress progress=new Shell.TransferProgress(){
                public void update(long done,long total,String stage){}
                public boolean cancelled(){return false;}
            };
            return new Plan(()->{
                Shell.Result result=Shell.installSetNow(java.util.Collections.singletonList(part),progress);
                return result.ok?verifiedInstall(c,pkg,parsed.versionCode,signer.current,result):result;
            },null);
        }, true, cb);
    }

    /** One already-confirmed package, possibly consisting of a base and multiple splits. */
    static void apply(Context c, ArchiveReader.InstallSet set, Shell.TransferProgress progress, Shell.Callback cb) {
        applyInternal(c, "安装 " + set.pkg + "（" + set.parts.size() + " 个 APK）", set.pkg, () -> {
            if (set.parts.isEmpty() || progress.cancelled()) throw new IllegalStateException("安装已取消或文件为空");
            for (ArchiveReader.Part part : set.parts) {
                ApkManifest checked = ApkManifest.read(part.file);
                if (!checked.packageName.equals(set.pkg) || checked.versionCode != set.version
                        || !checked.split.equals(part.manifest.split)) throw new IllegalStateException("APK 与确认内容不一致");
            }
            java.util.List<ArchiveReader.Part> reviewed=java.util.Collections.unmodifiableList(new ArrayList<>(set.parts));
            ArchiveReader.Part base=null;
            for(ArchiveReader.Part part:reviewed)if(part.manifest.split.isEmpty())base=part;
            if(base==null)throw new IllegalStateException("缺少基础 APK");
            ApkFacts.Signers signer=ApkFacts.read(base.file,android.os.Build.VERSION.SDK_INT).signers;
            return new Plan(() -> {
                Shell.Result result=Shell.installSetNow(reviewed,progress);
                if(!result.ok)return result;
                return verifiedInstall(c,set.pkg,set.version,signer.current,result);
            }, null);
        }, true, cb);
    }

    private static Shell.Result verifiedInstall(Context c,String pkg,long version,java.util.List<String> signers,Shell.Result success){
        InstallCheck.Installed installed=InstallInspector.installed(c,pkg);
        if(!installed.present||!installed.installedForUser||installed.queryFailure!=null||installed.version!=version)
            return fail("系统报告安装成功，但尚未核实目标包与版本");
        if(!signers.isEmpty()&&(!installed.signersKnown||!new java.util.TreeSet<>(signers).equals(new java.util.TreeSet<>(installed.current))))
            return fail("系统报告安装成功，但安装后的签名未核实一致");
        return success;
    }

    /** Normal Android installer: durable request first, Android supplies the user confirmation. */
    static void apply(Context c, ArchiveReader.InstallSet set, ExternalCallback cb) {
        Context app = c.getApplicationContext();
        Shell.background(() -> {
            android.content.Intent intent = null; String id = null; Shell.Result result;
            try {
                if (!primaryUser() || set.parts.size() != 1 || !set.obbs.isEmpty()) throw new IllegalStateException("系统安装入口仅支持主用户的完整单 APK");
                java.io.File file = set.parts.get(0).file;
                ApkManifest checked = ApkManifest.read(file);
                if (!checked.packageName.equals(set.pkg) || checked.versionCode != set.version||!checked.split.isEmpty()
                        ||checked.splitRequired||!checked.requiredSplitTypes.isEmpty()||checked.vendingSplitsRequired)
                    throw new IllegalStateException("APK 与确认内容不同");
                ApkFacts.Signers signer=ApkFacts.read(file,android.os.Build.VERSION.SDK_INT).signers;
                set.parts.get(0).reviewed.verify(file,()->false,n->{});
                intent = SystemInstallBridge.create(app, file);
                String pendingId = UUID.randomUUID().toString();
                JSONArray list = all(app);
                if (list.length() >= 10000) throw new IllegalStateException("记录已达上限，请先导出与整理记录");
                JSONObject pending = new JSONObject().put("id", pendingId).put("title", "系统安装 " + set.pkg).put("package", set.pkg)
                        .put("state", "pending").put("irreversible", true).put("time", System.currentTimeMillis())
                        .put("expectedVersion", set.version).put("external", true).put("result", "等待 Android 系统安装器确认");
                pending.put("expectedDigest",set.parts.get(0).reviewed.sha256)
                        .put("expectedSigners",new JSONArray(signer.current));
                InstallerCache.addLease(app, pending, file);
                list.put(pending);
                save(app, list); id = pendingId; result = new Shell.Result(true, "等待系统确认");
            } catch (Exception e) { intent = null; result = fail("无法打开系统安装：" + e.getMessage()); }
            android.content.Intent request = intent; String token = id; Shell.Result done = result;
            Shell.ui(() -> cb.ready(done, request, token));
        });
    }

    static void externalResult(Context c, String id, int activityResult, Shell.Callback cb) {
        Context app = c.getApplicationContext();
        Shell.background(() -> {
            Shell.Result result = fail("没有找到该系统安装记录");
            try {
                JSONArray list = all(app);
                for (int i = 0; i < list.length(); i++) {
                    JSONObject item = list.optJSONObject(i);
                    if (item == null || !item.optBoolean("external") || id == null || !id.equals(item.optString("id"))) continue;
                    for (int j = i + 1; j < list.length(); j++) {
                        JSONObject duplicate = list.optJSONObject(j);
                        if (duplicate != null && id.equals(duplicate.optString("id")))
                            throw new IllegalStateException("系统安装记录编号重复，已保留缓存");
                    }
                    InstallerCache.closeLease(app, item);
                    item.put("state", "uncertain").put("result", "系统安装器已返回，结果待核对");
                    save(app, list); // End the durable lease even if PackageManager verification throws below.
                    try {
                        String state = "uncertain";
                        try {
                            if (activityResult == android.app.Activity.RESULT_CANCELED) {
                                state = "cancelled"; result = fail("系统安装已取消；若系统未返回准确结果，请在应用列表核对");
                            } else if (activityResult == android.app.Activity.RESULT_OK) {
                                java.util.List<String> expectedSigners=new ArrayList<>();
                                JSONArray recorded=item.optJSONArray("expectedSigners");
                                if(recorded!=null)for(int j=0;j<recorded.length();j++){
                                    String cert=recorded.getString(j);
                                    if(!cert.matches("[a-f0-9]{64}"))throw new IllegalStateException("安装记录签名无效");
                                    expectedSigners.add(cert);
                                }
                                result=verifiedInstall(app,item.optString("package"),item.optLong("expectedVersion",-1),
                                        expectedSigners,new Shell.Result(true,"系统安装成功，已核对版本及可确认的签名"));
                                if(result.ok)state="applied";
                            } else result = fail("系统安装结果待确认，请在应用列表核对");
                        } catch (Exception e) { result = fail("系统安装结果待确认：" + e.getMessage()); }
                        item.put("state", state).put("result", result.output); save(app, list);
                    } finally {
                        try { InstallerCache.releaseClosedLease(app, item, list); }
                        catch (Exception cleanup) { result = new Shell.Result(result.ok, result.output + "\n安装缓存暂未清理：" + cleanup.getMessage()); }
                    }
                    break;
                }
            } catch (Exception e) { result = fail("系统安装结果待确认：" + e.getMessage()); }
            Shell.Result done = result; Shell.ui(() -> cb.done(done));
        });
    }

    private static void applyInternal(Context c, String title, String pkg, Planner planner,
                                      boolean install, Shell.Callback cb) {
        Context app = c.getApplicationContext();
        Shell.background(() -> {
            Shell.Result result;
            try {
                if (!primaryUser()) throw new IllegalStateException("当前版本仅支持主用户，已阻止修改");
                if (!Shell.ready()) throw new IllegalStateException("Shizuku 未连接或授权已失效");
                if (!UndoPolicy.scope(pkg)) throw new IllegalStateException("无效操作范围");
                if ("@system:display".equals(pkg)) reconcileDisplay(app);
                String protection = install ? null : protectionReason(app, pkg);
                if (protection != null) throw new IllegalStateException(protection);
                Plan plan = planner.prepare();
                if (plan == null || plan.operation == null) throw new IllegalStateException("没有可执行的改动");
                JSONArray list = all(app);
                JSONObject item = new JSONObject().put("id", UUID.randomUUID().toString())
                        .put("title", title).put("package", pkg).put("state", "pending")
                        .put("time", System.currentTimeMillis());
                if (install && plan.undo != null) throw new IllegalStateException("安装不得携带其他修改指令");
                if(plan.owner!=null){
                    if(!pkg.equals(plan.owner.pkg)||plan.owner.first<=0||plan.undo==null)throw new IllegalStateException("Invalid permission target");
                    item.put("accessUid",plan.owner.uid).put("accessInstalled",plan.owner.first).put("accessUpdated",plan.owner.updated);
                }
                if(plan.backgroundExpected!=null)item.put("backgroundExpected",plan.backgroundExpected);
                if(plan.systemOriginal!=null){
                    item.put("systemIdentity",plan.systemOriginal.identity).put("systemOriginalInstalled",plan.systemOriginal.installed)
                            .put("systemOriginalEnabled",plan.systemOriginal.enabled);
                }
                if (plan.undo != null) {
                    if (plan.undo.length == 0 || plan.undo.length > 16) throw new IllegalStateException("还原步骤数量无效");
                    JSONArray commands = new JSONArray();
                    for (String[] cmd : plan.undo) commands.put(new JSONArray(Arrays.asList(cmd)));
                    item.put("undoSteps", commands);
                    if (validatedUndoSteps(app, item) == null) throw new IllegalStateException("还原指令不安全，已阻止修改");
                } else {
                    item.put("irreversible", true);
                    if (plan.leavesNoState && !install) item.put("leavesNoState", true);
                }
                if (plan.displayToken != null) item.put("displayToken", plan.displayToken);
                if (plan.targets != null) {
                    if (install || plan.targets.length > 8) throw new IllegalStateException("无效的关联对象");
                    for (String key : plan.targets) {
                        String targetProtection = protectionReason(app, key);
                        if (targetProtection != null) throw new IllegalStateException(targetProtection);
                    }
                    item.put("targets", new JSONArray(Arrays.asList(plan.targets)));
                }
                if (list.length() >= 10000) throw new IllegalStateException("记录已达上限，请先导出与整理记录");
                list.put(item);
                save(app, list); // Fail closed before sending anything.
                String blocked = install ? null : protectionReason(app, pkg);
                if (plan.targets != null) for (String key : plan.targets) {
                    String targetProtection = protectionReason(app, key);
                    if (blocked == null) blocked = targetProtection;
                }
                if (blocked != null) result = Shell.refused("执行前保护检查阻止操作：" + blocked);
                else if(plan.preflight!=null){
                    Shell.Result check=plan.preflight.run();
                    result=check.ok?plan.operation.run():check;
                }else result = plan.operation.run();
                if(result.ok&&plan.systemOriginal!=null){
                    try{
                        PermissionControl.foreground(app);PermissionControl.requireSession(app,plan.systemSession);
                        SystemUndoPolicy.State current=SystemAppIdentity.read(app,pkg);
                        PermissionControl.requireSession(app,plan.systemSession);
                        if(!plan.systemOriginal.identity.equals(current.identity)||plan.systemOriginal.installed==current.installed||Guard.isProtected(app,pkg))
                            result=fail("系统应用 APK 身份或安装状态未确认");
                        else if(current.installed)item.put("systemAppliedEnabled",current.enabled);
                    }catch(Exception error){result=fail("系统应用操作后身份未确认");}
                }
                // "unchanged": refused with nothing modified, so there is nothing to undo or protect.
                item.put("state", result.ok ? "applied" : result.unchanged ? "unchanged" : "uncertain");
                item.put("result", result.output.length() > 500 ? result.output.substring(0, 500) : result.output);
                save(app, list);
            } catch (Exception e) { result = fail("操作未确认完成：" + e.getMessage()); }
            Shell.Result done = result;
            Shell.ui(() -> cb.done(done));
        });
    }

    static boolean outstanding(JSONObject o) {
        return o != null && !o.optBoolean("irreversible") && !"restored".equals(o.optString("state"))
                && !"unchanged".equals(o.optString("state"))
                && (o.optJSONArray("undo") != null || o.optJSONArray("undoSteps") != null);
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

    // Only known command shapes and scopes may be replayed from durable data.
    private static String[][] validatedUndoSteps(Context c, JSONObject item) {
        String key = packageOf(item);
        if (!primaryUser() || !UndoPolicy.scope(key)) return null;
        if (protectedScope(c, key)) return null;
        JSONArray targets = item.optJSONArray("targets");
        if (targets != null) for (int i = 0; i < targets.length(); i++) if (protectedScope(c, targets.optString(i))) return null;
        JSONArray steps = item.optJSONArray("undoSteps");
        if (steps == null) {
            JSONArray legacy = item.optJSONArray("undo");
            if (legacy == null) return null;
            steps = new JSONArray().put(legacy);
        }
        if (steps.length() < 1 || steps.length() > 16) return null;
        String[][] commands = new String[steps.length()][];
        for (int i = 0; i < commands.length; i++) {
            JSONArray raw = steps.optJSONArray(i);
            if (raw == null) return null;
            String[] a = new String[raw.length()];
            for (int j = 0; j < a.length; j++) {
                Object value = raw.opt(j);
                if (!(value instanceof String)) return null;
                a[j] = (String) value;
            }
            commands[i] = UndoPolicy.normalize(key, a);
            if (commands[i] == null) return null;
            boolean permission="pm".equals(a[0])&&("grant".equals(a[1])||"revoke".equals(a[1]));
            boolean mediaOp="cmd".equals(a[0])&&"appops".equals(a[1])&&PermissionControl.supportedOp(commands[i][6]);
            boolean owned=item.has("accessUid")||item.has("accessInstalled");
            if(item.has("backgroundExpected")){
                String[] normalized=commands[i];String expected=item.optString("backgroundExpected","");
                if(commands.length!=1||normalized.length!=8||!owned||!item.has("accessUpdated")
                        ||!"cmd".equals(normalized[0])||!"appops".equals(normalized[1])
                        ||!BackgroundPolicy.OP.equals(normalized[6])||!BackgroundPolicy.desired(expected)
                        ||expected.equals(normalized[7]))return null;
            }
            if(permission||mediaOp||owned){
                try{
                    AccessPolicy.Row now=AccessStore.read(c,key);
                    boolean appOp="cmd".equals(a[0])&&"appops".equals(a[1]);
                    if(now.first<=0||(permission||appOp)&&!PermissionControl.singleOwner(c.getPackageManager(),now))return null;
                    if(item.has("accessUid")||item.has("accessInstalled")){
                        if(item.optInt("accessUid",-1)!=now.uid||item.optLong("accessInstalled",-1)!=now.first)return null;
                        if(item.has("accessUpdated")&&item.optLong("accessUpdated",-1)!=now.updated)return null;
                    }else if(mediaOp||item.optLong("time",0)<now.first)return null;
                    if(mediaOp&&now.system)return null;
                }catch(Exception e){return null;}
            }
            if (a[0].equals("modify-file") && (!FilePolicy.validFileUndo(a[1], a[2], a[3]) || protectedScope(c, "@file:" + a[2]))) return null;
            // A stored inverse uninstall must never remove a user's installed app.
            if (a[0].equals("pm") && a[1].equals("uninstall")) {
                try {
                    android.content.pm.ApplicationInfo info = c.getPackageManager().getApplicationInfo(key,
                            android.content.pm.PackageManager.MATCH_UNINSTALLED_PACKAGES);
                    if ((info.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0) return null;
                } catch (Exception e) { return null; }
            }
            if (a[0].equals("pm") && (a[1].equals("grant") || a[1].equals("revoke"))) {
                try {
                    android.content.pm.PermissionInfo info = c.getPackageManager().getPermissionInfo(a[5], 0);
                    if ((info.protectionLevel & android.content.pm.PermissionInfo.PROTECTION_MASK_BASE)
                            != android.content.pm.PermissionInfo.PROTECTION_DANGEROUS) return null;
                    android.content.pm.PackageInfo target = c.getPackageManager().getPackageInfo(key,
                            android.content.pm.PackageManager.GET_PERMISSIONS);
                    if (target.requestedPermissions == null || !Arrays.asList(target.requestedPermissions).contains(a[5])) return null;
                    if (target.applicationInfo == null || target.applicationInfo.targetSdkVersion < 23) return null;
                } catch (Exception e) { return null; }
            }
        }
        boolean systemStep=false;
        for(String[] cmd:commands){
            if(("cmd".equals(cmd[0])&&"package".equals(cmd[1])&&"install-existing".equals(cmd[2]))
                    ||("pm".equals(cmd[0])&&"uninstall".equals(cmd[1])))systemStep=true;
        }
        if(systemStep||item.has("systemIdentity")){
            try{
                SystemUndoPolicy.State original=systemOriginal(item);
                if(!SystemUndoPolicy.commands(key,original,commands)
                        ||!original.identity.equals(SystemAppIdentity.read(c,key).identity))return null;
            }catch(Exception error){return null;}
        }
        return commands;
    }

    private static SystemUndoPolicy.State systemOriginal(JSONObject item){
        if(!(item.opt("systemOriginalInstalled") instanceof Boolean)||!(item.opt("systemOriginalEnabled") instanceof Number))
            throw new IllegalArgumentException("Missing system identity");
        return new SystemUndoPolicy.State(item.optString("systemIdentity",""),item.optBoolean("systemOriginalInstalled"),
                item.optInt("systemOriginalEnabled",-2));
    }

    /** Reconcile only the watchdog's terminal state; a missing service is never called success. */
    static void reconcileDisplay(Context c) {
        if (!Shell.ready()) return;
        try {
            JSONArray list = all(c); boolean changed = false;
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.optJSONObject(i);
                if (item == null || !outstanding(item)) continue;
                String token = item.optString("displayToken");
                if (!token.matches("[a-f0-9]{32}")) continue;
                Shell.Result r = Shell.displayStatusNow(token);
                if (r.ok && r.output.startsWith("restored\n")) {
                    item.put("state", "restored").put("result", "显示预览已由独立看门狗自动还原"); changed = true;
                }
            }
            if (changed) save(c, list);
        } catch (Exception ignored) { /* caller retains unknown records */ }
    }

    private static List<String> affected(JSONObject item) {
        List<String> keys = new ArrayList<>();
        String key = packageOf(item);
        JSONArray targets = item.optJSONArray("targets");
        if (targets != null && targets.length() == 2 && key.equals(targets.optString(0))
                && UndoPolicy.copiedSource(item.optBoolean("irreversible"), key, item.optString("title"))) {
            keys.add(targets.optString(1));
            return keys;
        }
        keys.add(key);
        if (targets != null) for (int i = 0; i < targets.length(); i++) keys.add(targets.optString(i));
        JSONArray undo = item.optJSONArray("undoSteps");
        if (key.startsWith("@file:") && undo != null) for (int i = 0; i < undo.length(); i++) {
            JSONArray a = undo.optJSONArray(i);
            if (a != null && a.length() == 4 && a.optString(0).equals("modify-file")) {
                keys.add("@file:" + a.optString(2)); keys.add("@file:" + a.optString(3));
            }
        }
        return keys;
    }

    private static boolean conflict(JSONObject a, JSONObject b) {
        for (String x : affected(a)) for (String y : affected(b)) {
            if (x.isEmpty() || y.isEmpty() || x.equals(y)) return true;
            if (x.startsWith("@file:") && y.startsWith("@file:") &&
                    (x.startsWith(y + "/") || y.startsWith(x + "/"))) return true;
        }
        return false;
    }

    static boolean canRestore(JSONArray list, int index) {
        JSONObject o = list.optJSONObject(index);
        if (!outstanding(o)) return false;
        // Do not overwrite a newer change to the same package or an ambiguous legacy record.
        for (int i = index + 1; i < list.length(); i++) {
            if(blocksRestore(o,list.optJSONObject(i)))return false;
        }
        return true;
    }
    private static boolean blocksRestore(JSONObject original,JSONObject newer){
        if(newer==null)return true;
        String state=newer.optString("state");
        if("restored".equals(state)||"cancelled".equals(state)||"unchanged".equals(state))return false;
        if(UndoPolicy.leavesNoState(newer.optBoolean("irreversible"),newer.optBoolean("leavesNoState"),
                newer.optString("package"),newer.optString("title")))return false;
        return conflict(original,newer);
    }
    static List<Integer> blockers(JSONArray records,int index){
        List<Integer> result=new ArrayList<>();
        JSONObject original=records.optJSONObject(index);
        if(outstanding(original))for(int i=records.length()-1;i>index;i--)
            if(blocksRestore(original,records.optJSONObject(i)))result.add(i);
        return result;
    }

    private static Shell.Result restore(Context c, JSONArray list, int index) throws JSONException {
        JSONObject item = list.optJSONObject(index);
        if (!canRestore(list, index)) return fail("请先处理该应用较新的改动");
        String[][] commands = validatedUndoSteps(c, item);
        if (commands == null) return fail("还原指令不安全、关键组件受保护或用户不受支持");
        if (!Shell.ready()) return fail("Shizuku 未连接或授权已失效");
        if(item.has("systemIdentity"))return restoreSystem(c,list,item,commands);
        String before = item.optString("state");
        item.put("state", "restoring"); save(c, list);
        Shell.Result r = new Shell.Result(true, "还原完成");
        String display = item.optString("displayToken");
        if (!display.isEmpty()) {
            Shell.Result state = Shell.displayStatusNow(display);
            if (!state.ok) return fail("无法核实显示预览状态：" + state.output);
            if (state.output.startsWith("restored\n")) {
                item.put("state", "restored"); save(c, list); return new Shell.Result(true, "显示设置已自动还原");
            }
            if (!state.output.startsWith("kept\n")) {
                r = Shell.displayDecisionNow(display, false);
                if (!r.ok) return fail("无法确认显示还原：" + r.output);
                item.put("state", "restored"); save(c, list); return r;
            }
        }
        int completed = item.optInt("restoreStep", 0);
        if (completed < 0 || completed > commands.length) return fail("还原步骤记录损坏");
        for (int i = completed; i < commands.length; i++) {
            if (validatedUndoSteps(c, item) == null) { r = fail("保护状态发生变化，已停止还原"); break; }
            String[] cmd = commands[i];
            if (cmd[0].equals("pm") && (cmd[1].equals("grant") || cmd[1].equals("revoke"))) {
                Shell.Result dump = Shell.runNow("dumpsys", "package", cmd[4]);
                try {
                    if (!dump.ok) throw new IllegalStateException(dump.output);
                    AppPermissionPolicy.State permission = AppPermissionPolicy.parse(dump.output, cmd[4], cmd[5]);
                    String blocked = permission.blockedReason();
                    if (blocked != null) throw new IllegalStateException(blocked);
                } catch (Exception e) { r = fail("无法安全还原权限：" + e.getMessage()); break; }
            }
            if (cmd[0].equals("wm")) {
                Shell.Result user = Shell.runNow("am", "get-current-user");
                if (!user.ok || !user.output.trim().equals("0")) { r = fail("当前前台用户不是主用户，已阻止显示还原"); break; }
            }
            Object backgroundSession=null;
            if(item.has("accessInstalled")){
                Shell.Result user=Shell.runNow("am","get-current-user");
                if(!user.ok||!"0".equals(user.output.trim())||validatedUndoSteps(c,item)==null){
                    r=fail(c.getString(R.string.pa_identity));break;
                }
                if(item.has("backgroundExpected")){
                    backgroundSession=Shell.connectionIdentity();
                    BackgroundPolicy.Restore decision;
                    try{
                        PermissionControl.requireSession(c,backgroundSession);
                        decision=BackgroundPolicy.restore(AppOperations.readBackground(cmd[5]),cmd[7],
                                item.optString("backgroundExpected",""));
                        PermissionControl.foreground(c);PermissionControl.requireSession(c,backgroundSession);
                    }catch(Exception changed){r=fail(c.getString(R.string.pa_session));break;}
                    if(decision==BackgroundPolicy.Restore.REFUSE){r=fail(c.getString(R.string.pa_cannot));break;}
                    if(validatedUndoSteps(c,item)==null){r=fail(c.getString(R.string.pa_identity));break;}
                    if(decision==BackgroundPolicy.Restore.ALREADY){
                        item.put("restoreStep",i+1);save(c,list);r=new Shell.Result(true,c.getString(R.string.ops_restored,cmd[6]));continue;
                    }
                }
                if("cmd".equals(cmd[0])&&"appops".equals(cmd[1])&&PermissionControl.supportedOp(cmd[6])){
                    AppOpPolicy.Observation mode=PermissionControl.readObservation(cmd[5],cmd[6]);
                    // Old allow inverses may have been produced from a platform default.
                    boolean already=mode.confirms(cmd[7])||!item.has("accessUpdated")
                            &&"allow".equals(cmd[7])&&mode.source==AppOpPolicy.Source.DEFAULT&&"allow".equals(mode.mode);
                    if(already){
                        if(validatedUndoSteps(c,item)==null){r=fail(c.getString(R.string.pa_identity));break;}
                        item.put("restoreStep",i+1);save(c,list);r=new Shell.Result(true,c.getString(R.string.ops_restored,cmd[6]));continue;
                    }
                    if(!mode.confirms("ignore")){r=fail(c.getString(R.string.pa_cannot));break;}
                }
            }
            r = UndoVerifier.run(c, cmd);
            if(r.ok&&item.has("accessUpdated")&&"cmd".equals(cmd[0])&&"appops".equals(cmd[1])
                    &&PermissionControl.supportedOp(cmd[6])&&!PermissionControl.readObservation(cmd[5],cmd[6]).confirms(cmd[7]))
                r=fail(c.getString(R.string.pa_unclear));
            if(r.ok&&item.has("backgroundExpected")){
                try{
                    PermissionControl.foreground(c);PermissionControl.requireSession(c,backgroundSession);
                    if(!BackgroundPolicy.exact(AppOperations.readBackground(cmd[5]),cmd[7])
                            ||backgroundSession!=Shell.connectionIdentity())r=fail(c.getString(R.string.pa_unclear));
                }catch(Exception changed){r=fail(c.getString(R.string.pa_unclear));}
            }
            if(r.ok&&item.has("accessInstalled")&&validatedUndoSteps(c,item)==null)
                r=fail(c.getString(R.string.pa_identity));
            if (!r.ok) break;
            item.put("restoreStep", i + 1); save(c, list);
        }
        // A file undo that was refused without touching anything leaves the record as it was.
        item.put("state", r.ok ? "restored" : r.unchanged && !before.isEmpty() ? before : "uncertain");
        save(c, list);
        return r;
    }

    /** System APK transitions cannot reuse a package-name-only inverse, even following a restart. */
    private static Shell.Result restoreSystem(Context c,JSONArray list,JSONObject item,String[][] commands)throws JSONException{
        String pkg=packageOf(item);Shell.Result result=fail("系统应用还原状态未确认");
        try{
            SystemUndoPolicy.State original=systemOriginal(item);
            Object session=Shell.connectionIdentity();
            int step=item.optInt("restoreStep",0);
            item.put("state","restoring");save(c,list);
            while(true){
                PermissionControl.requireSession(c,session);PermissionControl.foreground(c);
                if(validatedUndoSteps(c,item)==null)throw new IllegalStateException("系统 APK 身份或保护状态已变化");
                SystemUndoPolicy.State current=SystemAppIdentity.read(c,pkg);
                SystemUndoPolicy.Decision decision=SystemUndoPolicy.decide(original,current,step,
                        item.optInt("systemAppliedEnabled",-1),item.optInt("systemIntermediateEnabled",-1));
                if(decision==SystemUndoPolicy.Decision.COMPLETE){result=new Shell.Result(true,"已核实原系统 APK 与安装／启用状态");break;}
                if(decision!=SystemUndoPolicy.Decision.APPLY||step>=commands.length)
                    throw new IllegalStateException("安装或启用状态已变化，拒绝覆盖其他修改");
                if(step==1&&!AppCommandPolicy.canSwitchEnabledState(Shell.rootServer(),current.enabled,original.enabled))
                    throw new IllegalStateException("系统拒绝恢复原启用状态");
                if(Guard.isProtected(c,pkg)||!current.same(SystemAppIdentity.read(c,pkg)))
                    throw new IllegalStateException("执行前系统应用状态已变化");
                PermissionControl.requireSession(c,session);
                Shell.Result changed=UndoVerifier.run(c,commands[step]);
                if(!changed.ok){result=changed;break;}
                PermissionControl.foreground(c);PermissionControl.requireSession(c,session);
                SystemUndoPolicy.State after=SystemAppIdentity.read(c,pkg);
                if(!original.identity.equals(after.identity)||Guard.isProtected(c,pkg))
                    throw new IllegalStateException("操作后 APK 身份不一致");
                if(step==0&&original.installed){
                    if(!after.installed)throw new IllegalStateException("装回未确认");
                    item.put("systemIntermediateEnabled",after.enabled);
                }else if(!original.same(after))throw new IllegalStateException("未恢复原安装／启用状态");
                step++;item.put("restoreStep",step);save(c,list);
            }
        }catch(Exception error){result=fail("系统应用还原已停止："+error.getMessage());}
        item.put("state",result.ok?"restored":"uncertain");save(c,list);
        return result;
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
            reconcileDisplay(c);
            JSONArray list = all(c);
            int restored = 0, skipped = 0, blocked = 0, refused = 0, unusable = 0;
            StringBuilder reasons = new StringBuilder(), dropped = new StringBuilder();
            for (int i = list.length() - 1; i >= 0; i--) {
                JSONObject item = list.optJSONObject(i);
                if (item == null) return fail("记录损坏，停止还原");
                if ("unchanged".equals(item.optString("state"))) continue;
                if (item.optBoolean("irreversible")) { skipped++; continue; }
                if ("restored".equals(item.optString("state"))) continue;
                // Blocked by a newer change that cannot be undone (permanent delete, uninstall, a
                // refused file undo): leave it and carry on. Older records of the same object stay blocked by it too.
                if (!canRestore(list, i)) { blocked++; continue; }
                // App uninstalled outside Modify, now a protected component, or an unusable record:
                // nothing is run for it, so it must not keep every older change from being restored.
                if (validatedUndoSteps(c, item) == null) {
                    if (++unusable <= 5) dropped.append("\n· ").append(item.optString("title"));
                    continue;
                }
                Shell.Result r = restore(c, list, i);
                if (!r.ok && r.unchanged) {
                    // Nothing was touched (name taken, item gone): the rest can still be restored.
                    if (++refused <= 5) reasons.append("\n· ").append(item.optString("title")).append("：").append(r.output);
                    continue;
                }
                if (!r.ok) return fail("已还原 " + restored + " 项；停止于 " + item.optString("title") + "：" + r.output);
                restored++;
            }
            return new Shell.Result(true, "已还原 " + restored + " 项；不可还原记录 " + skipped + " 项"
                    + (blocked == 0 ? "" : "\n另有 " + blocked + " 项因为同一对象之后还有无法还原的改动（例如永久删除、卸载），已跳过，没有还原。")
                    + (refused == 0 ? "" : "\n" + refused + " 项文件还原被拒绝，没有改动任何文件，已跳过：" + reasons
                    + (refused > 5 ? "\n…" : ""))
                    + (unusable == 0 ? "" : "\n" + unusable + " 项无法执行还原（应用已卸载、现在属于受保护的关键组件，或记录无效），没有改动任何内容，已跳过：" + dropped
                    + (unusable > 5 ? "\n…" : "")));
        } catch (Exception e) { return fail("还原未确认完成：" + e.getMessage()); }
    }

    static Shell.Result clearRestored(Context c) {
        try {
            JSONArray list = all(c), retained = new JSONArray(); int count = 0;
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.optJSONObject(i);
                if (item != null && "restored".equals(item.optString("state"))) count++; else retained.put(list.get(i));
            }
            save(c, retained); return new Shell.Result(true, "已清除 " + count + " 条已还原记录");
        } catch (Exception e) { return fail("记录未清除：" + e.getMessage()); }
    }
}

