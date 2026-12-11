package com.often591.modify;

import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.view.Display;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;
import java.util.UUID;

/** All reads and writes here run on Shell's worker; UI never performs Binder I/O. */
final class TuningController {
    static final String[] ANIMATION_KEYS = {"window_animation_scale", "transition_animation_scale", "animator_duration_scale"};
    private TuningController() {}

    static final class DisplayState {
        final String physical, override;
        DisplayState(String kind, String text) {
            physical = TuningValues.physical(kind, text);
            override = TuningValues.originalOverride(kind, text);
        }
        String current() { return "reset".equals(override) ? physical : override; }
        String description() { return "物理值 " + physical + "；" + ("reset".equals(override) ? "未设置覆盖值" : "覆盖值 " + override); }
    }

    static DisplayState readDisplay(String kind) {
        Shell.Result r = Shell.runNow("wm", kind);
        if (!r.ok) throw new IllegalStateException(TuningValues.label(kind) + "读取失败：" + r.output);
        return new DisplayState(kind, r.output);
    }

    static String readSetting(String table, String key) {
        Shell.Result r = Shell.runNow("settings", "--user", "0", "get", table, key);
        if (!r.ok) throw new IllegalStateException("读取 " + key + " 失败：" + r.output);
        return TuningValues.numericSetting(r.output.trim());
    }

    static String[] settingCommand(String table, String key, String value) {
        return value == null ? new String[]{"settings", "--user", "0", "delete", table, key}
                : new String[]{"settings", "--user", "0", "put", table, key, value};
    }

    static void animations(Context c, String scale, Shell.Callback callback) {
        if (!Arrays.asList("0", "0.5", "1", "1.5", "2").contains(scale)) {
            callback.done(new Shell.Result(false, "不支持的动画倍率")); return;
        }
        ChangeLog.apply(c, "动画速度 " + scale + " 倍", "@system:animation",
                () -> settingsPlan("global", ANIMATION_KEYS, new String[]{scale, scale, scale}, "动画设置已写入并回读验证"), callback);
    }

    static void refreshRate(Context c, float hz, Shell.Callback callback) {
        Context app = c.getApplicationContext();
        ChangeLog.apply(app, "刷新率上限 " + hz + " Hz", "@system:refresh", () -> {
            if (Build.VERSION.SDK_INT < 29) throw new IllegalStateException("Android 10 以下没有通用刷新率控制接口");
            boolean supported = false;
            for (float rate : supportedRefreshRates(app)) if (Math.abs(rate - hz) < 0.2f) supported = true;
            if (!supported) throw new IllegalStateException("屏幕未报告此刷新率，已阻止设置");
            String value = String.format(Locale.ROOT, "%.3f", hz);
            return settingsPlan("system", new String[]{"min_refresh_rate", "peak_refresh_rate"}, new String[]{"0", value},
                    "刷新率上限已写入并回读验证。实际刷新率仍受厂商策略、温度、省电模式和当前应用影响。");
        }, callback);
    }

    private static ChangeLog.Plan settingsPlan(String table, String[] keys, String[] values, String success) {
        String[] previous = new String[keys.length];
        String[][] commands = new String[keys.length][], undo = new String[keys.length][];
        for (int i = 0; i < keys.length; i++) {
            previous[i] = readSetting(table, keys[i]);
            commands[i] = settingCommand(table, keys[i], values[i]);
            undo[keys.length - 1 - i] = settingCommand(table, keys[i], previous[i]);
        }
        return ChangeLog.Plan.withUndo(() -> {
            for (int i = 0; i < commands.length; i++) {
                Shell.Result result = Shell.runNow(commands[i]);
                String reason = result.ok ? "设置回读不一致" : result.output;
                boolean verified = false;
                if (result.ok) {
                    try { verified = values[i].equals(readSetting(table, keys[i])); }
                    catch (RuntimeException e) { reason = e.getMessage(); }
                }
                if (!verified) {
                    List<String> failures = new ArrayList<>();
                    for (int j = i; j >= 0; j--) {
                        Shell.Result rollback = Shell.runNow(settingCommand(table, keys[j], previous[j]));
                        if (!rollback.ok) failures.add(keys[j] + "：" + rollback.output);
                        else {
                            try {
                                if (!java.util.Objects.equals(previous[j], readSetting(table, keys[j])))
                                    failures.add(keys[j] + "：还原回读不一致");
                            } catch (RuntimeException e) { failures.add(keys[j] + "：" + e.getMessage()); }
                        }
                    }
                    return new Shell.Result(false, "设置未完成：" + reason + (failures.isEmpty()
                            ? "\n已恢复本次修改前的设置。" : "\n还原未确认：" + String.join("；", failures)));
                }
            }
            return new Shell.Result(true, success);
        }, undo);
    }

    static String displayPreview(Context c, String kind, String input, Shell.Callback callback) {
        Context app = c.getApplicationContext();
        String token = UUID.randomUUID().toString().replace("-", "");
        ChangeLog.apply(app, TuningValues.label(kind) + "预览 " + input, "@system:display", () -> {
            DisplayState before = readDisplay(kind);
            String value = TuningValues.newDisplayValue(kind, input, before.physical);
            if (("reset".equals(value) && "reset".equals(before.override)) || value.equals(before.current()))
                throw new IllegalStateException("当前已经是此设置");
            if (!app.getSharedPreferences("tuning", Context.MODE_PRIVATE).edit().putString("preview", token).commit())
                throw new IllegalStateException("无法保存屏幕预览状态，已禁止修改");
            return new ChangeLog.Plan(() -> Shell.displayPreviewNow(token, kind, value, before.override),
                    new String[]{"wm", kind, before.override}).withDisplayToken(token);
        }, callback);
        return token;
    }

    static String savedPreview(Context c) {
        try {
            String token = c.getSharedPreferences("tuning", Context.MODE_PRIVATE).getString("preview", "");
            return TuningValues.token(token) ? token : null;
        } catch (RuntimeException e) { return null; }
    }

    static void clearPreview(Context c, String token) {
        if (token != null && token.equals(savedPreview(c)))
            c.getSharedPreferences("tuning", Context.MODE_PRIVATE).edit().remove("preview").apply();
    }

    static float[] supportedRefreshRates(Context c) {
        DisplayManager manager = (DisplayManager)c.getSystemService(Context.DISPLAY_SERVICE);
        Display display = manager == null ? null : manager.getDisplay(Display.DEFAULT_DISPLAY);
        if (display == null) return new float[0];
        Display.Mode current = display.getMode();
        TreeSet<Float> values = new TreeSet<>();
        for (Display.Mode mode : display.getSupportedModes()) {
            float rate = mode.getRefreshRate();
            if (mode.getPhysicalWidth() == current.getPhysicalWidth() && mode.getPhysicalHeight() == current.getPhysicalHeight()
                    && !Float.isNaN(rate) && !Float.isInfinite(rate) && rate >= 20 && rate <= 1000)
                values.add(Math.round(rate * 1000) / 1000f);
        }
        float[] result = new float[values.size()]; int i = 0;
        for (float value : values) result[i++] = value;
        return result;
    }

    static String actualRefreshRate(Context c) {
        try {
            DisplayManager manager = (DisplayManager)c.getSystemService(Context.DISPLAY_SERVICE);
            Display display = manager == null ? null : manager.getDisplay(Display.DEFAULT_DISPLAY);
            return display == null ? "当前刷新率不可读取" : String.format(Locale.ROOT, "当前显示模式 %.2f Hz", display.getRefreshRate());
        } catch (RuntimeException e) { return "刷新率读取受机型限制：" + e.getMessage(); }
    }
}
