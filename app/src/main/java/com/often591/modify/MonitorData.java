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

    /** Stored live samples are bounded too; do not promise that an export contains discarded text. */
    static String bounded(String value,int max) {
        if (value == null) return "没有返回数据";
        return value.length() <= max ? value : value.substring(0,max)+"\n[采样内容已截断，复制和导出也仅含已保留部分]";
    }

    static String boundedTail(String value,int max) {
        if (value == null) return "没有返回数据";
        if (value.length()<=max) return value;
        int begin=value.length()-max;
        if (begin>0 && Character.isLowSurrogate(value.charAt(begin)) && Character.isHighSurrogate(value.charAt(begin-1))) begin++;
        return "[日志过长，仅保留本次已读取内容的末尾部分，复制和导出范围相同]\n"+value.substring(begin);
    }

    static boolean serviceFailure(String text) {
        if (text == null) return true;
        String value=text.trim().toLowerCase(java.util.Locale.ROOT);
        return value.startsWith("can't find service") || value.startsWith("cannot find service")
                || value.startsWith("service not found") || value.startsWith("permission denial")
                || value.startsWith("permission denied") || value.startsWith("error:")
                || value.startsWith("unknown option") || value.startsWith("usage:");
    }

    private static final java.util.regex.Pattern TOTAL = java.util.regex.Pattern.compile(
            "(?m)^[ \\t]*([0-9]{1,3}(?:[.,][0-9]{1,6})?)%[ \\t]+TOTAL:");
    static Double systemCpuPercent(String text) {
        if(serviceFailure(text))return null;
        java.util.regex.Matcher m=TOTAL.matcher(text);
        if(!m.find())return null;
        double value=Double.parseDouble(m.group(1).replace(',','.'));
        // Never mix two unlabelled windows or treat a process name as a total.
        return value<=100&&!m.find()?value:null;
    }
    static boolean cpuInfo(String text) { return systemCpuPercent(text)!=null; }

    static String preview(String value,int lines,boolean tail) {
        if (value == null || value.isEmpty()) return "系统没有返回此项数据。";
        String[] split=value.split("\n",-1);
        if (split.length<=lines) return value;
        StringBuilder result=new StringBuilder();
        int from=tail ? split.length-lines : 0, to=tail ? split.length : lines;
        if (tail) result.append("[仅显示最新部分；展开查看已保留内容]\n");
        for (int i=from;i<to;i++) { if (i>from) result.append('\n'); result.append(split[i]); }
        if (!tail) result.append("\n[展开查看已保留内容]");
        return result.toString();
    }
}
