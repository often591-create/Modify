package com.often591.modify;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns raw system dumps into a few plain sentences. Returns null when the format is not recognised. */
final class MonitorSummary {
    private MonitorSummary() { }

    static String of(MonitorLoop.Topic topic, String raw) {
        if (raw == null || raw.isEmpty()) return null;
        try {
            switch (topic) {
                case FREQUENCY: return frequency(raw);
                case THERMAL: return thermal(raw);
                case PROCESSES: return processes(raw);
                case TOP: return top(raw);
                case LOGS: return logs(raw);
                case POWER: return power(raw);
                default: return null;
            }
        } catch (RuntimeException e) { return null; }
    }

    private static String frequency(String raw) {
        StringBuilder out = new StringBuilder();
        for (String line : raw.split("\n")) {
            Matcher m = Pattern.compile("^(policy\\d+): (\\d+) kHz").matcher(line.trim());
            if (!m.find()) continue;
            double khz = Double.parseDouble(m.group(2));
            String value = khz >= 1000000 ? String.format(Locale.ROOT, "%.2f GHz", khz / 1000000d)
                    : String.format(Locale.ROOT, "%.0f MHz", khz / 1000d);
            out.append(S.get(R.string.mons_cpu_group, m.group(1).replace("policy", ""), value)).append('\n');
        }
        return out.length() == 0 ? null : out.toString().trim();
    }

    private static String thermal(String raw) {
        StringBuilder out = new StringBuilder();
        Matcher status = Pattern.compile("Thermal Status: (\\d)").matcher(raw);
        if (status.find()) {
            int s = Integer.parseInt(status.group(1));
            int[] ids = {R.string.mons_ts0, R.string.mons_ts1, R.string.mons_ts2, R.string.mons_ts3,
                    R.string.mons_ts4, R.string.mons_ts5, R.string.mons_ts6};
            if (s >= 0 && s < ids.length) out.append(S.get(R.string.mons_therm_status, S.get(ids[s]))).append('\n');
        }
        int from = raw.indexOf("Current temperatures from HAL");
        String zone = from >= 0 ? raw.substring(from) : raw;
        Matcher m = Pattern.compile("Temperature\\{mValue=(-?[0-9.]+), mType=(\\d+), mName=([^,]*), mStatus=(\\d+)\\}").matcher(zone);
        double[] best = new double[16];
        java.util.Arrays.fill(best, Double.NaN);
        int seen = 0;
        while (m.find() && seen++ < 400) {
            int type = Integer.parseInt(m.group(2));
            if (type < 0 || type >= best.length) type = 15;
            double v = Double.parseDouble(m.group(1));
            if (v > -100 && v < 200 && (Double.isNaN(best[type]) || v > best[type])) best[type] = v;
        }
        for (int type = 0; type < best.length; type++) {
            if (Double.isNaN(best[type])) continue;
            int id = type == 0 ? R.string.mons_ty0 : type == 1 ? R.string.mons_ty1 : type == 2 ? R.string.mons_ty2
                    : type == 3 ? R.string.mons_ty3 : type == 4 ? R.string.mons_ty4 : type == 5 ? R.string.mons_ty5
                    : type == 9 ? R.string.mons_ty9 : type == 11 ? R.string.mons_ty11 : type == 12 ? R.string.mons_ty12
                    : type == 13 ? R.string.mons_ty13 : R.string.mons_tyx;
            out.append(S.get(id)).append("：").append(String.format(Locale.ROOT, "%.1f℃", best[type])).append('\n');
        }
        return out.length() == 0 ? null : out.toString().trim();
    }

    private static String shortName(String name) {
        int slash = name.lastIndexOf('/');
        String n = slash >= 0 ? name.substring(slash + 1) : name;
        return n.length() > 38 ? n.substring(0, 37) + "…" : n;
    }

    private static String processes(String raw) {
        ArrayList<String[]> rows = new ArrayList<>();
        int total = 0;
        for (String line : raw.split("\n")) {
            String[] f = line.trim().split("\\s+");
            if (f.length < 9 || !f[1].matches("\\d+") || !f[4].matches("\\d+")) continue;
            total++;
            rows.add(new String[]{f[f.length - 1], f[4]});
        }
        if (total == 0) return null;
        Collections.sort(rows, new Comparator<String[]>() {
            @Override public int compare(String[] a, String[] b) { return Long.compare(Long.parseLong(b[1]), Long.parseLong(a[1])); }
        });
        StringBuilder out = new StringBuilder(S.get(R.string.mons_procs_total, total));
        for (int i = 0; i < Math.min(6, rows.size()); i++)
            out.append('\n').append(shortName(rows.get(i)[0])).append("  ")
                    .append(String.format(Locale.ROOT, "%.0f MB", Long.parseLong(rows.get(i)[1]) / 1024d));
        return out.toString();
    }

    private static String top(String raw) {
        Matcher tasks = Pattern.compile("Tasks:\\s*(\\d+) total,\\s*(\\d+) running").matcher(raw);
        Matcher mem = Pattern.compile("Mem:\\s*(\\d+)M total,\\s*(\\d+)M used").matcher(raw);
        Matcher cpu = Pattern.compile("(\\d+)%cpu.*?(\\d+)%idle").matcher(raw.replace("\n", " "));
        if (!tasks.find() || !mem.find() || !cpu.find()) return null;
        int total = Integer.parseInt(cpu.group(1)), idle = Integer.parseInt(cpu.group(2));
        int busy = total <= 0 ? 0 : Math.max(0, Math.min(100, (int) Math.round(100d * (total - idle) / total)));
        StringBuilder out = new StringBuilder(S.get(R.string.mons_top_head, tasks.group(1), tasks.group(2), busy,
                String.format(Locale.ROOT, "%.1f GB", Integer.parseInt(mem.group(2)) / 1024d),
                String.format(Locale.ROOT, "%.1f GB", Integer.parseInt(mem.group(1)) / 1024d)));
        ArrayList<String[]> rows = new ArrayList<>();
        int cpuColumn = -1;
        for (String line : raw.split("\n")) {
            String[] f = line.trim().split("\\s+");
            if (f.length > 8 && f[0].equals("PID")) {
                for (int i = 0; i < f.length; i++) {
                    if (f[i].equals("[%CPU]") || f[i].equals("%CPU")) cpuColumn = i;
                    else if (f[i].endsWith("[%CPU]")) cpuColumn = i + 1;   // toybox prints "S[%CPU]" as one word
                }
                continue;
            }
            if (cpuColumn < 0 || f.length <= cpuColumn || !f[0].matches("\\d+")) continue;
            try { rows.add(new String[]{f[f.length - 1], f[cpuColumn]}); Double.parseDouble(f[cpuColumn]); }
            catch (NumberFormatException e) { rows.remove(rows.size() - 1); }
        }
        Collections.sort(rows, new Comparator<String[]>() {
            @Override public int compare(String[] a, String[] b) { return Double.compare(Double.parseDouble(b[1]), Double.parseDouble(a[1])); }
        });
        if (!rows.isEmpty()) out.append('\n').append(S.get(R.string.mons_top_hdr));
        for (int i = 0; i < Math.min(6, rows.size()); i++)
            out.append('\n').append(shortName(rows.get(i)[0])).append("  ").append(rows.get(i)[1]).append('%');
        return out.toString();
    }

    private static String logs(String raw) {
        int errors = 0, warnings = 0;
        ArrayList<String> recent = new ArrayList<>();
        for (String line : raw.split("\n")) {
            String[] f = line.trim().split("\\s+", 6);
            if (f.length < 6 || !f[4].matches("[VDIWEF]")) continue;
            if (f[4].equals("E") || f[4].equals("F")) errors++;
            else if (f[4].equals("W")) warnings++; else continue;
            recent.add("[" + f[4] + "] " + (f[5].length() > 90 ? f[5].substring(0, 89) + "…" : f[5]));
            if (recent.size() > 4) recent.remove(0);
        }
        if (raw.indexOf(" E ") < 0 && raw.indexOf(" W ") < 0 && errors + warnings == 0
                && !Pattern.compile("\\d\\d-\\d\\d \\d\\d:\\d\\d").matcher(raw).find()) return null;
        StringBuilder out = new StringBuilder(S.get(R.string.mons_logs_head, errors, warnings));
        if (recent.isEmpty()) return out.append('\n').append(S.get(R.string.mons_logs_none)).toString();
        out.append('\n').append(S.get(R.string.mons_logs_recent));
        for (String line : recent) out.append('\n').append(line);
        return out.toString();
    }

    private static String power(String raw) {
        StringBuilder out = new StringBuilder();
        for (String line : raw.split("\n")) {
            String t = line.trim();
            if (t.startsWith("Time on battery") || t.startsWith("Estimated power use") || t.startsWith("Capacity:")
                    || t.startsWith("Screen on") || t.startsWith("Computed drain")) {
                if (out.length() > 0) out.append('\n');
                out.append(t.length() > 100 ? t.substring(0, 99) + "…" : t);
                if (out.toString().split("\n").length >= 6) break;
            }
        }
        return out.length() == 0 ? null : S.get(R.string.mons_power_head) + "\n" + out;
    }
}
