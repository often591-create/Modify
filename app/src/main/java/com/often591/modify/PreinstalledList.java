package com.often591.modify;

import android.content.Context;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Reference list of common preinstalled apps, shipped as an app asset so it can be
 * updated without code changes. It only informs the user: whether an app may be
 * disabled is still decided by {@link Guard} immediately before the change.
 */
final class PreinstalledList {
    static final String ASSET = "preinstalled/apps.json";
    static final class App {
        final String pkg, name, edition, level, purpose;
        App(String pkg, String name, String edition, String level, String purpose) {
            this.pkg = pkg; this.name = name; this.edition = edition; this.level = level; this.purpose = purpose;
        }
        boolean safe() { return "safe".equals(level); }
        String levelLabel() { return S.get(safe()?R.string.pre_device_safe:R.string.pre_device_caution); }
        String editionLabel() { return S.get("cn".equals(edition)?R.string.pre_1:"global".equals(edition)?R.string.pre_2:R.string.pre_device_both); }
    }
    static final class Brand {
        final String id, name; final List<String> match; final List<App> apps;
        Brand(String id, String name, List<String> match, List<App> apps) {
            this.id = id; this.name = name; this.match = match; this.apps = apps;
        }
    }
    final String updated, note; final List<Brand> brands;
    private PreinstalledList(String updated, String note, List<Brand> brands) {
        this.updated = updated; this.note = note; this.brands = brands;
    }

    // Only the immutable bundled reference is shared. Device and protection state stay live.
    private static PreinstalledList catalog;
    static synchronized PreinstalledList load(Context c) throws Exception {
        if(catalog!=null)return catalog;
        byte[] bytes;
        try (InputStream in = c.getAssets().open(ASSET)) { bytes = ApkManifest.bounded(in, 512 * 1024); }
        catalog=parse(new String(bytes, StandardCharsets.UTF_8));
        return catalog;
    }

    /** Strict parse: unknown levels or editions and invalid package names reject the whole list. */
    static PreinstalledList parse(String text) throws Exception {
        JSONObject root = new JSONObject(text);
        if (root.getInt("schema") != 1) throw new IllegalArgumentException("清单版本不受支持");
        JSONArray brandArray = root.getJSONArray("brands");
        List<Brand> brands = new ArrayList<>();
        for (int i = 0; i < brandArray.length() && i < 32; i++) {
            JSONObject b = brandArray.getJSONObject(i);
            List<String> match = new ArrayList<>();
            JSONArray m = b.getJSONArray("match");
            for (int j = 0; j < m.length() && j < 16; j++) match.add(m.getString(j).toLowerCase(Locale.ROOT));
            List<App> apps = new ArrayList<>();
            JSONArray a = b.getJSONArray("apps");
            for (int j = 0; j < a.length() && j < 500; j++) {
                JSONObject o = a.getJSONObject(j);
                String pkg = o.getString("package"), level = o.getString("level"), edition = o.getString("edition");
                if (!Guard.validPackage(pkg)) throw new IllegalArgumentException("清单包名无效：" + pkg);
                if (!"safe".equals(level) && !"caution".equals(level)) throw new IllegalArgumentException("清单级别无效：" + pkg);
                if (!"cn".equals(edition) && !"global".equals(edition) && !"both".equals(edition)) throw new IllegalArgumentException("清单版本标记无效：" + pkg);
                apps.add(new App(pkg, o.getString("name"), edition, level, o.getString("purpose")));
            }
            brands.add(new Brand(b.getString("id"), b.getString("name"), Collections.unmodifiableList(match), Collections.unmodifiableList(apps)));
        }
        return new PreinstalledList(root.optString("updated"), root.optString("note"), Collections.unmodifiableList(brands));
    }

    /** Brand whose match list contains this device's manufacturer or brand, or -1. */
    int detect(String manufacturer, String brand) {
        String a = manufacturer == null ? "" : manufacturer.toLowerCase(Locale.ROOT), b = brand == null ? "" : brand.toLowerCase(Locale.ROOT);
        for (int i = 0; i < brands.size(); i++) for (String m : brands.get(i).match) if (a.contains(m) || b.contains(m)) return i;
        return -1;
    }
}
