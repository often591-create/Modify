package com.often591.modify;

import android.app.Activity;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.text.TextUtils;
import java.util.ArrayList;
import java.util.List;

/** Passive, user-triggered diagnostics; no network traffic, identifiers or persistent data. */
public final class NetworkActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) { super.attachBaseContext(Appearance.wrap(base)); }

    private TextView summary, detail;
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setTitle(R.string.net_title);
        LinearLayout box = Ui.page(this);
        Ui.text(box, getString(R.string.net_title), 24);
        Ui.text(box, getString(R.string.net_privacy), 14);
        Ui.section(box, getString(R.string.net_status));
        summary = Ui.text(box, "", 20);
        summary.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        detail = Ui.text(box, "", 15);
        Ui.button(box, getString(R.string.net_refresh), v -> refresh());
    }
    @Override protected void onResume() {
        super.onResume();
        refresh();
    }
    private void refresh() {
        try {
            ConnectivityManager cm = getSystemService(ConnectivityManager.class);
            if (cm == null) { render(NetworkPolicy.State.UNKNOWN, null); return; }
            Network active = cm.getActiveNetwork();
            if (active == null) {
                render(cm.getActiveNetwork() == null ? NetworkPolicy.State.NO_DEFAULT : NetworkPolicy.State.UNKNOWN, null);
                return;
            }
            NetworkCapabilities caps = cm.getNetworkCapabilities(active);
            if (caps == null || !active.equals(cm.getActiveNetwork())) {
                render(NetworkPolicy.State.UNKNOWN, null); return;
            }
            render(NetworkPolicy.classify(true, true,
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET),
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED),
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)), caps);
        } catch (RuntimeException unavailable) {
            render(NetworkPolicy.State.UNKNOWN, null);
        }
    }
    private void render(NetworkPolicy.State state, NetworkCapabilities caps) {
        int label;
        switch (state) {
            case NO_DEFAULT: label = R.string.net_no_default; break;
            case CAPTIVE_PORTAL: label = R.string.net_portal; break;
            case LOCAL_ONLY: label = R.string.net_local; break;
            case UNVALIDATED: label = R.string.net_unvalidated; break;
            case VALIDATED: label = R.string.net_validated; break;
            default: label = R.string.net_unknown;
        }
        summary.setText(label);
        if (caps == null) { detail.setText(R.string.net_retry); return; }
        List<String> transports = new ArrayList<>();
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) transports.add("Wi-Fi");
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) transports.add(getString(R.string.net_cellular));
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) transports.add(getString(R.string.net_ethernet));
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) transports.add("VPN");
        if (caps.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH)) transports.add(getString(R.string.net_bluetooth));
        String transport = transports.isEmpty() ? getString(R.string.net_other) : TextUtils.join(" / ", transports);
        detail.setText(getString(R.string.net_transport, transport) + "\n" +
                getString(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
                        ? R.string.net_unmetered : R.string.net_metered) + "\n\n" + getString(R.string.net_explanation));
    }
}
