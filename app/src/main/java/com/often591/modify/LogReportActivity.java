package com.often591.modify;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Result screen for a bug report. The analysis itself is the native engine (phonecheck.c) that writes one
 * plain-text page per category; this class lays those pages out as cards. It runs in its own process so
 * a native failure can never take the rest of the app down, and the process ends when the screen closes.
 */
public final class LogReportActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private static final int RED = 0xFFD93025, GREEN = 0xFF188038;
    private static boolean loaded;
    private static String loadError;
    private static volatile boolean done, analyzing, analysisFailed;
    private static int mode;      // 0 not chosen, 1 general, 2 professional
    private static int curTab;

    static {
        try { System.loadLibrary("ovlog"); loaded = true; } catch (UnsatisfiedLinkError e) { loadError = e.getMessage(); }
    }

    private native int analyze(String path, String outDir);
    private native double doneBytes();
    private native double totalBytes();

    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout root, tabRow, box;
    private HorizontalScrollView tabScroll;
    private ScrollView scroll;
    private File out;
    private int screen;     // 0 result pages, 1 raw list, 2 one raw section
    private int mainY;

    private static final class Cat {
        final String name, state; final int page; final boolean pro;
        Cat(String n, String s, int p, boolean pr) { name = n; state = s; page = p; pro = pr; }
    }
    private final List<Cat> cats = new ArrayList<>();
    private final List<String> tabNames = new ArrayList<>();
    private final List<List<Cat>> tabCats = new ArrayList<>();
    private final Map<Integer, LinearLayout> pageCache = new HashMap<>();
    private final Map<Integer, Map<String, View>> cardCache = new HashMap<>();
    private Map<String, View> cardOf = new HashMap<>();
    private final Map<String, String> pageText = new HashMap<>();

    private int dp(int v) { return Ui.dp(this, v); }
    private SharedPreferences prefs() { return getSharedPreferences("logreport", MODE_PRIVATE); }

    // ---- tab definitions: index of the tab, then the engine's category names (Traditional Chinese) ----
    private static final String[][] TAB_CATS = {
            {},
            {"處理器與螢幕", "零件與規格", "官方規格", "記憶體", "儲存空間"},
            {"系統", "安全檢查", "設定狀態"},
            {"電池", "電池查證", "充電紀錄", "耗電分析", "溫度"},
            {"網路", "藍牙", "定位 (GPS)"},
            {"應用程式", "使用時間", "權限使用", "通知與相機"},
            {"感測器", "音訊與震動"},
            {"穩定性", "錯誤訊息", "歷史紀錄", "背景凍結"},
            {"效能", "進階數據", "原始資料"}};
    private static final int[] TAB_LABELS = {R.string.lr_tab_overview, R.string.lr_tab_hardware, R.string.lr_tab_system,
            R.string.lr_tab_battery, R.string.lr_tab_network, R.string.lr_tab_apps, R.string.lr_tab_sensors,
            R.string.lr_tab_stability, R.string.lr_tab_pro};

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle(R.string.lr_title);
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        tabScroll = new HorizontalScrollView(this);
        tabScroll.setHorizontalScrollBarEnabled(false);
        tabRow = new LinearLayout(this);
        tabScroll.addView(tabRow);
        tabScroll.setVisibility(View.GONE);
        root.addView(tabScroll, new LinearLayout.LayoutParams(-1, -2));
        scroll = new ScrollView(this);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(12), dp(16), dp(16));
        scroll.addView(box);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.setOnApplyWindowInsetsListener((v, in) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = in.getInsets(android.view.WindowInsets.Type.systemBars() | android.view.WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
            }
            return in;
        });
        setContentView(root);

        out = new File(getCacheDir(), "out");
        if (mode == 0) mode = prefs().getInt("mode", 0);
        if (getIntent().getBooleanExtra("reopen", false)) {
            if (new File(out, "menu.txt").exists() && !analyzing) done = true;
            else { message(R.string.lr_no_last); return; }
        }
        if (done) { if (mode == 0) askMode(); else buildAll(); return; }
        if (!loaded) { message(R.string.lr_unsupported); return; }
        final String path = getIntent().getStringExtra("path");
        if (path == null) { finish(); return; }
        startAnalysis(path);
    }

    private void message(int res) {
        box.removeAllViews();
        TextView t = text(getString(res), 16, 0, false);
        box.addView(t);
    }

    // ---------- analysis ----------
    private void startAnalysis(final String path) {
        final TextView msg = text(getString(R.string.lr_preparing), 16, 0, false);
        final ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        box.addView(bar);
        box.addView(msg);
        final long start = System.currentTimeMillis();
        final Runnable ticker = new Runnable() {
            @Override public void run() {
                if(isDestroyed()||isFinishing())return;
                if(done){afterAnalyze();return;}
                if(analysisFailed){message(R.string.lr_failed);return;}
                double read = doneBytes(), total = totalBytes(), mb = 1048576d;
                bar.setProgress(total > 0 ? (int) Math.max(0, Math.min(1000, read * 1000 / total)) : 0);
                if (total <= 0) msg.setText(R.string.lr_preparing);
                else if (read >= total) msg.setText(R.string.lr_organizing);
                else {
                    double sec = (System.currentTimeMillis() - start) / 1000d, speed = sec > 0.3 ? read / mb / sec : 0;
                    StringBuilder b = new StringBuilder(getString(R.string.lr_analysing, (int) (read * 100 / total)));
                    b.append('\n').append(String.format(Locale.ROOT, "%.0f / %.0f MB", read / mb, total / mb));
                    if (speed > 0) b.append(String.format(Locale.ROOT, " · %.1f MB/s", speed));
                    if (speed > 0 && sec >= 1) b.append(" · ").append(getString(R.string.lr_left, (int) ((total - read) / mb / speed) + 1));
                    msg.setText(b);
                }
                handler.postDelayed(this, 200);
            }
        };
        handler.post(ticker);
        // This process has one native parser with shared global state. Reattach the
        // progress UI on rotation instead of launching a competing analysis.
        if(analyzing||analysisFailed||done)return;
        analyzing=true;
        // The engine uses a lot of stack: give its thread 64 MB.
        new Thread(null, () -> {
            try {
                deleteTree(out);
                if(!out.mkdirs()&&!out.isDirectory())return;
                LogData.prepare(getApplicationContext());
                done = analyze(path, out.getPath()) == 1;
            } catch(RuntimeException | LinkageError error) {
                done=false;
            } finally {
                analysisFailed=!done;
                analyzing=false;
            }
        }, "analyze", 64L * 1024 * 1024).start();
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }

    private void afterAnalyze() {
        final Runnable next = () -> { if (mode == 0) askMode(); else buildAll(); };
        if (!new File(out, "notreport.txt").exists()) { next.run(); return; }
        new AlertDialog.Builder(this).setTitle(R.string.lr_not_report_title).setMessage(R.string.lr_not_report)
                .setPositiveButton(R.string.lr_pick_again, (d, w) -> finish())
                .setNegativeButton(R.string.lr_show_anyway, (d, w) -> next.run())
                .setCancelable(false).show();
    }

    private void askMode() {
        new AlertDialog.Builder(this).setTitle(R.string.lr_mode_title)
                .setItems(new String[]{getString(R.string.lr_mode_general_desc), getString(R.string.lr_mode_pro_desc)}, (d, which) -> {
                    mode = which + 1;
                    prefs().edit().putInt("mode", mode).apply();
                    buildAll();
                }).setCancelable(false).show();
    }

    private String read(String name) {
        String cached = pageText.get(name);
        if (cached != null) return cached;
        File f = new File(out, name);
        String s = "";
        if (f.exists() && f.length() < (16 << 20)) {
            try (InputStream in = new FileInputStream(f)) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[1 << 16];
                int r;
                while ((r = in.read(buf)) > 0) b.write(buf, 0, r);
                s = new String(b.toByteArray(), StandardCharsets.UTF_8).trim();
            } catch (IOException ignored) { }
        }
        pageText.put(name, s);
        return s;
    }

    // ---------- small view helpers ----------
    private TextView text(CharSequence s, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        if (color != 0) t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.round(Ui.cardColor(this), 14, this));
        c.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        c.setLayoutParams(lp);
        return c;
    }

    private CharSequence colorize(String s) {
        String t = s.replace("[注意]", "⚠ " + getString(R.string.lr_warn)).replace("[正常]", "✓ " + getString(R.string.lr_ok));
        SpannableStringBuilder sb = new SpannableStringBuilder(t);
        String[] words = {"⚠ " + getString(R.string.lr_warn), "✓ " + getString(R.string.lr_ok)};
        int[] colors = {RED, GREEN};
        for (int i = 0; i < 2; i++) {
            int k = t.indexOf(words[i]);
            while (k >= 0) {
                sb.setSpan(new ForegroundColorSpan(colors[i]), k, k + words[i].length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                k = t.indexOf(words[i], k + 1);
            }
        }
        return sb;
    }

    private int stateColor(String s) { return s.contains("注意") ? RED : s.contains("正常") ? GREEN : 0; }

    private static final Pattern ROW = Pattern.compile("^ (\\S.{0,14}?)\\s{2,}(\\S.*)$");
    private static final Pattern SPEC = Pattern.compile("^ ([^ ：]{1,8})：(.+)$");
    private static final Pattern SUB = Pattern.compile("^\\s*-{2,}\\s*(.+?)\\s*-{2,}\\s*$");
    private static final Pattern BARE = Pattern.compile("(?<![\\w.(/])([a-z][a-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)+)(?![\\w.)/])");
    private final Map<String, String> labels = new HashMap<>();

    private String appLabel(String pkg) {
        if (labels.containsKey(pkg)) return labels.get(pkg);
        String r = null;
        try {
            String l = getPackageManager().getApplicationLabel(getPackageManager().getApplicationInfo(pkg, 0)).toString().trim();
            if (!l.isEmpty() && !l.equals(pkg)) r = l;
        } catch (Exception ignored) { }
        labels.put(pkg, r);
        return r;
    }

    /** Package names found in the report get the app's real name when this phone has the app. */
    private String labelize(String t) {
        if (t.indexOf('.') < 0) return t;
        Matcher m = BARE.matcher(t);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String l = appLabel(m.group(1));
            m.appendReplacement(sb, Matcher.quoteReplacement(l == null ? m.group() : l + " (" + m.group() + ")"));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private void row(LinearLayout parent, String label, String value) {
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, dp(5), 0, dp(5));
        TextView l = text(label, 14, Ui.muted(this), false);
        r.addView(l, new LinearLayout.LayoutParams(dp(104), -2));
        TextView v = text(colorize(labelize(value)), 14.5f, 0, false);
        v.setTextIsSelectable(true);
        r.addView(v, new LinearLayout.LayoutParams(0, -2, 1f));
        parent.addView(r);
    }

    // ---------- tabs and cards ----------
    private void loadCats() {
        cats.clear();
        String[] lines = read("menu.txt").split("\n");
        int i = 0;
        for (String line : lines) {
            if (line.trim().isEmpty()) continue;
            String[] f = line.split("\t", -1);
            i++;
            cats.add(new Cat(f[0], f.length > 1 ? f[1] : "", i, f.length > 2 && f[2].equals("2")));
        }
        tabNames.clear();
        tabCats.clear();
        java.util.Set<String> used = new java.util.HashSet<>();
        for (int t = 0; t < TAB_CATS.length; t++) {
            List<Cat> list = new ArrayList<>();
            for (String n : TAB_CATS[t]) {
                Cat c = find(n);
                if (c != null) { used.add(n); if (!c.pro || mode == 2) list.add(c); }
            }
            if (t == TAB_CATS.length - 1)
                for (Cat c : cats) if (!used.contains(c.name) && !c.name.equals("總覽") && (!c.pro || mode == 2)) list.add(c);
            if (t == 0 || !list.isEmpty()) { tabNames.add(getString(TAB_LABELS[t])); tabCats.add(list); }
        }
    }

    private Cat find(String name) {
        for (Cat c : cats) if (c.name.equals(name)) return c;
        return null;
    }

    private void buildAll() {
        screen = 0;
        pageCache.clear();
        cardCache.clear();
        String head = read("head.txt").split("\n")[0].trim();
        setTitle(head.isEmpty() ? getString(R.string.lr_title) : head);
        loadCats();
        tabScroll.setVisibility(View.VISIBLE);
        if (curTab >= tabNames.size()) curTab = 0;
        drawTabs();
        showTab(curTab, null);
        invalidateOptionsMenu();
    }

    private void drawTabs() {
        tabRow.removeAllViews();
        for (int i = 0; i < tabNames.size(); i++) {
            boolean warn = false;
            for (Cat c : tabCats.get(i)) if (c.state.contains("注意")) warn = true;
            final int idx = i;
            TextView t = text(tabNames.get(i) + (warn ? " ●" : ""), 15, i == curTab ? Ui.accent(this) : Ui.muted(this), i == curTab);
            t.setPadding(dp(16), dp(12), dp(16), dp(12));
            t.setOnClickListener(v -> { curTab = idx; drawTabs(); showTab(idx, null); });
            tabRow.addView(t);
        }
    }

    private void showTab(int i, String jump) {
        LinearLayout page = pageCache.get(i);
        if (page == null) {
            page = new LinearLayout(this);
            page.setOrientation(LinearLayout.VERTICAL);
            cardOf = new HashMap<>();
            if (i == 0) buildDashboard(page);
            else for (Cat c : tabCats.get(i)) page.addView(categoryCard(c));
            pageCache.put(i, page);
            cardCache.put(i, cardOf);
        }
        box.removeAllViews();
        if (page.getParent() != null) ((ViewGroup) page.getParent()).removeView(page);
        box.addView(page);
        Motion.reveal(page,8,0);
        final View target = jump == null ? null : cardCache.get(i).get(jump);
        final LinearLayout shown = page;
        scroll.post(() -> scroll.scrollTo(0, target == null ? 0 : Math.max(0, shown.getTop() + target.getTop() - dp(8))));
    }

    private void jumpTo(String cat) {
        for (int t = 0; t < tabCats.size(); t++)
            for (Cat c : tabCats.get(t))
                if (c.name.equals(cat)) { curTab = t; drawTabs(); showTab(t, cat); return; }
        Cat c = find(cat);
        Toast.makeText(this, c != null && c.pro ? getString(R.string.lr_pro_only, cat) : getString(R.string.lr_no_detail), Toast.LENGTH_LONG).show();
    }

    private View categoryCard(Cat c) {
        LinearLayout inner = card();
        cardOf.put(c.name, inner);
        LinearLayout head = new LinearLayout(this);
        TextView title = text(c.name, 18, 0, true);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        if (!c.state.isEmpty()) {
            int col = stateColor(c.state);
            head.addView(text(c.state.replace("[", "").replace("]", ""), 13, col != 0 ? col : Ui.muted(this), true));
        }
        inner.addView(head);
        String[] lines = read("p" + c.page + ".txt").split("\n");
        int from = lines.length > 0 && lines[0].contains("====") ? 1 : 0;
        boolean lastBlank = true;
        for (int k = from; k < lines.length; k++) {
            String line = lines[k].replaceAll("\\s+$", "");
            if (line.trim().isEmpty()) { lastBlank = true; continue; }
            String trimmed = line.replaceAll("^\\s+", "");
            int indent = line.length() - trimmed.length();
            Matcher sub = SUB.matcher(line), spec = SPEC.matcher(line), rw = ROW.matcher(line);
            if (trimmed.startsWith("※")) {
                if (mode == 2) {
                    TextView n = text("ⓘ " + trimmed.substring(1).trim(), 12.5f, Ui.muted(this), false);
                    n.setPadding(0, dp(3), 0, dp(3));
                    inner.addView(n);
                }
            } else if (sub.matches()) {
                TextView t = text(sub.group(1), 15, Ui.accent(this), true);
                t.setPadding(0, dp(14), 0, dp(4));
                inner.addView(t);
            } else if (indent == 1 && spec.matches()) {
                row(inner, spec.group(1), spec.group(2));
            } else if (indent == 1 && rw.matches()) {
                row(inner, rw.group(1).trim(), rw.group(2).trim());
            } else if (indent >= 6) {
                TextView t = text(colorize(labelize(trimmed)), 13.5f, Ui.muted(this), false);
                t.setPadding(dp(104), 0, 0, dp(3));
                t.setTextIsSelectable(true);
                inner.addView(t);
            } else {
                TextView t = text(colorize(labelize(trimmed)), 14, 0, false);
                t.setPadding(indent >= 2 ? dp(4) : 0, dp(lastBlank ? 6 : 3), 0, dp(3));
                t.setTextIsSelectable(true);
                inner.addView(t);
            }
            lastBlank = false;
        }
        if (c.name.equals("電池查證")) addChargeLimit(inner);
        if (c.name.equals("原始資料")) {
            Ui.button(inner, getString(R.string.lr_open_raw), v -> { mainY = scroll.getScrollY(); showRawList(); });
        }
        return inner;
    }

    // ---------- battery check: adjust health for the user's usual charge limit ----------
    private Integer detectChargeLimit() {
        Cat c = find("充電紀錄");
        if (c == null) return null;
        Matcher m = Pattern.compile("→ (\\d+)%").matcher(read("p" + c.page + ".txt"));
        int count = 0, max = 0;
        while (m.find()) { count++; max = Math.max(max, Integer.parseInt(m.group(1))); }
        return count >= 2 && max >= 75 && max <= 98 ? max : null;
    }

    private int chargeLimit() {
        int saved = prefs().getInt("chargeLimit", 0);
        if (saved > 0) return saved;
        Integer d = detectChargeLimit();
        return d == null ? 100 : d;
    }

    private String adjustedHealth(int base, int limit) {
        if (limit >= 100) return getString(R.string.lr_health_full, base);
        int hi = Math.min(100, base + (int) Math.round((100 - limit) * 0.3));
        return getString(R.string.lr_health_limited, base, hi, limit);
    }

    private void addChargeLimit(LinearLayout inner) {
        Cat c = find("電池查證");
        if (c == null) return;
        Matcher bm = Pattern.compile("實際健康度\\s+約 (\\d+)%").matcher(read("p" + c.page + ".txt"));
        if (!bm.find()) return;
        final int base = Integer.parseInt(bm.group(1));
        Integer detected = detectChargeLimit();
        TextView head = text(getString(R.string.lr_limit_title), 15, Ui.accent(this), true);
        head.setPadding(0, dp(14), 0, dp(4));
        inner.addView(head);
        inner.addView(text(getString(R.string.lr_limit_ask) + (detected != null ? getString(R.string.lr_limit_detected, detected) : ""), 13.5f, Ui.muted(this), false));
        final TextView result = text("", 15, 0, true);
        LinearLayout chipRow = new LinearLayout(this);
        chipRow.setPadding(0, dp(8), 0, dp(8));
        final List<TextView> chips = new ArrayList<>();
        final Runnable refresh = () -> {
            int cur = chargeLimit();
            for (TextView ch : chips) {
                boolean on = ((Integer) ch.getTag()) == cur;
                ch.setTextColor(on ? 0xFFFFFFFF : Ui.muted(this));
                ch.setBackground(Ui.round(on ? Ui.accent(this) : 0x22808080, 16, this));
            }
            result.setText(getString(R.string.lr_adjusted) + "  " + adjustedHealth(base, cur));
        };
        for (final int v : new int[]{80, 85, 90, 95, 100}) {
            TextView ch = text(v + "%", 14, 0, false);
            ch.setTag(v);
            ch.setGravity(android.view.Gravity.CENTER);
            ch.setPadding(dp(4), dp(8), dp(4), dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.rightMargin = dp(6);
            ch.setLayoutParams(lp);
            ch.setOnClickListener(x -> { prefs().edit().putInt("chargeLimit", v).apply(); refresh.run(); });
            chips.add(ch);
            chipRow.addView(ch);
        }
        inner.addView(chipRow);
        inner.addView(result);
        if (mode == 2) inner.addView(text(getString(R.string.lr_limit_note), 12.5f, Ui.muted(this), false));
        refresh.run();
    }

    // ---------- overview ----------
    private String pick(String cat, String label) {
        Cat c = find(cat);
        if (c == null) return null;
        for (String line : read("p" + c.page + ".txt").split("\n")) {
            String t = line.trim();
            if (t.startsWith(label) && line.startsWith(" " + label)) {
                String v = t.substring(label.length()).trim();
                if (!v.isEmpty()) return v;
            }
        }
        return null;
    }

    private static String before(String s, String sep) { int i = s.indexOf(sep); return i < 0 ? s : s.substring(0, i); }

    private void buildDashboard(LinearLayout page) {
        String[] head = read("head.txt").split("\n");
        LinearLayout top = card();
        top.addView(text(head.length > 0 ? head[0] : "", 22, 0, true));
        StringBuilder sub = new StringBuilder();
        for (int i = 1; i < head.length; i++) sub.append(i > 1 ? "  ·  " : "").append(head[i]);
        top.addView(text(sub, 13.5f, Ui.muted(this), false));
        String cpu = pick("處理器與螢幕", "處理器");
        if (cpu != null) { TextView v = text(cpu, 14, 0, false); v.setPadding(0, dp(8), 0, 0); top.addView(v); }
        page.addView(top);

        List<String[]> tiles = new ArrayList<>();      // title, value, category
        String v;
        if ((v = pick("電池", "健康度")) != null) tiles.add(new String[]{getString(R.string.lr_t_health), before(v, " ").trim(), "電池"});
        if ((v = pick("電池查證", "實際健康度")) != null) tiles.add(new String[]{getString(R.string.lr_t_real_health), before(v, "[").trim(), "電池查證"});
        if ((v = pick("電池", "充放電次數")) != null) tiles.add(new String[]{getString(R.string.lr_t_cycles), before(v, "[").trim(), "電池"});
        if ((v = pick("儲存空間", "剩餘空間")) != null) tiles.add(new String[]{getString(R.string.lr_t_storage), v, "儲存空間"});
        if ((v = pick("記憶體", "總量")) != null) tiles.add(new String[]{getString(R.string.lr_t_ram), before(v, "(").trim(), "記憶體"});
        if ((v = pick("溫度", "處理器")) != null) tiles.add(new String[]{getString(R.string.lr_t_cpu_temp), v, "溫度"});
        if ((v = pick("穩定性", "App 閃退")) != null) tiles.add(new String[]{getString(R.string.lr_t_crashes), before(v, "[").trim(), "穩定性"});
        LinearLayout rowLay = null;
        for (int k = 0; k < tiles.size(); k++) {
            final String[] t = tiles.get(k);
            if (k % 2 == 0) { rowLay = new LinearLayout(this); page.addView(rowLay); }
            LinearLayout inner = card();
            inner.addView(text(t[0], 13, Ui.muted(this), false));
            inner.addView(text(colorize(t[1]), 20, 0, true));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.bottomMargin = dp(12);
            if (k % 2 == 0) lp.rightMargin = dp(6); else lp.leftMargin = dp(6);
            inner.setLayoutParams(lp);
            inner.setOnClickListener(x -> jumpTo(t[2]));
            rowLay.addView(inner);
        }
        if (tiles.size() % 2 == 1 && rowLay != null) {
            View filler = new View(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1f);
            lp.leftMargin = dp(6);
            rowLay.addView(filler, lp);
        }

        List<String> warns = warnings();
        LinearLayout w = card();
        if (warns.isEmpty()) w.addView(text("✓ " + getString(R.string.lr_all_ok), 18, GREEN, true));
        else {
            w.addView(text("⚠ " + getString(R.string.lr_n_warns, warns.size()), 18, RED, true));
            for (String line : warns) {
                String t = line.replace("[注意]", "").trim();
                final String cat = t.split("\\s+")[0];
                TextView item = text("• " + cat + "：" + t.substring(cat.length()).trim(), 15, 0, false);
                item.setPadding(0, dp(10), 0, 0);
                item.setOnClickListener(x -> jumpTo(cat));
                w.addView(item);
            }
            TextView hint = text(getString(R.string.lr_tap_jump), 12, Ui.muted(this), false);
            hint.setPadding(0, dp(8), 0, 0);
            w.addView(hint);
        }
        page.addView(w);
        page.addView(text(getString(mode == 2 ? R.string.lr_now_pro : R.string.lr_now_general), 12.5f, Ui.muted(this), false));
    }

    private List<String> warnings() {
        List<String> r = new ArrayList<>();
        Cat c = find("總覽");
        if (c != null) for (String line : read("p" + c.page + ".txt").split("\n")) if (line.contains("[注意]")) r.add(line);
        return r;
    }

    // ---------- menu ----------
    @Override public boolean onCreateOptionsMenu(Menu menu) {
        if (screen == 0 && done && mode != 0) {
            menu.add(1, 1, 0, R.string.lr_mode_general).setCheckable(true).setChecked(mode != 2);
            menu.add(1, 2, 1, R.string.lr_mode_pro).setCheckable(true).setChecked(mode == 2);
            menu.setGroupCheckable(1, true, true);
            menu.add(0, 5, 2, R.string.lr_search);
            menu.add(0, 4, 3, R.string.lr_share);
        }
        return true;
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case 1: case 2: {
                int want = item.getItemId();
                if (want == mode) return true;
                String name = curTab < tabNames.size() ? tabNames.get(curTab) : null;
                mode = want;
                prefs().edit().putInt("mode", mode).apply();
                loadCats();
                curTab = Math.max(0, tabNames.indexOf(name));
                buildAll();
                return true;
            }
            case 4: shareSummary(); return true;
            case 5: askSearch(); return true;
            default: return super.onOptionsItemSelected(item);
        }
    }

    private void askSearch() {
        final EditText input = new EditText(this);
        input.setHint(R.string.lr_search_hint);
        input.setSingleLine();
        LinearLayout wrap = new LinearLayout(this);
        wrap.setPadding(dp(20), dp(8), dp(20), 0);
        wrap.addView(input, new LinearLayout.LayoutParams(-1, -2));
        new AlertDialog.Builder(this).setTitle(R.string.lr_search).setView(wrap)
                .setPositiveButton(R.string.lr_search, (d, w) -> doSearch(input.getText().toString().trim()))
                .setNegativeButton(android.R.string.cancel, null).show();
        input.requestFocus();
    }

    private void doSearch(String q) {
        if (q.isEmpty()) return;
        final List<String[]> hits = new ArrayList<>();
        outer:
        for (List<Cat> list : tabCats) for (Cat c : list) {
            for (String line : read("p" + c.page + ".txt").split("\n")) {
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("====") || (t.startsWith("※") && mode != 2)) continue;
                String l = labelize(t);
                if (l.toLowerCase(Locale.ROOT).contains(q.toLowerCase(Locale.ROOT))) {
                    hits.add(new String[]{c.name, l.replaceAll("\\s{2,}", "  ")});
                    if (hits.size() >= 80) break outer;
                }
            }
        }
        if (hits.isEmpty()) {
            new AlertDialog.Builder(this).setTitle(getString(R.string.lr_not_found, q))
                    .setMessage(mode != 2 ? R.string.lr_search_general : R.string.lr_search_other)
                    .setPositiveButton(android.R.string.ok, null).show();
            return;
        }
        String[] items = new String[hits.size()];
        for (int i = 0; i < items.length; i++) items[i] = "【" + hits.get(i)[0] + "】" + hits.get(i)[1];
        new AlertDialog.Builder(this).setTitle(getString(R.string.lr_found, q, hits.size()))
                .setItems(items, (d, k) -> jumpTo(hits.get(k)[0]))
                .setNegativeButton(R.string.lr_close, null).show();
    }

    private void shareSummary() {
        StringBuilder sb = new StringBuilder();
        String[] head = read("head.txt").split("\n");
        sb.append("【").append(getString(R.string.lr_share_head)).append("】").append(head.length > 0 ? head[0] : "").append('\n');
        for (int i = 1; i < head.length; i++) sb.append(head[i]).append("  ");
        sb.append("\n\n");
        String[][] items = {{"電池", "健康度", getString(R.string.lr_t_health)}, {"電池", "充放電次數", getString(R.string.lr_t_cycles)},
                {"儲存空間", "剩餘空間", getString(R.string.lr_t_storage)}, {"記憶體", "總量", getString(R.string.lr_t_ram)},
                {"溫度", "處理器", getString(R.string.lr_t_cpu_temp)}, {"穩定性", "App 閃退", getString(R.string.lr_t_crashes)}};
        for (String[] it : items) {
            String v = pick(it[0], it[1]);
            if (v != null) sb.append(it[2]).append("：").append(v.replace("[正常]", "").replace("[注意]", "(!)").trim()).append('\n');
        }
        List<String> warns = warnings();
        sb.append('\n');
        if (warns.isEmpty()) sb.append(getString(R.string.lr_all_ok)).append('\n');
        else {
            sb.append(getString(R.string.lr_n_warns, warns.size())).append('\n');
            for (String w : warns) sb.append("・").append(w.replace("[注意]", "").trim().replaceAll("\\s{2,}", "：")).append('\n');
        }
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, sb.toString());
        startActivity(Intent.createChooser(i, getString(R.string.lr_share)));
    }

    // ---------- raw data ----------
    private static final class Sec {
        final long start, end; final String kind, name, note; final boolean priv;
        Sec(long s, long e, String k, String n, boolean p, String note) { start = s; end = e; kind = k; name = n; priv = p; this.note = note; }
    }
    private String rawPath = "";
    private final List<Sec> secs = new ArrayList<>();
    private List<String> maskWords = new ArrayList<>();

    private void loadSections() {
        if (!secs.isEmpty()) return;
        maskWords = new ArrayList<>();
        for (String w : read("mask.txt").split("\n")) if (w.length() >= 3) maskWords.add(w);
        java.util.Collections.sort(maskWords, (a, b) -> b.length() - a.length());
        String[] lines = read("sections.txt").split("\n");
        if (lines.length == 0 || lines[0].isEmpty()) return;
        rawPath = lines[0].split("\t")[0];
        for (int k = 1; k < lines.length; k++) {
            String[] f = lines[k].split("\t", -1);
            if (f.length < 5) continue;
            try {
                long s = Long.parseLong(f[0]), e = Long.parseLong(f[1]);
                if (e > s) secs.add(new Sec(s, e, f[2], f[3], f[4].equals("1"), f.length > 5 ? f[5] : ""));
            } catch (NumberFormatException ignored) { }
        }
    }

    private void showRawList() {
        screen = 1;
        setTitle(R.string.lr_raw_title);
        tabScroll.setVisibility(View.GONE);
        invalidateOptionsMenu();
        loadSections();
        box.removeAllViews();
        box.addView(text(getString(R.string.lr_raw_warn, secs.size()), 14, RED, false));
        EditText search = new EditText(this);
        search.setHint(R.string.lr_raw_search);
        search.setSingleLine();
        box.addView(search);
        final List<TextView> views = new ArrayList<>();
        final List<String> keys = new ArrayList<>();
        for (final Sec sec : secs) {
            String note = !sec.note.isEmpty() ? sec.note : sec.kind.equals("D") ? getString(R.string.lr_service_state) : getString(R.string.lr_system_info);
            TextView t = text(sec.name + "\n  " + note + " · " + BugReportActivity.sizeText(sec.end - sec.start)
                    + (sec.priv ? "  (" + getString(R.string.lr_private) + ")" : ""), 14, sec.priv ? 0xFF9AA0A6 : 0, false);
            t.setPadding(dp(8), dp(10), dp(8), dp(10));
            if (!sec.priv) t.setOnClickListener(v -> showSection(sec));
            box.addView(t);
            views.add(t);
            keys.add((sec.name + " " + note).toLowerCase(Locale.ROOT));
        }
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                String q = s.toString().trim().toLowerCase(Locale.ROOT);
                for (int i = 0; i < views.size(); i++) views.get(i).setVisibility(q.isEmpty() || keys.get(i).contains(q) ? View.VISIBLE : View.GONE);
            }
        });
        scroll.post(() -> scroll.scrollTo(0, 0));
    }

    private String readChunk(long from, long len) {
        try (RandomAccessFile f = new RandomAccessFile(rawPath, "r")) {
            f.seek(from);
            byte[] buf = new byte[(int) len];
            int n = f.read(buf);
            return n <= 0 ? "" : new String(buf, 0, n, StandardCharsets.UTF_8);
        } catch (Exception e) {
            return getString(R.string.lr_raw_unreadable);
        }
    }

    private int sectionToken;

    private void showSection(final Sec sec) {
        screen = 2;
        sectionToken++;
        final int token = sectionToken;
        setTitle(sec.name);
        box.removeAllViews();
        final long chunk = 200L * 1024;
        final long[] pos = {sec.start};
        box.addView(text(sec.name + "\n" + (!sec.note.isEmpty() ? sec.note : getString(R.string.lr_system_info)) + "\n"
                + getString(R.string.lr_raw_info, BugReportActivity.sizeText(sec.end - sec.start)), 14, 0, false));
        final TextView body = text("", 11, 0, false);
        body.setTypeface(Typeface.MONOSPACE);
        body.setTextIsSelectable(true);
        box.addView(body);
        final Button more = Ui.button(box, getString(R.string.lr_load_more), null);
        more.setOnClickListener(v -> loadMore(sec, pos, chunk, body, more, token));
        loadMore(sec, pos, chunk, body, more, token);
        scroll.post(() -> scroll.scrollTo(0, 0));
    }

    private void loadMore(final Sec sec, final long[] pos, long chunk, final TextView body, final Button more, final int token) {
        final long len = Math.min(chunk, sec.end - pos[0]);
        if (len <= 0) { more.setVisibility(View.GONE); return; }
        more.setEnabled(false);
        more.setText(R.string.lr_loading);
        final long from = pos[0];
        new Thread(() -> {
            final CharSequence shown = LogGlossary.annotate(maskPrivate(readChunk(from, len), maskWords));
            runOnUiThread(() -> {
                if (screen != 2 || token != sectionToken || isDestroyed()) return;
                body.append(shown);
                pos[0] = from + len;
                more.setEnabled(true);
                more.setText(R.string.lr_load_more);
                if (pos[0] >= sec.end) more.setVisibility(View.GONE);
            });
        }, "raw-section").start();
    }

    // Common personal data is masked in raw text; this is a best effort, not a guarantee.
    private static final Pattern[] MASK = {
            Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}"),
            Pattern.compile("(?<![0-9A-Fa-f\\:])([0-9A-Fa-f]{2}[\\:\\-]){5}[0-9A-Fa-f]{2}(?![0-9A-Fa-f\\:])"),
            Pattern.compile("(?<![\\d.])89\\d{17,18}(?![\\d.])"),
            Pattern.compile("(?<![\\d.])\\d{15}(?![\\d.])"),
            Pattern.compile("(?<!\\d)(\\+?886|0)9\\d{2}[- ]?\\d{3}[- ]?\\d{3}(?!\\d)"),
            Pattern.compile("\\+\\d{10,14}(?!\\d)"),
            Pattern.compile("-?\\d{1,3}\\.\\d{4,}\\s*,\\s*-?\\d{1,3}\\.\\d{4,}"),
            Pattern.compile("((?:B?SSID|ssid|wifiNetworkKey|networkName|mSsid)[\\:=] ?)\"[^\"]*\""),
            Pattern.compile("(name=)[^,}\\]]*(, type=)")};
    private static final String[] MASK_TO = {"***@***", "XX:XX:XX:XX:XX:XX", "(SIM)", "(ID)", "(phone)", "(phone)", "(coords)", "$1\"***\"", "$1***$2"};

    static String maskPrivate(String text, List<String> words) {
        String t = text;
        for (String w : words) t = t.replace(w, "***");
        for (int i = 0; i < MASK.length; i++) t = MASK[i].matcher(t).replaceAll(MASK_TO[i]);
        return t;
    }

    @Override public void onBackPressed() {
        if (screen == 2) showRawList();
        else if (screen == 1) { tabScroll.setVisibility(View.VISIBLE); buildAll(); scroll.post(() -> scroll.scrollTo(0, mainY)); }
        else super.onBackPressed();
    }

    @Override protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
        // End this screen's process so the next analysis starts from a clean native state.
        if (isFinishing()) Process.killProcess(Process.myPid());
    }
}
