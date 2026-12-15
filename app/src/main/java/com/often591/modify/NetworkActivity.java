package com.often591.modify;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Typeface;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.ArrayList;
import java.util.List;

/**
 * Wi-Fi analysis: current connection, live signal, channel crowding with a suggested channel,
 * security check and the list of nearby networks. Nothing is sent anywhere or stored.
 */
public final class NetworkActivity extends Activity {
    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private static final int REQUEST_LOCATION = 41;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private TextView internet, connected, scanStatus, advice, securityText;
    private SignalChart chart;
    private ChannelGraph graph;
    private LinearLayout table, bandRow, root;
    private Button grant, devOptions;
    private final Button[] bands = new Button[3];
    private CheckBox dfs;
    private int band = WifiMath.BAND_5;
    private List<WifiMath.Net> nets = new ArrayList<>();
    private final List<Integer> live = new ArrayList<>();
    private long lastRequest, lastResult;
    private boolean listening;
    private final BroadcastReceiver results = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            lastResult = SystemClock.elapsedRealtime();
            load();
            updateStatus();
        }
    };
    private final Runnable tick = new Runnable() {
        @Override public void run() { tick(); handler.postDelayed(this, 1000); }
    };

    private LinearLayout card(String title) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.round(Ui.cardColor(this), 16, this));
        int p = Ui.dp(this, 14);
        c.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        root.addView(c, lp);
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(17);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        c.addView(t);
        return c;
    }

    private TextView body(LinearLayout parent, boolean muted) {
        TextView t = new TextView(this);
        t.setTextSize(muted ? 13 : 15);
        if (muted) t.setTextColor(Ui.muted(this));
        t.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 2));
        parent.addView(t);
        return t;
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle(R.string.net_title);
        root = Ui.page(this);
        Ui.text(root, getString(R.string.net_title), 24);
        Ui.text(root, getString(R.string.net_privacy), 14);
        internet = Ui.text(root, "", 15);
        internet.setTypeface(Typeface.DEFAULT_BOLD);

        LinearLayout c1 = card(getString(R.string.wf_connected_card));
        connected = body(c1, false);
        connected.setTextIsSelectable(true);
        chart = new SignalChart(this).scale(-100, -20, 20).window(120).emptyText(getString(R.string.wf_not_connected));
        c1.addView(chart, new LinearLayout.LayoutParams(-1, Ui.dp(this, 130)));
        body(c1, true).setText(R.string.wf_levels_note);

        LinearLayout c2 = card(getString(R.string.wf_channels_card));
        bandRow = new LinearLayout(this);
        c2.addView(bandRow);
        String[] names = {"2.4 GHz", "5 GHz", "6 GHz"};
        for (int i = 0; i < 3; i++) {
            final int n = i;
            bands[i] = Ui.button(bandRow, names[i], v -> { band = n; render(); });
            bands[i].setLayoutParams(weighted());
        }
        graph = new ChannelGraph(this);
        c2.addView(graph, new LinearLayout.LayoutParams(-1, Ui.dp(this, 240)));
        dfs = new CheckBox(this);
        dfs.setText(R.string.wf_include_dfs);
        dfs.setOnCheckedChangeListener((b, on) -> render());
        c2.addView(dfs);
        advice = body(c2, false);

        LinearLayout c3 = card(getString(R.string.wf_security_card));
        securityText = body(c3, false);

        LinearLayout c4 = card(getString(R.string.wf_networks_card));
        grant = Ui.button(c4, getString(R.string.wf_grant), v -> requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, REQUEST_LOCATION));
        Ui.button(c4, getString(R.string.net_refresh), v -> scan(true));
        Ui.button(c4, getString(R.string.wf_copy), v -> copyList());
        scanStatus = body(c4, true);
        devOptions = Ui.button(c4, getString(R.string.wf_open_dev_options), v -> developerOptions());
        devOptions.setVisibility(View.GONE);
        table = new LinearLayout(this);
        table.setOrientation(LinearLayout.VERTICAL);
        c4.addView(table);
    }

    private LinearLayout.LayoutParams weighted() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
        lp.setMargins(Ui.dp(this, 3), Ui.dp(this, 6), Ui.dp(this, 3), Ui.dp(this, 6));
        return lp;
    }

    @Override protected void onResume() {
        super.onResume();
        listen(true);
        scan(false);
        handler.post(tick);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(tick);
        listen(false);
        super.onPause();
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] granted) {
        super.onRequestPermissionsResult(code, permissions, granted);
        scan(false);
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void listen(boolean on) {
        if (on == listening) return;
        listening = on;
        if (!on) { unregisterReceiver(results); return; }
        IntentFilter f = new IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(results, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(results, f);
    }

    private void tick() {
        WifiNet.Conn k = WifiNet.conn(this);
        live.add(k.connected ? k.rssi : -127);
        if (live.size() > 600) live.remove(0);
        chart.set(live, -127);
        connected.setText(describe(k));
        refreshInternet();
        long since = SystemClock.elapsedRealtime() - lastRequest;
        boolean answered = lastResult >= lastRequest || since >= WifiScanner.LIVE_PATIENCE;
        boolean due = WifiScanner.unlimited(this) ? answered && since >= WifiScanner.LIVE_EVERY - 100 : since >= WifiScanner.LIMITED_EVERY - 100;
        if (due && WifiScanner.waitMs(this) == 0) scan(true); else updateStatus();
    }

    private void refreshInternet() {
        int label;
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            Network active = cm == null ? null : cm.getActiveNetwork();
            NetworkCapabilities caps = active == null ? null : cm.getNetworkCapabilities(active);
            NetworkPolicy.State s = cm == null ? NetworkPolicy.State.UNKNOWN
                    : active == null ? NetworkPolicy.State.NO_DEFAULT
                    : caps == null ? NetworkPolicy.State.UNKNOWN
                    : NetworkPolicy.classify(true, true, caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
                            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL));
            switch (s) {
                case NO_DEFAULT: label = R.string.net_no_default; break;
                case CAPTIVE_PORTAL: label = R.string.net_portal; break;
                case LOCAL_ONLY: label = R.string.net_local; break;
                case UNVALIDATED: label = R.string.net_unvalidated; break;
                case VALIDATED: label = R.string.net_validated; break;
                default: label = R.string.net_unknown;
            }
        } catch (RuntimeException unavailable) {
            label = R.string.net_unknown;
        }
        internet.setText(label);
    }

    private void developerOptions() {
        try {
            startActivity(new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
        } catch (RuntimeException e) {
            new AlertDialog.Builder(this).setTitle(R.string.wf_open_dev_options).setMessage(R.string.wf_dev_options_hidden)
                    .setPositiveButton(android.R.string.ok, null).show();
        }
    }

    private String level(int rssi) { return getResources().getStringArray(R.array.wf_levels)[SignalLevel.of(rssi)]; }

    private String security(WifiSecurity.Kind k) {
        switch (k) {
            case OPEN: return getString(R.string.wf_sec_open);
            case OWE: return getString(R.string.wf_sec_owe);
            case OWE_TRANSITION: return getString(R.string.wf_sec_owe_transition);
            case WEP: return "WEP";
            case WPA: return "WPA";
            case WPA2: return "WPA2";
            case WPA2_WPA3: return "WPA2/WPA3";
            case WPA3: return "WPA3";
            case ENTERPRISE: return getString(R.string.wf_sec_enterprise);
            default: return "?";
        }
    }

    private String issue(WifiSecurity.Issue i) {
        switch (i) {
            case OPEN: return getString(R.string.wf_issue_open);
            case WEP: return getString(R.string.wf_issue_wep);
            case LEGACY: return getString(R.string.wf_issue_legacy);
            case WPS: return getString(R.string.wf_issue_wps);
            case NO_WPA3: return getString(R.string.wf_issue_no_wpa3);
            case OWE_TRANSITION: return getString(R.string.wf_issue_owe_transition);
            default: return getString(R.string.wf_issue_twin);
        }
    }

    private String describe(WifiNet.Conn k) {
        if (!k.connected) return getString(R.string.wf_not_connected);
        WifiNet.Link l = WifiNet.link(this);
        StringBuilder b = new StringBuilder();
        b.append(k.hidden ? getString(R.string.wf_hidden_name) : k.ssid).append("  ").append(k.rssi).append(" dBm (")
                .append(level(k.rssi)).append(")\n");
        b.append(getString(R.string.wf_conn_link, k.link, k.tx < 0 ? "-" : String.valueOf(k.tx), k.rx < 0 ? "-" : String.valueOf(k.rx)));
        WifiMath.Net own = own(k.bssid);
        b.append('\n').append(getString(R.string.wf_conn_channel, k.freq, WifiMath.channel(k.freq), own == null ? "-" : String.valueOf(own.width)));
        int gen = WifiNet.generation(k.standard);
        if (gen == 0 && own != null && !own.standard.isEmpty() && !own.standard.equals("0")) gen = Integer.parseInt(own.standard);
        if (gen > 0) b.append("  Wi-Fi ").append(gen);
        if (own != null) b.append("  ").append(security(WifiSecurity.kind(own.caps)));
        if (l != null) {
            if (l.ip != null) b.append('\n').append(getString(R.string.wf_conn_ip, l.ip, l.prefix));
            b.append('\n').append(getString(R.string.wf_conn_gateway, l.gateway == null ? "-" : l.gateway));
            b.append('\n').append(getString(R.string.wf_conn_dns, l.dns));
            if (!l.ipv6.isEmpty()) b.append("\nIPv6: ").append(l.ipv6);
        }
        if (!k.bssid.isEmpty()) b.append('\n').append(getString(R.string.wf_conn_bssid, k.bssid));
        if (k.hidden) b.append('\n').append(getString(R.string.wf_need_location_for_name));
        return b.toString();
    }

    private WifiMath.Net own(String bssid) {
        if (bssid == null || bssid.isEmpty()) return null;
        for (WifiMath.Net n : nets) if (n.bssid.equalsIgnoreCase(bssid)) return n;
        return null;
    }

    private void scan(boolean force) {
        lastRequest = SystemClock.elapsedRealtime();
        WifiScanner.request(this, force);
        load();
        updateStatus();
    }

    private void updateStatus() {
        String s;
        boolean limited = false;
        boolean permitted = WifiScanner.permitted(this);
        grant.setVisibility(permitted ? View.GONE : View.VISIBLE);
        if (!permitted) s = getString(R.string.wf_scan_need_permission);
        else if (!WifiNet.wifi(this).isWifiEnabled()) s = getString(R.string.wf_scan_wifi_off);
        else if (!WifiScanner.locationOn(this)) s = getString(R.string.wf_scan_location_off);
        else {
            long age = WifiScanner.age(this);
            s = getString(R.string.wf_scan_found, nets.size()) + (age == Long.MAX_VALUE ? "" : getString(R.string.wf_scan_age, age / 1000));
            limited = !WifiScanner.unlimited(this);
            s += "\n" + getString(limited ? R.string.wf_scan_limited : R.string.wf_scan_live);
        }
        scanStatus.setText(s);
        devOptions.setVisibility(limited && Build.VERSION.SDK_INT >= 29 ? View.VISIBLE : View.GONE);
    }

    private void load() {
        nets = WifiScanner.results(this);
        render();
    }

    private void render() {
        if (table == null) return;
        for (int i = 0; i < 3; i++) bands[i].setAlpha(i == band ? 1f : 0.45f);
        String mine = WifiNet.conn(this).bssid;
        graph.set(nets, band, mine);
        renderAdvice(mine);
        renderSecurity(mine);
        renderTable(mine);
    }

    private void renderAdvice(String mine) {
        int inBand = 0;
        for (WifiMath.Net n : nets) if (WifiMath.band(n.freq) == band) inBand++;
        if (nets.isEmpty()) { advice.setText(R.string.wf_no_scan_data); return; }
        int width = WifiMath.suggestWidth(nets, band);
        List<WifiMath.Choice> r = WifiMath.rank(nets, band, width, dfs.isChecked(), mine);
        StringBuilder b = new StringBuilder(getString(R.string.wf_advice_head, inBand));
        b.append('\n').append(getString(R.string.wf_advice_width, width));
        for (int i = 0; i < Math.min(3, r.size()); i++) {
            WifiMath.Choice c = r.get(i);
            b.append('\n').append(i + 1).append(". ").append(getString(R.string.wf_advice_channel, c.channel))
                    .append(c.dfs ? getString(R.string.wf_dfs_tag) : "");
        }
        WifiMath.Net own = own(mine);
        if (own != null && WifiMath.band(own.freq) == band) {
            double here = WifiMath.interference(nets, own.low(), own.high(), mine);
            if (own.center2 > 0) here += WifiMath.interference(nets, own.low2(), own.high2(), mine);
            double best = r.isEmpty() ? here : r.get(0).score;
            b.append('\n').append(getString(here > best * 4 && here > 1000 ? R.string.wf_advice_move : R.string.wf_advice_stay));
        }
        b.append('\n').append(getString(R.string.wf_advice_note));
        advice.setText(b);
    }

    private void renderSecurity(String mine) {
        if (nets.isEmpty()) { securityText.setText(R.string.wf_no_scan_data); return; }
        StringBuilder b = new StringBuilder();
        WifiMath.Net own = own(mine);
        if (own != null) {
            List<WifiSecurity.Issue> is = WifiSecurity.issues(own.caps);
            b.append(getString(R.string.wf_sec_own, security(WifiSecurity.kind(own.caps))));
            if (is.isEmpty()) b.append('\n').append(getString(R.string.wf_sec_own_ok));
            for (WifiSecurity.Issue i : is) b.append("\n• ").append(issue(i));
            b.append("\n\n");
        }
        int open = 0, weak = 0, wps = 0;
        for (WifiMath.Net n : nets) {
            List<WifiSecurity.Issue> is = WifiSecurity.issues(n.caps);
            if (is.contains(WifiSecurity.Issue.OPEN) || is.contains(WifiSecurity.Issue.OWE_TRANSITION)) open++;
            if (is.contains(WifiSecurity.Issue.WEP) || is.contains(WifiSecurity.Issue.LEGACY)) weak++;
            if (is.contains(WifiSecurity.Issue.WPS)) wps++;
        }
        b.append(getString(R.string.wf_sec_nearby, nets.size(), open, weak, wps));
        for (String name : WifiSecurity.twins(nets).keySet()) b.append('\n').append(getString(R.string.wf_sec_twin, name));
        securityText.setText(b);
    }

    private int levelColor(int level) {
        return level <= 1 ? 0xFF2BB673 : level == 2 ? Ui.accent(this) : level == 3 ? 0xFFE0A030 : 0xFFE05252;
    }

    private void renderTable(String mine) {
        table.removeAllViews();
        for (final WifiMath.Net n : nets) {
            boolean own = mine != null && mine.equalsIgnoreCase(n.bssid);
            int worst = WifiSecurity.worst(WifiSecurity.issues(n.caps));
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8));
            LinearLayout top = new LinearLayout(this);
            TextView name = new TextView(this);
            name.setText((own ? "● " : "") + (n.hidden ? getString(R.string.wf_hidden_name) : n.ssid));
            name.setTextSize(15);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            top.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            TextView dbm = new TextView(this);
            dbm.setText(n.rssi + " dBm");
            dbm.setTextSize(15);
            dbm.setTypeface(Typeface.DEFAULT_BOLD);
            dbm.setTextColor(levelColor(SignalLevel.of(n.rssi)));
            top.addView(dbm);
            row.addView(top);
            String gen = n.standard.isEmpty() || n.standard.equals("0") ? "" : "  Wi-Fi " + n.standard;
            String sec = security(WifiSecurity.kind(n.caps)) + (worst >= 3 ? " ⚠" : worst == 2 ? " !" : "");
            TextView info = new TextView(this);
            info.setTextSize(12.5f);
            info.setTextColor(worst >= 3 ? 0xFFE05252 : worst == 2 ? 0xFFE0A030 : Ui.muted(this));
            info.setText(getString(R.string.wf_net_row, WifiMath.channel(n.freq), n.width, gen, sec, n.bssid));
            row.addView(info);
            row.setClickable(true);
            row.setOnClickListener(v -> detail(n));
            table.addView(row);
        }
    }

    private void detail(WifiMath.Net n) {
        StringBuilder b = new StringBuilder("BSSID: ").append(n.bssid);
        b.append('\n').append(getString(R.string.wf_conn_channel, n.freq, WifiMath.channel(n.freq), String.valueOf(n.width)));
        b.append('\n').append(n.rssi).append(" dBm (").append(level(n.rssi)).append(")");
        b.append('\n').append(getString(R.string.wf_sec_label, security(WifiSecurity.kind(n.caps))));
        for (WifiSecurity.Issue i : WifiSecurity.issues(n.caps)) b.append("\n• ").append(issue(i));
        if (WifiMath.band(n.freq) == WifiMath.BAND_5 && WifiMath.dfs(WifiMath.channel(n.freq))) b.append('\n').append(getString(R.string.wf_dfs_note));
        b.append("\n\n").append(n.caps);
        new AlertDialog.Builder(this).setTitle(n.hidden ? getString(R.string.wf_hidden_name) : n.ssid).setMessage(b)
                .setPositiveButton(android.R.string.ok, null).show();
    }

    private void copyList() {
        if (nets.isEmpty()) { Toast.makeText(this, R.string.wf_no_scan_data, Toast.LENGTH_SHORT).show(); return; }
        StringBuilder b = new StringBuilder("SSID\tBSSID\tdBm\tMHz\tchannel\twidth\tsecurity\n");
        for (WifiMath.Net n : nets)
            b.append(n.ssid.replace('\t', ' ')).append('\t').append(n.bssid).append('\t').append(n.rssi).append('\t').append(n.freq)
                    .append('\t').append(WifiMath.channel(n.freq)).append('\t').append(n.width).append('\t')
                    .append(WifiSecurity.kind(n.caps).name()).append('\n');
        ClipboardManager cm = getSystemService(ClipboardManager.class);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("wifi", b));
        Toast.makeText(this, getString(R.string.wf_copied, nets.size()), Toast.LENGTH_SHORT).show();
    }
}
