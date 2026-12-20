package com.often591.modify.wifi.ui;

import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.net.TrafficStats;
import android.os.Looper;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.often591.modify.R;
import com.often591.modify.wifi.core.Fmt;
import com.often591.modify.wifi.data.Prefs;
import com.often591.modify.wifi.net.NetInfo;
import com.often591.modify.wifi.service.MonitorService;

/** Five tabs: home (diagnosis, monitor), Wi-Fi, survey, mobile network, tools. */
public class MainActivity extends BaseActivity {
    public static final String EXTRA_TAB = "tab";
    /** A survey to measure again after changes: opens the survey tab prepared for it. */
    public static final String EXTRA_REMEASURE = "remeasure";
    static final int HOME = 0, WIFI = 1, SURVEY = 2, CELL = 3, TOOLS = 4;
    private static final int[] TITLES = {R.string.wd_tab_home, R.string.wd_tab_wifi, R.string.wd_tab_survey, R.string.wd_tab_cell, R.string.wd_tab_tools};
    private static final int[] ICONS = {R.drawable.wd_ic_tab_home, R.drawable.wd_ic_tab_wifi, R.drawable.wd_ic_tab_survey,
            R.drawable.wd_ic_tab_cell, R.drawable.wd_ic_tab_tools};

    private final Page[] pages = new Page[5];
    private final LinearLayout[] tabs = new LinearLayout[5];
    /** Tabs left out in simple mode. */
    private final boolean[] off = new boolean[5];
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SwipeHost host;
    private TextView title;
    /** Traffic of the whole phone right now, top right on every tab. */
    private TextView speed;
    private long speedAt, speedRx, speedTx;
    /** Live traffic history (Mbit/s), last two minutes, with session peak and average. */
    private static final int HISTORY = 120;
    private int visibleSamples=HISTORY;
    private final java.util.ArrayList<Float> downHistory = new java.util.ArrayList<>(), upHistory = new java.util.ArrayList<>();
    private double downPeak, upPeak;
    private long received,sent,elapsed;
    private TrafficPeriod mark;
    private final TrafficDistribution distribution=new TrafficDistribution();
    private void trafficReview(java.util.List<TrafficDistribution.Sample> data,int index){
        if(data.isEmpty()){Ui.message(this,getString(R.string.rate_title),getString(R.string.lab_empty));return;}
        int[] limits={1,5,10,25,50,100,500};
        String[] labels=new String[limits.length];
        for(int i=0;i<limits.length;i++)labels[i]=limits[i]+" Mbit/s";
        double threshold=limits[index]*125000d;
        StringBuilder text=new StringBuilder(getString(R.string.rate_note));
        java.text.SimpleDateFormat clock=new java.text.SimpleDateFormat("HH:mm:ss",java.util.Locale.ROOT);
        for(boolean rx:new boolean[]{true,false}){
            TrafficDistribution.Stats stats=new TrafficDistribution.Stats(data,rx,threshold);
            text.append("\n\n").append(rx?"↓":"↑").append("  n = ").append(data.size())
                .append("  ·  ").append(getString(R.string.lab_average)).append("  ").append(Fmt.networkRate(stats.mean))
                .append("\nP50  ").append(Fmt.networkRate(stats.median)).append(" · P95  ").append(Fmt.networkRate(stats.p95))
                .append("\n").append(getString(R.string.rate_stats,stats.millis/1000d,stats.idle/1000d,stats.over/1000d))
                .append("\n").append(getString(R.string.rate_high));
            java.util.List<TrafficDistribution.Sample> ordered=new java.util.ArrayList<>(data);
            ordered.sort((a,b)->Double.compare(b.rate(rx),a.rate(rx)));
            for(int i=0;i<Math.min(5,ordered.size());i++){
                TrafficDistribution.Sample sample=ordered.get(i);
                text.append("\n").append(clock.format(new java.util.Date(sample.at))).append("  ")
                    .append(Fmt.networkRate(sample.rate(rx))).append("  ·  ").append(sample.duration).append(" ms");
            }
        }
        new android.app.AlertDialog.Builder(this).setTitle(getString(R.string.rate_title)+" ≥ "+labels[index])
            .setMessage(text).setPositiveButton(android.R.string.ok,null)
            .setNeutralButton(R.string.lab_limit,(d,w)->new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.lab_limit).setSingleChoiceItems(labels,index,(p,i)->{p.dismiss();trafficReview(data,i);}).show()).show();
    }
    private String segment(String label,TrafficPeriod p){
        if(p==null||p.millis<=0)return label+" · —";
        return getString(R.string.plan_segment,label,p.millis/1000,Fmt.networkRate(p.down()),Fmt.networkRate(p.up()));
    }
    private String signedRate(double rate){return (rate<0?"−":rate>0?"+":"")+Fmt.networkRate(Math.abs(rate));}
    private void compareTraffic(){
        String[] labels=getResources().getStringArray(R.array.plan_periods);
        TrafficPeriod current=new TrafficPeriod(elapsed,received,sent),after=current.after(mark);
        String text=getString(R.string.plan_note)+"\n\n"+segment(labels[2],current);
        if(mark!=null){
            text+="\n\n"+segment(labels[0],mark)+"\n"+segment(labels[1],after);
            if(after!=null)text+="\n"+getString(R.string.plan_difference,
                    signedRate(after.down()-mark.down()),signedRate(after.up()-mark.up()));
        }
        android.app.AlertDialog.Builder b=new android.app.AlertDialog.Builder(this).setTitle(R.string.plan_compare)
            .setMessage(text).setNegativeButton(android.R.string.cancel,null);
        if(current.millis>0)b.setPositiveButton(R.string.power_mark,(d,w)->{
            mark=current;compareTraffic();
        });
        if(mark!=null)b.setNeutralButton(R.string.power_mark_clear,(d,w)->mark=null);
        b.show();
    }
    private boolean frozen;
    private com.often591.modify.wifi.ui.view.LineChart downChart, upChart;
    private TextView speedStats;
    private int current = -1;
    private boolean visible;
    private android.net.wifi.WifiManager.WifiLock latencyLock;
    /** Android 13+: back goes to the home tab first (registered only while another tab is shown). */
    private Object backToHome;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!visible) return;
            speed();
            if (current >= 0) pages[current].tick();
            ui.postDelayed(this, 1000);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = frame;
        title = Ui.text(this, "", 22, R.color.wd_text);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 16), Ui.dp(this, 4));
        Ui.heading(title);
        speed = Ui.text(this, "", 12, R.color.wd_text2);
        speed.setGravity(Gravity.END);
        speed.setMinWidth((int)Math.ceil(speed.getPaint().measureText("↓ 999.9 Mbit/s")) + Ui.dp(this,16));
        speed.setFontFeatureSettings("tnum");
        speed.setPadding(0, Ui.dp(this, 8), Ui.dp(this, 16), 0);
        LinearLayout head = Ui.row(this);
        head.setBaselineAligned(false);
        head.addView(title, Ui.weight());
        com.often591.modify.ToolFinder.attach(this,head);
        head.addView(speed);
        root.addView(head);
        downChart = new com.often591.modify.wifi.ui.view.LineChart(this).window(HISTORY).emptyText("↓ " + getString(R.string.wd_speed_unit));
        upChart = new com.often591.modify.wifi.ui.view.LineChart(this).window(HISTORY).emptyText("↑ " + getString(R.string.wd_speed_unit));
        LinearLayout charts = new LinearLayout(this);
        charts.setOrientation(LinearLayout.VERTICAL);
        charts.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        charts.addView(downChart, new LinearLayout.LayoutParams(-1, Ui.dp(this, 80)));
        charts.addView(upChart, new LinearLayout.LayoutParams(-1, Ui.dp(this, 80)));
        speedStats = Ui.text(this, "", 11, R.color.wd_text2);
        speedStats.setFontFeatureSettings("tnum");
        charts.addView(speedStats);
        speed.setOnClickListener(v->speedOptions(charts));
        speed.setContentDescription(getString(R.string.net_controls));
        speedStats.setOnClickListener(v->speedOptions(charts));
        speedStats.setText(R.string.net_controls);
        visibleSamples=getSharedPreferences("traffic",0).getInt("samples",HISTORY);
        downChart.window(visibleSamples);upChart.window(visibleSamples);
        if(getSharedPreferences("traffic",0).getBoolean("compact",false))charts.setVisibility(View.GONE);
        root.addView(charts);
        host = new SwipeHost(this, new SwipeHost.Pager() {
            @Override public View neighbour(int step) {
                int n = next(step);
                return n < 0 ? null : pages[n].view();
            }

            @Override public void move(int step) {
                int n = next(step);
                if (n >= 0) show(n);
            }
        });
        root.addView(host, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout bar = Ui.row(this);
        bar.setBaselineAligned(false);
        bar.setBackgroundColor(getColor(R.color.wd_surface));
        for (int i = 0; i < 5; i++) {
            final int n = i;
            LinearLayout t = Ui.column(this);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
            ImageView icon = new ImageView(this);
            icon.setImageResource(ICONS[i]);
            int pad = Ui.dp(this, 4);
            icon.setPadding(pad * 3, pad, pad * 3, pad);
            t.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 56), Ui.dp(this, 30)));
            TextView label = new TextView(this);
            label.setText(TITLES[i]);
            label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            label.setGravity(Gravity.CENTER);
            t.addView(label);
            t.setContentDescription(getString(TITLES[i]));
            t.setClickable(true);
            t.setFocusable(true);
            t.setOnClickListener(v -> show(n));
            tabs[i] = t;
            bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        }
        root.addView(bar);
        setContentView(root);
        pages[HOME] = new HomePage(this);
        pages[WIFI] = new WifiPage(this);
        pages[SURVEY] = new SurveyPage(this);
        pages[CELL] = new CellPage(this);
        pages[TOOLS] = new ToolsPage(this);
        if (b != null) ((SurveyPage) pages[SURVEY]).restoreState(b.getBundle("survey.form"));
        off[SURVEY] = !Prefs.pro(this);
        for (int i = 0; i < tabs.length; i++) tabs[i].setVisibility(off[i] ? View.GONE : View.VISIBLE);
        chooseMode();
        show(getIntent().getIntExtra(EXTRA_TAB, b == null ? HOME : b.getInt("tab", HOME)));
        if (b == null) remeasure(getIntent());
        // The monitor survives reboots via BootReceiver; this restarts it if the system stopped it.
        if (Prefs.monitorOn(this) && !MonitorService.running) {
            try {
                MonitorService.start(this);
            } catch (RuntimeException ignored) {
            }
        }
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.hasExtra(EXTRA_TAB)) show(i.getIntExtra(EXTRA_TAB, HOME));
        remeasure(i);
    }

    private void remeasure(Intent i) {
        long id = i.getLongExtra(EXTRA_REMEASURE, 0);
        if (id <= 0) return;
        i.removeExtra(EXTRA_REMEASURE);
        new Thread(() -> {
            com.often591.modify.wifi.data.Store.Session s = com.often591.modify.wifi.data.Store.session(this, id);
            runOnUiThread(() -> {
                if (s == null || off[SURVEY]) return;
                show(SURVEY);
                ((SurveyPage) pages[SURVEY]).remeasure(s);
            });
        }).start();
    }

    @Override protected void onSaveInstanceState(Bundle b) {
        super.onSaveInstanceState(b);
        b.putInt("tab", current);
        b.putBundle("survey.form", ((SurveyPage) pages[SURVEY]).saveState());
    }

    @Override protected void onDocumentResult(String operation, Bundle args, android.net.Uri uri) {
        if ("survey.plan".equals(operation)) {
            show(SURVEY);
            ((SurveyPage) pages[SURVEY]).planPicked(uri);
        } else super.onDocumentResult(operation, args, uri);
    }

    @Override protected void onPermissionsComplete(String operation, Bundle args) {
        if (operation.startsWith("home.")) {
            pages[HOME].view();
            ((HomePage) pages[HOME]).permissionsComplete(operation);
        } else if ("wifi.scan".equals(operation)) {
            pages[WIFI].view();
            ((WifiPage) pages[WIFI]).permissionsComplete();
        } else if (operation.startsWith("cell.")) {
            pages[CELL].view();
            ((CellPage) pages[CELL]).permissionsComplete(operation, args);
        } else if ("survey.record".equals(operation)) {
            pages[SURVEY].view();
            ((SurveyPage) pages[SURVEY]).permissionsComplete(args);
        } else if ("tools.observe".equals(operation)) {
            pages[TOOLS].view();
            ((ToolsPage) pages[TOOLS]).permissionsComplete();
        } else super.onPermissionsComplete(operation, args);
    }

    /** The visible tab {@code step} places away from the current one, or -1. */
    private int next(int step) {
        int n = current + step;
        while (n >= 0 && n < pages.length && off[n]) n += step;
        return n < 0 || n >= pages.length ? -1 : n;
    }

    /** First start: ask who will use the app. Skipped under instrumentation so tests see the screens. */
    private void chooseMode() {
        // Modify already has its own standard/professional switch; here everything is always on.
        if (true) return;
        try {
            Class.forName("androidx.test.platform.app.InstrumentationRegistry");
            return;
        } catch (ClassNotFoundException ignored) {
        }
        new android.app.AlertDialog.Builder(this).setTitle(R.string.wd_mode_title).setMessage(R.string.wd_mode_message)
                .setPositiveButton(R.string.wd_mode_simple, (d, w) -> setMode(false))
                .setNegativeButton(R.string.wd_mode_pro, (d, w) -> setMode(true))
                .setCancelable(false).show();
    }

    void setMode(boolean pro) {
        Prefs.put(this, "pro", pro);
        recreate();
    }

    void show(int n) {
        if (n < 0 || n >= pages.length || off[n]) n = HOME;
        if (current == n) return;
        if (current >= 0) pages[current].hidden();
        int dir = current < 0 ? 0 : n > current ? 1 : -1;
        int previous=current;
        current = n;
        host.show(pages[n].view(), dir);
        title.setText(TITLES[n]);
        for (int i = 0; i < tabs.length; i++) {
            if(previous>=0&&i!=n&&i!=previous)continue;
            int color = Ui.color(this,i == n ? R.color.wd_accent : R.color.wd_text2);
            ImageView icon = (ImageView) tabs[i].getChildAt(0);
            icon.setColorFilter(color);
            if (i == n) {
                android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
                pill.setColor(Ui.color(this,R.color.wd_accent) & 0x00ffffff | 0x2e000000);
                pill.setCornerRadius(Ui.dp(this, 14));
                icon.setBackground(pill);
            } else {
                icon.setBackground(null);
            }
            ((TextView) tabs[i].getChildAt(1)).setTextColor(color);
            tabs[i].setSelected(i == n);
        }
        if(visible){pages[n].shown();pages[n].tick();}
        backHandling(n != HOME);
    }

    private void backHandling(boolean intercept) {
        if (android.os.Build.VERSION.SDK_INT < 33) return;
        android.window.OnBackInvokedDispatcher d = getOnBackInvokedDispatcher();
        if (intercept && backToHome == null) {
            android.window.OnBackInvokedCallback cb = () -> show(HOME);
            d.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
            backToHome = cb;
        } else if (!intercept && backToHome != null) {
            d.unregisterOnBackInvokedCallback((android.window.OnBackInvokedCallback) backToHome);
            backToHome = null;
        }
    }

    /** Counts what the phone already transfers; sends nothing of its own. */
    private void speedOptions(LinearLayout charts){
        boolean compact=charts.getVisibility()!=View.VISIBLE;
        String[] actions={getString(frozen?R.string.mon_resume:R.string.mon_pause),
                getString(compact?R.string.net_expand:R.string.net_collapse),getString(R.string.net_reset),
                getString(R.string.sample_window,visibleSamples),getString(R.string.plan_compare),getString(R.string.rate_title)};
        String summary=getString(R.string.net_totals,elapsed/1000,android.text.format.Formatter.formatFileSize(this,received),
                android.text.format.Formatter.formatFileSize(this,sent));
        new android.app.AlertDialog.Builder(this).setTitle(summary).setItems(actions,(d,i)->{
            if(i==0){
                frozen=!frozen;speedAt=0;
                if(frozen)speed.setText(R.string.net_paused);else speed();
            }else if(i==1){
                charts.setVisibility(compact?View.VISIBLE:View.GONE);
                if(compact && elapsed>0) drawRates();
                getSharedPreferences("traffic",0).edit().putBoolean("compact",!compact).apply();
            }else if(i==5){
                trafficReview(distribution.recent(visibleSamples),2);
            }else if(i==4){
                compareTraffic();
            }else if(i==3){
                new android.app.AlertDialog.Builder(this).setTitle(actions[3])
                    .setItems(new String[]{"15","30","60","120"},(dialog,index)->{
                        visibleSamples=15<<index;
                        getSharedPreferences("traffic",0).edit().putInt("samples",visibleSamples).apply();
                        fit(downChart,downHistory);fit(upChart,upHistory);
                    }).show();
            }else{
                received=sent=elapsed=speedAt=0;
                mark=null;
                downPeak=upPeak=0;
                downHistory.clear();upHistory.clear();
                distribution.readings.clear();
                fit(downChart,downHistory);fit(upChart,upHistory);
                speedStats.setText(R.string.net_controls);speed();
            }
        }).setNegativeButton(android.R.string.cancel,null).show();
    }
    private void speed() {
        if(frozen)return;
        long now = SystemClock.elapsedRealtime();
        long rx = TrafficStats.getTotalRxBytes(), tx = TrafficStats.getTotalTxBytes();
        if (rx == TrafficStats.UNSUPPORTED || tx == TrafficStats.UNSUPPORTED) {
            speedAt=0;speed.setText(R.string.net_controls);return;
        }
        if(rx<speedRx||tx<speedTx||now-speedAt>30000)speedAt=0;
        // The first reading, and one right after another, only set the starting point.
        if (speedAt != 0 && now - speedAt < 500) return;
        double seconds = (now - speedAt) / 1000.0;
        String down = speedAt == 0 ? "-" : Fmt.networkRate(Math.max(0, rx - speedRx) / seconds);
        String up = speedAt == 0 ? "-" : Fmt.networkRate(Math.max(0, tx - speedTx) / seconds);
        String rate = "↓ " + down + "\n↑ " + up;
        if (!rate.contentEquals(speed.getText())) speed.setText(rate);
        if (speedAt != 0){
            received+=rx-speedRx;sent+=tx-speedTx;elapsed+=now-speedAt;
            distribution.add(new TrafficDistribution.Sample(System.currentTimeMillis(),now-speedAt,rx-speedRx,tx-speedTx));
            record((rx-speedRx)/seconds,(tx-speedTx)/seconds);
        }
        speedAt = now;
        speedRx = rx;
        speedTx = tx;
    }

    private void record(double downBytes, double upBytes) {
        double d = downBytes * 8 / 1e6, u = upBytes * 8 / 1e6;
        downPeak = Math.max(downPeak, d); upPeak = Math.max(upPeak, u);
        downHistory.add((float) d); upHistory.add((float) u);
        while (downHistory.size() > HISTORY) { downHistory.remove(0); upHistory.remove(0); }
        if (speedStats.isShown()) drawRates();
    }

    private void drawRates() {
        fit(downChart, downHistory);
        fit(upChart, upHistory);
        String stats=getString(R.string.wd_speed_stats, Fmt.mbps(downPeak * 1e6), Fmt.networkRate(received*1000.0/elapsed),
                Fmt.mbps(upPeak * 1e6), Fmt.networkRate(sent*1000.0/elapsed));
        if (!stats.contentEquals(speedStats.getText())) speedStats.setText(stats);
    }

    /** Scale the vertical axis to the visible maximum in whole Mbit/s so labels stay readable. */
    private void fit(com.often591.modify.wifi.ui.view.LineChart chart, java.util.List<Float> values) {
        chart.window(visibleSamples);
        values=values.subList(Math.max(0,values.size()-visibleSamples),values.size());
        float max = 0;
        for (float v : values) max = Math.max(max, v);
        int top = Math.max(4, (int) Math.ceil(max / 4) * 4);
        chart.scale(0, top, top / 2f);
        chart.set(values, -1f);
    }

    int current() { return current; }

    /** For tests. */
    Page page(int n) { return pages[n]; }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        speedAt = 0;
        lowLatency(true);
        if (current >= 0) pages[current].shown();
        ui.removeCallbacks(tick);
        speed();
        ui.postDelayed(tick,1000);
    }

    @Override protected void onPause() {
        visible = false;
        ui.removeCallbacks(tick);
        lowLatency(false);
        if (current >= 0) pages[current].hidden();
        super.onPause();
    }

    /** Android 12 and older: back goes to the home tab first (13+ uses the callback registered in show()). */
    @Override public boolean onKeyDown(int code, android.view.KeyEvent e) {
        if (code == android.view.KeyEvent.KEYCODE_BACK && current != HOME && android.os.Build.VERSION.SDK_INT < 33) {
            show(HOME);
            return true;
        }
        return super.onKeyDown(code, e);
    }

    /** Low-latency Wi-Fi mode is only honoured while the app is in front with the screen on. */
    @SuppressWarnings("deprecation")
    void lowLatency(boolean front) {
        if (!front || !Prefs.lowLatency(this)) {
            if (latencyLock != null && latencyLock.isHeld()) latencyLock.release();
            return;
        }
        if (latencyLock == null) {
            int mode = android.os.Build.VERSION.SDK_INT >= 29 ? android.net.wifi.WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    : android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF;
            latencyLock = NetInfo.wifi(this).createWifiLock(mode, "wifianalyzer:latency");
            latencyLock.setReferenceCounted(false);
        }
        if (!latencyLock.isHeld()) latencyLock.acquire();
    }

    @Override protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (latencyLock != null && latencyLock.isHeld()) latencyLock.release();
        super.onDestroy();
    }
    public void measurePage(com.often591.modify.PageStats p){
        if(downHistory.isEmpty())return;
        int start=Math.max(0,downHistory.size()-visibleSamples);
        java.util.List<Float> down=downHistory.subList(start,downHistory.size()),up=upHistory.subList(start,upHistory.size());
        p.distribution("↓",down," Mbit/s");p.distribution("↑",up," Mbit/s");
        double d=0,u=0;for(float f:down)d+=f;for(float f:up)u+=f;
        if(d+u>0)p.add(R.string.field_ratio,100*u/(d+u),"%");
    }
}
