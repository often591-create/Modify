package com.often591.modify;

import java.io.File;
import java.lang.reflect.Constructor;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Decision table for the pre-install diagnosis; Android remains the final authority. */
public final class InstallCheckTest {
    static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }

    static ApkFacts facts(ApkFacts.Signers signers, Map<String, Long> natives) throws Exception {
        Constructor<ApkFacts> c = ApkFacts.class.getDeclaredConstructor(ApkFacts.Signers.class, Map.class);
        c.setAccessible(true); return c.newInstance(signers, natives);
    }
    static ApkFacts.Signers signed(String... certs) { return ApkFacts.Signers.known(Arrays.asList(certs), new ApkFacts.Lineage(), "v3"); }
    static ApkFacts.Signers rotated(int oldFlags, String... chain) {
        ApkFacts.Lineage l = new ApkFacts.Lineage();
        for (int i = 0; i < chain.length; i++) { l.certs.add(chain[i]); l.flags.put(chain[i], i == chain.length - 1 ? 0 : oldFlags); }
        return ApkFacts.Signers.known(Collections.singletonList(chain[chain.length - 1]), l, "v3");
    }
    static InstallCheck.Candidate apk(long version, ApkFacts.Signers signers, Map<String, Long> natives) throws Exception {
        InstallCheck.Candidate c = new InstallCheck.Candidate();
        c.pkg = "com.example.app"; c.version = version; c.minSdk = 26; c.targetSdk = 34;
        c.parts.add(new InstallCheck.Part("", 10_000_000, facts(signers, natives)));
        return c;
    }
    static InstallCheck.Installed installed(long version, List<String> current, List<String> history) {
        InstallCheck.Installed i = new InstallCheck.Installed();
        i.present = true; i.version = version; i.signersKnown = true; i.current = current; i.history = history;
        return i;
    }
    static InstallCheck.Line line(InstallCheck.Report r, String topic) {
        for (InstallCheck.Line l : r.lines) if (l.topic.equals(topic)) return l;
        throw new AssertionError("missing " + topic + " in " + r.text());
    }
    static final InstallCheck.Device ARM = new InstallCheck.Device(35, new String[]{"arm64-v8a", "armeabi-v7a", "armeabi"});
    static final Map<String, Long> NONE = Collections.emptyMap();

    public static void main(String[] args) throws Exception {
        InstallCheck.Report r = InstallCheck.inspect(apk(5, signed("a"), NONE), InstallCheck.Installed.absent(), ARM);
        check(line(r, "安装类型").text.startsWith("新安装"), r.text());
        check(line(r, "签名").level == InstallCheck.Level.INFO, r.text());
        check(line(r, "CPU 架构").level == InstallCheck.Level.OK && line(r, "CPU 架构").text.contains("无关"), r.text());
        check(!r.blocked(), "new install is allowed");

        r = InstallCheck.inspect(apk(5, signed("a"), NONE), installed(4, Arrays.asList("a"), Arrays.asList("a")), ARM);
        check(line(r, "安装类型").text.startsWith("更新") && line(r, "签名").level == InstallCheck.Level.OK, r.text());
        r = InstallCheck.inspect(apk(5, signed("a"), NONE), installed(5, Arrays.asList("a"), Arrays.asList("a")), ARM);
        check(line(r, "安装类型").text.startsWith("相同版本"), r.text());
        r = InstallCheck.inspect(apk(4, signed("a"), NONE), installed(5, Arrays.asList("a"), Arrays.asList("a")), ARM);
        check(line(r, "安装类型").level == InstallCheck.Level.BLOCK && r.blocked(), "downgrade blocks: " + r.text());

        r = InstallCheck.inspect(apk(6, signed("b"), NONE), installed(5, Arrays.asList("a"), Arrays.asList("a")), ARM);
        check(line(r, "签名").level == InstallCheck.Level.BLOCK && r.blocked(), "different signer blocks: " + r.text());
        r = InstallCheck.inspect(apk(6, rotated(ApkFacts.CAPABILITY_INSTALLED_DATA, "a", "b"), NONE),
                installed(5, Arrays.asList("a"), Arrays.asList("a")), ARM);
        check(line(r, "签名").level == InstallCheck.Level.OK && line(r, "签名").text.contains("轮替"), "rotation forward: " + r.text());
        r = InstallCheck.inspect(apk(6, rotated(0, "a", "b"), NONE), installed(5, Arrays.asList("a"), Arrays.asList("a")), ARM);
        check(line(r, "签名").level == InstallCheck.Level.UNKNOWN, "rotation without installed-data capability: " + r.text());
        r = InstallCheck.inspect(apk(6, signed("a"), NONE), installed(5, Arrays.asList("b"), Arrays.asList("a", "b")), ARM);
        check(line(r, "签名").level == InstallCheck.Level.UNKNOWN && !r.blocked(), "older lineage certificate: " + r.text());
        r = InstallCheck.inspect(apk(6, signed("a", "c"), NONE), installed(5, Arrays.asList("a", "b"), Collections.<String>emptyList()), ARM);
        check(line(r, "签名").level == InstallCheck.Level.BLOCK, "multiple signers differ: " + r.text());
        r = InstallCheck.inspect(apk(6, ApkFacts.Signers.unknown("测试"), NONE), installed(5, Arrays.asList("a"), Arrays.asList("a")), ARM);
        check(line(r, "签名").level == InstallCheck.Level.UNKNOWN && line(r, "签名").text.contains("无法预先确认"), r.text());
        InstallCheck.Installed unreadable = installed(5, Collections.<String>emptyList(), Collections.<String>emptyList());
        unreadable.signersKnown = false; unreadable.signersUnknown = "系统没有返回";
        r = InstallCheck.inspect(apk(6, signed("a"), NONE), unreadable, ARM);
        check(line(r, "签名").level == InstallCheck.Level.UNKNOWN, r.text());
        InstallCheck.Installed failed = new InstallCheck.Installed(); failed.present = true; failed.queryFailure = "测试";
        r = InstallCheck.inspect(apk(6, signed("a"), NONE), failed, ARM);
        check(line(r, "安装类型").level == InstallCheck.Level.UNKNOWN && !r.blocked(), "query failure is not a downgrade: " + r.text());

        InstallCheck.Candidate split = apk(6, signed("a"), NONE);
        split.parts.add(new InstallCheck.Part("config.arm64_v8a", 1000, facts(signed("z"), NONE)));
        r = InstallCheck.inspect(split, InstallCheck.Installed.absent(), ARM);
        check(line(r, "签名").level == InstallCheck.Level.BLOCK, "split signer mismatch: " + r.text());
        split = apk(6, signed("a"), NONE);
        split.parts.add(new InstallCheck.Part("config.arm64_v8a", 1000, facts(signed("a"), NONE)));
        r = InstallCheck.inspect(split, InstallCheck.Installed.absent(), ARM);
        check(line(r, "分包").text.contains("config.arm64_v8a") && !r.blocked(), r.text());

        Map<String, Long> natives = new LinkedHashMap<>(); natives.put("x86_64", 100L); natives.put("armeabi-v7a", 300L);
        r = InstallCheck.inspect(apk(6, signed("a"), natives), InstallCheck.Installed.absent(), ARM);
        check(line(r, "CPU 架构").text.startsWith("将使用 armeabi-v7a") && r.nativeBytes == 300, "first supported ABI: " + r.text());
        Map<String, Long> x86 = Collections.singletonMap("x86", 5L);
        r = InstallCheck.inspect(apk(6, signed("a"), x86), InstallCheck.Installed.absent(), ARM);
        check(line(r, "CPU 架构").level == InstallCheck.Level.BLOCK, "ABI mismatch: " + r.text());

        InstallCheck.Candidate old = apk(6, signed("a"), NONE); old.minSdk = 36;
        r = InstallCheck.inspect(old, InstallCheck.Installed.absent(), ARM);
        check(line(r, "Android 版本").level == InstallCheck.Level.BLOCK, "minSdk: " + r.text());
        old = apk(6, signed("a"), NONE); old.targetSdk = 23;
        check(line(InstallCheck.inspect(old, InstallCheck.Installed.absent(), ARM), "目标版本").level == InstallCheck.Level.BLOCK, "Android 15 floor 24");
        check(!InstallCheck.inspect(old, InstallCheck.Installed.absent(), new InstallCheck.Device(34, new String[]{"arm64-v8a"})).blocked(), "Android 14 floor 23");
        old.targetSdk = 22;
        check(InstallCheck.inspect(old, InstallCheck.Installed.absent(), new InstallCheck.Device(34, new String[]{"arm64-v8a"})).blocked(), "Android 14 blocks 22");
        check(!InstallCheck.inspect(old, InstallCheck.Installed.absent(), new InstallCheck.Device(33, new String[]{"arm64-v8a"})).blocked(), "Android 13 has no floor");

        long mib = 1024 * 1024;
        check(InstallCheck.space(100 * mib, 80 * mib, 50 * mib).level == InstallCheck.Level.BLOCK, "space block");
        check(InstallCheck.space(100 * mib, 80 * mib, 200 * mib).level == InstallCheck.Level.WARN, "space warn");
        check(InstallCheck.space(100 * mib, 80 * mib, 2000 * mib).level == InstallCheck.Level.OK, "space ok");
        check(InstallCheck.space(100 * mib, 80 * mib, -1).level == InstallCheck.Level.UNKNOWN, "space unknown");

        String failure = InstallCheck.failure("a.apks → 压缩包内的 base.apk", "识别与解压", "CRC 校验失败", InstallResult.prepareHint("CRC 校验失败"));
        check(failure.contains("文件：a.apks") && failure.contains("阶段：识别与解压") && failure.contains("原因：CRC")
                && failure.contains("下一步：文件可能下载不完整"), failure);
        check(InstallResult.prepareHint("缺少依赖分包 feature：x").contains("不完整"), "split hint");
        check(InstallResult.prepareHint("空间不足，已停止解压").contains("清理"), "space hint");
        check(InstallResult.reason("Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: x]").startsWith("签名与已安装版本不一致"), "reason");
        check(InstallResult.reason("Failure [INSTALL_FAILED_DEPRECATED_SDK_VERSION: x]").contains("目标 Android 版本过旧"), "reason sdk");
        check(InstallResult.reason("").contains("没有返回"), "empty reason");
        check(InstallResult.hint("Failure [INSTALL_FAILED_ABORTED: User rejected permissions]").contains("USB 安装"), "OEM abort hint");
        System.out.println("Install check tests passed");
    }
}
