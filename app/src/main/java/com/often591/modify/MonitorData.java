package com.often591.modify;

/** Parsers reject missing/invalid measurements instead of inventing zero readings. */
final class MonitorData {
    static final class Cpu {
        final long total, idle;
        Cpu(long total,long idle) { this.total = total; this.idle = idle; }
    }
    private MonitorData() {}

    static Cpu cpu(String text) {
        if (text == null) return null;
        for (String line : text.split("\n")) {
            if (!line.startsWith("cpu ") && !line.startsWith("cpu\t")) continue;
            String[] columns = line.trim().split("\\s+");
            if (columns.length < 5) return null;
            long total = 0, idle = 0;
            try {
                // guest/guest_nice are already included in user/nice; do not double count them.
                for (int i = 1; i < Math.min(columns.length,9); i++) {
                    long value = Long.parseLong(columns[i]);
                    if (value < 0 || value > Long.MAX_VALUE - total) return null;
                    total += value;
                    if (i == 4 || i == 5) {
                        if (value > Long.MAX_VALUE - idle) return null;
                        idle += value;
                    }
                }
                return new Cpu(total,idle);
            } catch (NumberFormatException e) { return null; }
        }
        return null;
    }

    static Double usage(Cpu previous,Cpu current) {
        if (previous == null || current == null || current.total <= previous.total || current.idle < previous.idle)
            return null;
        long total = current.total - previous.total, idle = current.idle - previous.idle;
        if (idle > total) return null;
        return 100d * (total-idle) / total;
    }

    static String limit(String value,int max) {
        if (value == null) return "没有返回数据";
        return value.length() <= max ? value : value.substring(0,max) + "\n[显示已截断，可导出完整已读取内容]";
    }
}
