package com.often591.modify;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Pure pre-install diagnosis. It explains what Android is expected to do, but it is
 * not an authority: the package manager still verifies signatures, ABI, SDK and
 * device policy. A check that cannot be decided in advance says so instead of guessing.
 */
final class InstallCheck {
    enum Level {
        OK("✓ 符合"), INFO("· 说明"), WARN("⚠ 注意"), UNKNOWN("？ 无法预先确认"), BLOCK("✗ 不能安装");
        final String label;
        Level(String label) { this.label = label; }
    }
    static final class Line {
        final String topic; final Level level; final String text;
        Line(String topic, Level level, String text) { this.topic = topic; this.level = level; this.text = text; }
        @Override public String toString() { return topic + "：" + level.label + " — " + text; }
    }
    /** The currently installed package as Android reports it, or absent. */
    static final class Installed {
        boolean present, installedForUser = true;
        /** Non-null when Android could not answer; versions and signers are then unknown. */
        String queryFailure;
        long version; String versionName = "";
        boolean signersKnown; String signersUnknown = "";
        boolean multipleSigners;
        List<String> current = Collections.emptyList(), history = Collections.emptyList();
        static Installed absent() { return new Installed(); }
    }
    static final class Part {
        final String split; final long bytes; final ApkFacts facts;
        Part(String split, long bytes, ApkFacts facts) { this.split = split; this.bytes = bytes; this.facts = facts; }
    }
    static final class Candidate {
        String pkg = "", label = ""; long version; int minSdk = 1, targetSdk;
        final List<Part> parts = new ArrayList<>();
        long obbBytes; int obbCount;
        long apkBytes() { long n = 0; for (Part p : parts) n += p.bytes; return n; }
    }
    static final class Device {
        final int sdk; final String[] abis;
        Device(int sdk, String[] abis) { this.sdk = sdk; this.abis = abis == null ? new String[0] : abis.clone(); }
    }
    static final class Report {
        final List<Line> lines = new ArrayList<>();
        long requiredBytes, apkBytes, nativeBytes, obbBytes;
        boolean blocked() { for (Line l : lines) if (l.level == Level.BLOCK) return true; return false; }
        String text() {
            StringBuilder out = new StringBuilder();
            for (Line line : lines) out.append(line).append('\n');
            return out.toString();
        }
    }

    private InstallCheck() {}

    /** Android 14 refuses targetSdk below 23; Android 15 to 17 refuse below 24. */
    static int minimumTarget(int sdk) { return sdk >= 35 ? 24 : sdk >= 34 ? 23 : 0; }

    static Report inspect(Candidate apk, Installed installed, Device device) {
        Report report = new Report();
        report.lines.add(kind(apk, installed));
        report.lines.add(signature(apk, installed));
        report.lines.addAll(platform(apk, device));
        report.lines.add(abi(apk, device, report));
        report.lines.add(splits(apk));
        report.apkBytes = apk.apkBytes(); report.obbBytes = apk.obbBytes;
        report.requiredBytes = report.apkBytes + report.nativeBytes + report.obbBytes;
        return report;
    }

    static Line kind(Candidate apk, Installed installed) {
        if (installed == null || !installed.present) return new Line("安装类型", Level.INFO, "新安装（本机没有 " + apk.pkg + "）");
        if (installed.queryFailure != null)
            return new Line("安装类型", Level.UNKNOWN, "无法确认本机是否已安装：" + installed.queryFailure);
        String prefix = installed.installedForUser ? "" : "系统保留了此包但当前用户未安装，按更新处理；";
        if (apk.version > installed.version) return new Line("安装类型", Level.INFO, prefix + "更新：versionCode "
                + installed.version + versionName(installed) + " → " + apk.version);
        if (apk.version == installed.version) return new Line("安装类型", Level.INFO, prefix + "相同版本：versionCode "
                + apk.version + "，覆盖安装，应用数据保留");
        return new Line("安装类型", Level.BLOCK, prefix + "降级：versionCode " + installed.version + versionName(installed)
                + " → " + apk.version + "。Android 默认拒绝降级，Modify 不使用降级参数；请选择不低于已安装版本的安装包");
    }
    private static String versionName(Installed installed) {
        return installed.versionName == null || installed.versionName.isEmpty() ? "" : "（" + installed.versionName + "）";
    }

    static Line signature(Candidate apk, Installed installed) {
        final String topic = "签名";
        ApkFacts.Signers base = null; List<String> unknownParts = new ArrayList<>();
        for (Part part : apk.parts) {
            ApkFacts.Signers signers = part.facts == null ? ApkFacts.Signers.unknown("没有读取签名") : part.facts.signers;
            if (!signers.known()) { unknownParts.add(name(part) + "：" + signers.unknown); continue; }
            if (part.split.isEmpty()) base = signers;
        }
        if (base != null) for (Part part : apk.parts) {
            if (part.facts == null || !part.facts.signers.known() || part.split.isEmpty()) continue;
            if (!part.facts.signers.current.equals(base.current))
                return new Line(topic, Level.BLOCK, "分包 " + name(part) + " 的签名证书与基础包不同，Android 会拒绝安装这组分包");
        }
        if (base == null || !unknownParts.isEmpty())
            return new Line(topic, Level.UNKNOWN, "无法预先确认：" + join(unknownParts, "；") + "。最终由 Android 安装时校验");
        String scheme = "（按本机使用的 " + base.scheme + " 签名判断，最终由 Android 安装时校验）";
        if (installed == null || !installed.present)
            return new Line(topic, Level.INFO, "新安装，无需与已安装版本比较；证书 " + shortCert(base.current) + scheme);
        if (!installed.signersKnown)
            return new Line(topic, Level.UNKNOWN, "无法预先确认：无法读取已安装版本的签名（" + installed.signersUnknown + "）");
        Set<String> now = new LinkedHashSet<>(installed.current), next = new LinkedHashSet<>(base.current);
        if (now.equals(next)) return new Line(topic, Level.OK, "与已安装版本一致" + scheme);
        if (installed.multipleSigners || base.current.size() != 1 || installed.current.size() != 1)
            return new Line(topic, Level.BLOCK, "与已安装版本不一致（多证书签名集合不同）。Android 会拒绝更新；卸载后再装会丢失应用数据");
        String installedCert = installed.current.get(0), apkCert = base.current.get(0);
        if (base.lineage.contains(installedCert) && !base.lineage.get(base.lineage.size() - 1).equals(installedCert)) {
            Integer flags = base.lineageFlags.get(installedCert);
            if (flags == null || (flags & ApkFacts.CAPABILITY_INSTALLED_DATA) == 0)
                return new Line(topic, Level.UNKNOWN, "无法预先确认：新 APK 的轮替记录包含已安装证书，但未授予其更新已有数据的权限，Android 可能拒绝");
            return new Line(topic, Level.OK, "合法签名轮替：新 APK 的轮替记录包含已安装版本的证书 " + shortCert(installed.current)
                    + "，Android 允许以新证书 " + shortCert(base.current) + " 更新" + scheme);
        }
        if (installed.history.contains(apkCert))
            return new Line(topic, Level.UNKNOWN, "无法预先确认：新 APK 使用已安装应用轮替前的旧证书，能否安装取决于轮替记录中的回滚权限，只能由 Android 安装时判断");
        return new Line(topic, Level.BLOCK, "与已安装版本不一致：已安装 " + shortCert(installed.current) + "，新 APK " + shortCert(base.current)
                + "。Android 会拒绝更新；不要为此先卸载，卸载会丢失应用数据");
    }

    static List<Line> platform(Candidate apk, Device device) {
        List<Line> out = new ArrayList<>();
        if (apk.minSdk > device.sdk)
            out.add(new Line("Android 版本", Level.BLOCK, "需要 API " + apk.minSdk + "（" + androidName(apk.minSdk) + "）及以上，本机为 API "
                    + device.sdk + "（" + androidName(device.sdk) + "）"));
        else out.add(new Line("Android 版本", Level.OK, "需要 API " + apk.minSdk + " 及以上，本机为 API " + device.sdk
                + "（" + androidName(device.sdk) + "）"));
        int floor = minimumTarget(device.sdk);
        if (apk.targetSdk > 0 && floor > 0 && apk.targetSdk < floor)
            out.add(new Line("目标版本", Level.BLOCK, "此应用的 targetSdk 为 " + apk.targetSdk + "，" + androidName(device.sdk)
                    + " 不允许安装 targetSdk 低于 " + floor + " 的应用，系统会拒绝"));
        else if (apk.targetSdk <= 0 && floor > 0)
            out.add(new Line("目标版本", Level.UNKNOWN, "无法读取 targetSdk；" + androidName(device.sdk) + " 要求不低于 " + floor));
        return out;
    }

    static Line abi(Candidate apk, Device device, Report report) {
        Map<String, Long> natives = new LinkedHashMap<>();
        for (Part part : apk.parts) if (part.facts != null) for (Map.Entry<String, Long> e : part.facts.nativeBytes.entrySet()) {
            Long before = natives.get(e.getKey());
            natives.put(e.getKey(), (before == null ? 0 : before) + e.getValue());
        }
        if (natives.isEmpty()) return new Line("CPU 架构", Level.OK, "不含原生库，与 CPU 架构无关");
        for (String abi : device.abis) {
            Long bytes = natives.get(abi);
            if (bytes != null) {
                report.nativeBytes = bytes;
                return new Line("CPU 架构", Level.OK, "将使用 " + abi + "（APK 含 " + join(new ArrayList<>(natives.keySet()), "、")
                        + "；本机支持 " + join(java.util.Arrays.asList(device.abis), "、") + "）");
            }
        }
        return new Line("CPU 架构", Level.BLOCK, "APK 只含 " + join(new ArrayList<>(natives.keySet()), "、") + " 原生库，本机支持 "
                + join(java.util.Arrays.asList(device.abis), "、") + "，Android 会拒绝安装");
    }

    static Line splits(Candidate apk) {
        if (apk.parts.size() == 1) return new Line("分包", Level.OK, "单个完整 APK" + obb(apk));
        List<String> names = new ArrayList<>();
        for (Part part : apk.parts) if (!part.split.isEmpty()) names.add(part.split);
        return new Line("分包", Level.OK, "基础包 + " + names.size() + " 个分包（" + join(names, "、")
                + "）；必需分包、依赖与配置分包已核对齐全" + obb(apk));
    }
    private static String obb(Candidate apk) { return apk.obbCount > 0 ? "；另有 " + apk.obbCount + " 个 OBB" : ""; }

    /** Space for the whole batch; staged copies already occupy their space. */
    static Line space(long required, long apkAndObb, long available) {
        String need = "预计需要约 " + bytes(required) + "（APK、原生库最多解压量与 OBB；系统生成优化文件可能另需空间）";
        if (available < 0) return new Line("存储空间", Level.UNKNOWN, need + "；无法读取可用空间");
        String have = "，当前可用 " + bytes(available);
        if (available < apkAndObb) return new Line("存储空间", Level.BLOCK, need + have + "，不足以写入安装包；请先清理空间");
        if (available < required + 256L * 1024 * 1024) return new Line("存储空间", Level.WARN, need + have + "，余量较少，可能因空间不足失败");
        return new Line("存储空间", Level.OK, need + have);
    }

    /** One readable failure: which file, which stage, why, and what to do next. */
    static String failure(String file, String stage, String reason, String next) {
        return "失败说明\n文件：" + (file == null || file.isEmpty() ? "（未确定）" : file)
                + "\n阶段：" + (stage == null || stage.isEmpty() ? "（未确定）" : stage)
                + "\n原因：" + (reason == null || reason.isEmpty() ? "系统没有返回原因" : reason)
                + "\n下一步：" + next;
    }

    static String androidName(int sdk) {
        switch (sdk) {
            case 26: return "Android 8.0"; case 27: return "Android 8.1"; case 28: return "Android 9";
            case 29: return "Android 10"; case 30: return "Android 11"; case 31: return "Android 12";
            case 32: return "Android 12L"; case 33: return "Android 13"; case 34: return "Android 14";
            case 35: return "Android 15"; case 36: return "Android 16"; case 37: return "Android 17";
            default: return sdk < 26 ? "低于 Android 8" : "API " + sdk;
        }
    }
    static String bytes(long value) {
        if (value >= 1024L * 1024 * 1024) return String.format(Locale.ROOT, "%.2f GiB", value / (1024d * 1024 * 1024));
        if (value >= 1024L * 1024) return String.format(Locale.ROOT, "%.1f MiB", value / (1024d * 1024));
        if (value >= 1024) return String.format(Locale.ROOT, "%.1f KiB", value / 1024d);
        return Math.max(0, value) + " B";
    }
    private static String name(Part part) { return part.split.isEmpty() ? "基础包" : part.split; }
    static String shortCert(List<String> certs) {
        List<String> out = new ArrayList<>();
        for (String cert : certs) out.add(cert.length() > 16 ? cert.substring(0, 16) + "…" : cert);
        return join(out, "+");
    }
    private static String join(List<String> values, String separator) {
        StringBuilder out = new StringBuilder();
        for (String value : values) { if (out.length() > 0) out.append(separator); out.append(value); }
        return out.toString();
    }
}
