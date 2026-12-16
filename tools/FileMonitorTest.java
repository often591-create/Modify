package com.often591.modify;

/** Host regression cases for privileged file boundaries and absent/ambiguous CPU data. */
public final class FileMonitorTest {
    private static int assertions;
    private static void check(boolean condition,String message) {
        assertions++;
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        String root = FilePolicy.DATA;
        check(FilePolicy.allowed(root,true),"browse data root");
        check(FilePolicy.allowed(FilePolicy.OBB,true),"browse obb root");
        check(!FilePolicy.allowed(root,false),"cannot delete data root");
        check(!FilePolicy.allowed(FilePolicy.OBB,false),"cannot delete obb root");
        for (String bad : new String[]{null,"", "/", "/storage/emulated/10/Android/data/x",
                "/storage/emulated/0/Android/database/x", root+"/../obb/x",root+"//x",root+"/x/",
                root+"/x/./a",root+"/x/../../a",root+"/a\nname",root+"/x/\\..",root+"/a\u0000name",
                "/data/local/tmp/test","/sdcard/Android/data/x"}) {
            check(!FilePolicy.allowed(bad,true),"reject path: "+bad);
        }
        check(FilePolicy.allowed(root+"/com.example/文件 名称.apk",false),"UTF-8 paths and spaces supported");
        check(FilePolicy.validName("'$(id);.apk"),"argv/descriptor access does not evaluate shell punctuation");
        check(!FilePolicy.validName(".."),"parent leaf denied");
        check(!FilePolicy.validName("界".repeat(86)),"byte length bounded");
        check(FilePolicy.child(root,"new.apk").equals(root+"/new.apk"),"valid child");
        check(FilePolicy.child(root,"../escape") == null,"child traversal denied");
        check(FilePolicy.validRename(root+"/com.x/a",root+"/com.x/b"),"same-directory rename");
        check(!FilePolicy.validRename(root+"/com.x/a",root+"/com.y/b"),"rename cannot cross package dirs");
        check(!FilePolicy.validRename(root+"/com.x/a",root+"/com.x/a"),"rename no-op rejected");
        check(FilePolicy.nested(root+"/app",root+"/app/sub"),"descendant copy denied");
        check(!FilePolicy.nested(root+"/app",root+"/app2"),"sibling prefix not descendant");
        check(FilePolicy.validObbTarget(FilePolicy.OBB+"/com.game/main.42.com.game.obb"),"valid main OBB");
        check(FilePolicy.validObbTarget(FilePolicy.OBB+"/com.game/patch.43.com.game.obb"),"valid patch OBB");
        for (String bad : new String[]{root+"/com.game/main.42.com.game.obb",
                FilePolicy.OBB+"/com.game/main.42.com.other.obb",FilePolicy.OBB+"/com.game/sub/main.42.com.game.obb",
                FilePolicy.OBB+"/com.game/arbitrary.bin",FilePolicy.OBB+"/com.game/main.-1.com.game.obb",
                FilePolicy.OBB+"/com.game/main.123456789012345678901.com.game.obb"}) {
            check(!FilePolicy.validObbTarget(bad),"reject OBB target: "+bad);
        }
        MonitorData.Cpu first = MonitorData.cpu("cpu 100 20 30 400 10 5 5 0 80 4\ncpu0 1 1 1 1\n");
        check(first != null && first.total == 570 && first.idle == 410,"guest not double-counted; iowait idle");
        MonitorData.Cpu second = MonitorData.cpu("cpu 110 20 40 420 10 5 5 0 90 4");
        Double percent = MonitorData.usage(first,second);
        check(percent != null && Math.abs(percent - 50d)<0.00001,"known delta computes 50%");
        for (String bad : new String[]{null,"","Permission denied","cpu0 1 2 3 4","cpu 1 2 3","cpu -1 2 3 4",
                "cpu 9223372036854775807 2 3 4","cpu 1 x 3 4"}) {
            check(MonitorData.cpu(bad) == null,"invalid CPU data: "+bad);
        }
        check(MonitorData.usage(null,first) == null,"first sample not fabricated zero");
        check(MonitorData.usage(first,first) == null,"no elapsed ticks not zero");
        check(MonitorData.usage(second,first) == null,"counter reset rejected");
        check(MonitorData.usage(new MonitorData.Cpu(10,9),new MonitorData.Cpu(12,12)) == null,"invalid idle delta rejected");
        check(MonitorData.limit("abcdef",3).startsWith("abc\n["),"display limit marked");
        check(MonitorData.bounded("abcdef",3).contains("复制和导出也仅含已保留部分"),"retained sample does not promise discarded export data");
        check(MonitorData.boundedTail("old-middle-NEW",3).endsWith("NEW"),"log cap keeps the latest returned tail");
        check(!MonitorData.boundedTail("x😀z",2).contains("\ude00"),"log tail cap does not begin with a split low surrogate");
        check(MonitorData.boundedTail("abc",3).equals("abc"),"untruncated log stays identical");
        check(MonitorData.preview("a\nb\nc\nd",2,true).endsWith("c\nd"),"log preview uses tail lines");
        check(MonitorData.preview("a\nb\nc\nd",2,false).startsWith("a\nb\n["),"process preview uses first lines");
        check(MonitorData.preview("a\nb",2,false).equals("a\nb"),"short preview unchanged");
        check(MonitorData.cpuInfo("CPU usage from 20ms to 1ms ago:\n  7.2% TOTAL: 4% user + 3.2% kernel\n"),"system CPU fallback recognizes reported total");
        check(Double.valueOf(7.2).equals(MonitorData.systemCpuPercent("10% 8/app: 10% user\n7.2% TOTAL: 4% user + 3.2% kernel")),"CPU fallback parses the system total only");
        check(Double.valueOf(0.5).equals(MonitorData.systemCpuPercent("\t0,5% TOTAL: 0,5% user")),"CPU fallback decimal comma");
        check(Double.valueOf(0).equals(MonitorData.systemCpuPercent("0% TOTAL:")),"CPU fallback distinguishes a reported zero");
        check(Double.valueOf(100).equals(MonitorData.systemCpuPercent("100% TOTAL:")),"CPU fallback accepts 100 percent");
        for(String invalid:new String[]{"5% 43/TOTAL: 5% user","3% TOTAL:\n7% TOTAL:","101% TOTAL:","-3% TOTAL:","NaN% TOTAL:","3% app TOTAL:","12..2% TOTAL:"})
            check(MonitorData.systemCpuPercent(invalid)==null,"ambiguous or invalid CPU total rejected: "+invalid);
        check(!MonitorData.cpuInfo("cpuinfo denied"),"CPU fallback rejects arbitrary success-looking text");
        check(!MonitorData.cpuInfo("Permission denied\n12% TOTAL:"),"CPU fallback rejects permission failure despite trailing total");
        for (String unavailable : new String[]{null,"Can't find service: thermalservice","Permission Denial: denied","permission denied","Unknown option -x","usage: command"})
            check(MonitorData.serviceFailure(unavailable),"service absence/unsupported errors are not fresh readings: "+unavailable);
        check(!MonitorData.serviceFailure("Thermal Status: 0\nCPU: 31.0"),"valid thermal output accepted");
        check(!MonitorData.serviceFailure("12-11 10:20:30 App: Permission denied"),"log message content not confused with command failure");
        System.out.println("File/monitor regression checks passed: " + assertions);
    }
}
