package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** System tuning UI. The on-screen countdown is informational; rollback lives in shell. */
public class TuningActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Button> mutationButtons = new ArrayList<>();
    private TextView connection, output, resolutionInfo, densityInfo, refreshInfo, previewInfo;
    private EditText resolution, density;
    private Spinner rates;
    private Button keep, revert;
    private float[] supported = new float[0];
    private boolean busy, resumed, polling, readySize, readyDensity, loading;
    private String token;
    private long deadline;
    private final Runnable shellChanged = () -> {
        if (!alive()) return;
        updateControls();
        if (resumed && Shell.ready() && token != null) poll();
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!resumed || token == null || !alive()) return;
            long left = deadline <= 0 ? 0 : Math.max(0, (deadline - SystemClock.elapsedRealtime() + 999) / 1000);
            previewInfo.setText(deadline <= 0 ? "正在核对上次屏幕预览状态…"
                    : left > 0 ? "请在 " + left + " 秒内确认保留，否则独立保护程序自动还原。"
                    : "确认时间已结束，正在核对自动还原结果…");
            if (Shell.ready()) poll();
            handler.postDelayed(this, 500);
        }
    };

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle("优化");
        LinearLayout box = Ui.page(this);
        Ui.text(box, "显示与动画", 23);
        connection = Ui.text(box, "", 14);
        Ui.text(box, "修改会写入改动记录。分辨率和 DPI 先预览，10 秒未确认自动恢复修改前的覆盖值。", 14);
        output = Ui.text(box, "", 14);
        Ui.button(box, "刷新状态", v -> load());

        Ui.text(box, "动画速度", 19);
        Spinner animations = new Spinner(this);
        String[] scales = {"0", "0.5", "1", "1.5", "2"};
        animations.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item,
                new String[]{"关闭动画", "0.5 倍（更快）", "1 倍", "1.5 倍", "2 倍"}));
        animations.setSelection(2);
        box.addView(animations);
        mutationButtons.add(Ui.button(box, "应用动画速度", v -> {
            if (!startWork()) return;
            TuningController.animations(getApplicationContext(), scales[animations.getSelectedItemPosition()], this::completed);
        }));

        Ui.text(box, "分辨率", 19);
        resolutionInfo = Ui.text(box, "等待读取…", 14);
        resolution = input(box, "例如 1080x2400", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        mutationButtons.add(Ui.button(box, "预览分辨率", v -> preview("size", resolution.getText().toString())));
        mutationButtons.add(Ui.button(box, "预览恢复物理分辨率", v -> preview("size", "reset")));

        Ui.text(box, "DPI", 19);
        densityInfo = Ui.text(box, "等待读取…", 14);
        density = input(box, "例如 420", InputType.TYPE_CLASS_NUMBER);
        mutationButtons.add(Ui.button(box, "预览 DPI", v -> preview("density", density.getText().toString())));
        mutationButtons.add(Ui.button(box, "预览恢复物理 DPI", v -> preview("density", "reset")));

        previewInfo = Ui.text(box, "没有等待确认的屏幕预览。", 16);
        keep = Ui.button(box, "确认保留这次屏幕设置", v -> decide(true));
        revert = Ui.button(box, "立即还原这次屏幕设置", v -> decide(false));

        Ui.text(box, "刷新率上限", 19);
        refreshInfo = Ui.text(box, "等待读取…", 14);
        Ui.text(box, "仅列出屏幕报告的刷新率。标准设置可能受厂商、省电及温度策略覆盖；不会承诺强制锁帧。", 13);
        rates = new Spinner(this); box.addView(rates);
        mutationButtons.add(Ui.button(box, "应用刷新率上限", v -> {
            int pos = rates.getSelectedItemPosition();
            if (pos < 0 || pos >= supported.length || !startWork()) return;
            TuningController.refreshRate(getApplicationContext(), supported[pos], this::completed);
        }));
        updateControls();
    }

    private EditText input(LinearLayout box, String hint, int type) {
        EditText edit = new EditText(this); edit.setSingleLine(true); edit.setHint(hint); edit.setInputType(type); box.addView(edit); return edit;
    }

    @Override protected void onResume() {
        super.onResume(); resumed = true; Shell.listen(shellChanged); Shell.connect();
        String persisted = TuningController.savedPreview(this);
        if (persisted != null) token = persisted;
        updateControls();
        handler.removeCallbacks(tick);
        if (token != null) tick.run();
        load();
    }
    @Override protected void onPause() {
        resumed = false; handler.removeCallbacks(tick); Shell.unlisten(shellChanged); super.onPause();
    }
    @Override protected void onDestroy() { handler.removeCallbacksAndMessages(null); super.onDestroy(); }

    private boolean alive() { return !isFinishing() && !isDestroyed(); }
    private boolean startWork() {
        if (busy || token != null || !Shell.ready()) return false;
        busy = true; output.setText("正在执行并核对…"); updateControls(); return true;
    }

    private void updateControls() {
        if (connection == null) return;
        boolean ready = Shell.ready();
        connection.setText(!Shell.running() ? "Shizuku 未启动，请先回首页启动并授权。" : !Shell.granted()
                ? "Shizuku 尚未授权，请先回首页授权。" : !ready ? "正在连接 Shizuku…" : "Shizuku 已连接");
        boolean enabled = ready && !busy && token == null;
        for (Button button : mutationButtons) button.setEnabled(enabled);
        if (mutationButtons.size() >= 6) {
            mutationButtons.get(1).setEnabled(enabled && readySize);
            mutationButtons.get(2).setEnabled(enabled && readySize);
            mutationButtons.get(3).setEnabled(enabled && readyDensity);
            mutationButtons.get(4).setEnabled(enabled && readyDensity);
            mutationButtons.get(5).setEnabled(enabled && Build.VERSION.SDK_INT >= 29 && supported.length > 1);
        }
        if (keep != null) {
            keep.setEnabled(ready && !busy && token != null && deadline > SystemClock.elapsedRealtime());
            revert.setEnabled(ready && !busy && token != null);
        }
    }

    private void load() {
        if (loading || !alive()) return;
        if (!Shell.ready()) { updateControls(); return; }
        loading = true;
        Shell.background(() -> {
            TuningController.DisplayState sizeState = null, dpiState = null;
            String sizeMessage, dpiMessage, ratesMessage;
            float[] foundRates;
            try { sizeState = TuningController.readDisplay("size"); sizeMessage = sizeState.description(); }
            catch (RuntimeException e) { sizeMessage = "不可用：" + e.getMessage(); }
            try { dpiState = TuningController.readDisplay("density"); dpiMessage = dpiState.description(); }
            catch (RuntimeException e) { dpiMessage = "不可用：" + e.getMessage(); }
            try {
                foundRates = TuningController.supportedRefreshRates(getApplicationContext());
                ratesMessage = TuningController.actualRefreshRate(getApplicationContext());
                if (Build.VERSION.SDK_INT < 29) ratesMessage += "\n此 Android 版本没有通用刷新率设置接口。";
                else if (foundRates.length <= 1) ratesMessage += "\n此显示模式没有报告多个可选刷新率。";
            } catch (RuntimeException e) { foundRates = new float[0]; ratesMessage = "不可用：" + e.getMessage(); }
            TuningController.DisplayState finalSize = sizeState, finalDpi = dpiState;
            String finalSizeMessage = sizeMessage, finalDpiMessage = dpiMessage, finalRatesMessage = ratesMessage;
            float[] finalRates = foundRates;
            Shell.ui(() -> {
                loading = false; if (!alive()) return;
                readySize = finalSize != null; readyDensity = finalDpi != null;
                resolutionInfo.setText(finalSizeMessage); densityInfo.setText(finalDpiMessage); refreshInfo.setText(finalRatesMessage);
                if (resolution.getText().length() == 0 && finalSize != null) resolution.setText(finalSize.current());
                if (density.getText().length() == 0 && finalDpi != null) density.setText(finalDpi.current());
                supported = finalRates;
                List<String> labels = new ArrayList<>();
                for (float rate : supported) labels.add(String.format(Locale.ROOT, "%.2f Hz", rate));
                rates.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
                updateControls();
            });
        });
    }

    private void preview(String kind, String input) {
        if (busy || token != null || !Shell.ready()) return;
        new AlertDialog.Builder(this).setTitle("预览" + TuningValues.label(kind))
                .setMessage("确认后开始修改。请在 10 秒内点击“确认保留”，否则自动恢复原设置。退出或关闭 Modify 不会取消已启动的还原保护。")
                .setPositiveButton("开始预览", (dialog, which) -> {
                    if (!startWork()) return;
                    token = TuningController.displayPreview(getApplicationContext(), kind, input, r -> {
                        if (!alive()) return;
                        busy = false; output.setText(r.ok ? "预览已应用，请立即确认保留或等待还原。" : r.output);
                        updateControls();
                        if (resumed) { handler.removeCallbacks(tick); tick.run(); }
                    });
                }).setNegativeButton("取消", null).show();
    }

    private void decide(boolean retain) {
        if (busy || token == null || !Shell.ready()) return;
        busy = true; final String expected = token; updateControls();
        Shell.background(() -> {
            Shell.Result result = Shell.displayDecisionNow(expected, retain);
            Shell.ui(() -> {
                if (!alive() || !expected.equals(token)) return;
                busy = false;
                String state = TuningValues.state(result.output);
                if ("kept".equals(state) || "restored".equals(state)) endPreview(expected, state);
                else { output.setText(result.output); poll(); }
                updateControls();
            });
        });
    }

    private void poll() {
        if (polling || token == null || !Shell.ready()) return;
        polling = true; String expected = token;
        Shell.background(() -> {
            Shell.Result result = Shell.displayStatusNow(expected);
            Shell.ui(() -> {
                polling = false; if (!alive() || !expected.equals(token)) return;
                String state = TuningValues.state(result.output);
                if ("kept".equals(state) || "restored".equals(state)) endPreview(expected, state);
                else if ("unknown".equals(state) && !result.ok) {
                    // No optimistic success: preserve the journal for manual inspection.
                    output.setText("预览状态未确认：" + result.output + "\n请到改动记录检查；未确认成功的设置不会显示为已保留。");
                    TuningController.clearPreview(getApplicationContext(), expected);
                    token = null; deadline = 0; busy = false;
                    previewInfo.setText("预览状态未确认，请检查改动记录。");
                } else if ("failed".equals(state)) {
                    deadline = 0; busy = false; output.setText("自动还原未通过验证，请到改动记录重试还原。\n" + result.output);
                    previewInfo.setText("屏幕还原需要处理，已阻止继续预览。");
                    handler.removeCallbacks(tick);
                } else { deadline = TuningValues.deadline(result.output); }
                updateControls();
            });
        });
    }

    private void endPreview(String expected, String state) {
        TuningController.clearPreview(getApplicationContext(), expected);
        token = null; deadline = 0; busy = false; handler.removeCallbacks(tick);
        previewInfo.setText("kept".equals(state) ? "已确认保留；以后可在改动记录还原。" : "已恢复修改前的设置。");
        output.setText(previewInfo.getText()); load();
    }

    private void completed(Shell.Result result) {
        if (!alive()) return;
        busy = false; output.setText(result.output); updateControls(); load();
        if (result.ok) handler.postDelayed(() -> { if (resumed && alive()) load(); }, 1600);
    }
}
