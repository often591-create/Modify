package com.often591.modify;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Extracts only validated installer payloads into generated private paths. */
final class ArchiveReader {
    interface Progress { void update(long done, long total, String stage); boolean cancelled(); }
    static final class Device {
        final int sdk, density; final String[] abis, languages; final Set<String> features;
        Device(int sdk, int density, String[] abis, String[] languages, Set<String> features) {
            this.sdk = sdk; this.density = density; this.abis = abis; this.languages = languages; this.features = features;
        }
    }
    static final class Part {
        final File file; final ApkManifest manifest; final ReviewedApk reviewed;
        Part(File file, ApkManifest manifest,ReviewedApk reviewed) { this.file = file; this.manifest = manifest; this.reviewed=reviewed; }
    }
    static final class Obb {
        final File file; final String target, pkg; final ObbDigest reviewed;
        Obb(File file, String name, Progress progress) throws IOException {
            this.file = file; this.pkg = ArchivePolicy.obbPackage(name);
            this.reviewed=ObbDigest.capture(file,progress::cancelled,n->progress.update(n,file.length(),"核对 OBB SHA-256"));
            this.target = "/storage/emulated/0/Android/obb/" + pkg + "/" + name.substring(name.lastIndexOf('/') + 1);
        }
    }
    static final class InstallSet {
        final String pkg; final List<Part> parts = new ArrayList<>(); final List<Obb> obbs = new ArrayList<>();
        long version; String label;
        InstallSet(String pkg) { this.pkg = pkg; label = pkg; }
        List<File> files() { List<File> out = new ArrayList<>(); for (Part p : parts) out.add(p.file); return out; }
        long bytes() { long n = 0; for (Part p : parts) n += p.reviewed.bytes; return n; }
    }
    private final File directory; private final Device device; private final Progress progress;
    private final List<Part> parts = new ArrayList<>(); private final List<Obb> obbs = new ArrayList<>();
    private long expanded; private int entries, sequence;
    private final ArchiveDecoder decoder;
    ArchiveReader(File directory, Device device, Progress progress) { this(directory,device,progress,null); }
    ArchiveReader(File directory, Device device, Progress progress, ArchiveDecoder decoder) {
        this.directory = directory; this.device = device; this.progress = progress; this.decoder = decoder;
    }

    /** Index of the top-level input being inspected; -1 before reading and while grouping. */
    volatile int currentInput = -1;

    List<InstallSet> read(List<File> inputs) throws IOException {
        for (int i = 0; i < inputs.size(); i++) { currentInput = i; inspect(inputs.get(i), 0); }
        currentInput = -1;
        if (parts.isEmpty()) throw new IOException("没有找到可安装的 Android APK。若下载的是源码，请获取开发者发布的 APK 或完整分包。");
        Map<String, InstallSet> groups = new LinkedHashMap<>();
        for (Part part : parts) {
            ApkManifest meta = part.manifest;
            InstallSet set = groups.get(meta.packageName);
            if (set == null) { set = new InstallSet(meta.packageName); set.version = meta.versionCode; groups.put(set.pkg, set); }
            if (set.version != meta.versionCode) throw new IOException("同一应用含不同版本，不能混装：" + set.pkg);
            for (Part prior : set.parts) if (prior.manifest.split.equals(meta.split)) throw new IOException("重复的基础包或分包：" + set.pkg + " / " + meta.split);
            set.parts.add(part);
        }
        for (InstallSet set : groups.values()) {
            Set<String> ids = new HashSet<>(); for (Part p : set.parts) ids.add(p.manifest.split);
            if (!ids.contains("")) throw new IOException("缺少基础 APK：" + set.pkg);
            Set<String> providedTypes = new HashSet<>();
            for (Part p : set.parts) for (String type : p.manifest.splitTypes.split(",")) if (!type.trim().isEmpty()) providedTypes.add(type.trim());
            for (Part p : set.parts) {
                if ((p.manifest.splitRequired || p.manifest.vendingSplitsRequired) && set.parts.size() == 1)
                    throw new IOException("此基础 APK 要求分包，请选择完整安装包：" + set.pkg);
                for (String type : p.manifest.requiredSplitTypes.split(",")) if (!type.trim().isEmpty() && !providedTypes.contains(type.trim()))
                    throw new IOException("缺少必要分包类型 " + type.trim() + "：" + set.pkg);
                for (String dependency : p.manifest.dependencies) if (!ids.contains(dependency)) throw new IOException("缺少依赖分包 " + dependency + "：" + set.pkg);
                if (!p.manifest.configFor.isEmpty() && !ids.contains(p.manifest.configFor)) throw new IOException("配置分包缺少所属模块：" + p.manifest.configFor);
            }
            set.parts.sort((a, b) -> a.manifest.split.compareTo(b.manifest.split));
        }
        Set<String> targets = new HashSet<>();
        for (Obb obb : obbs) {
            InstallSet set = groups.get(obb.pkg);
            if (set == null) throw new IOException("OBB 不属于压缩包中的应用：" + obb.pkg);
            if (!targets.add(obb.target)) throw new IOException("重复 OBB 文件：" + obb.target);
            set.obbs.add(obb);
        }
        return new ArrayList<>(groups.values());
    }

    private void inspect(File file, int depth) throws IOException {
        checkCancel();
        if (depth > 4) throw new IOException("压缩包嵌套超过 4 层，请选择内层安装包");
        ArchiveFormat format=ArchiveFormat.detect(file);
        if(format==ArchiveFormat.UNKNOWN) throw new IOException("不是支持的 Android 安装包或压缩包。源码、IPA、APEX、可执行程序不能作为 APK 安装");
        if(format!=ArchiveFormat.ZIP) {
            inspectExtended(file,depth,format);
            return;
        }
        ZipSafety.check(file);
        try (ZipFile zip = ZipNames.open(file)) {
            if(zip.getEntry("apex_payload.img")!=null || zip.getEntry("apex_manifest.pb")!=null)
                throw new IOException("这是 APEX 系统模块，不是普通 Android APK");
            if (zip.getEntry("AndroidManifest.xml") != null) {
                if (file.length() > ArchivePolicy.MAX_APK || parts.size() >= ArchivePolicy.MAX_APKS) throw new IOException("APK 太大或分包数量过多");
                // minSdk, targetSdk, ABI and signer fit are reported by the pre-install
                // diagnosis, which blocks confirmation instead of hiding the details.
                ApkManifest meta = ApkManifest.read(file);
                ReviewedApk reviewed=ReviewedApk.capture(file,progress::cancelled,
                        n->progress.update(n,file.length(),"核对 APK SHA-256"));
                parts.add(new Part(file, meta,reviewed)); return;
            }
            if (zip.getEntry("BundleConfig.pb") != null && zip.getEntry("base/manifest/AndroidManifest.xml") != null)
                throw new IOException("这是 Android AAB 发布源包，必须由开发者生成并签名 APK/APKS 后安装；不能用 Modify 的签名替代");
            Set<String> selected = null;
            ZipEntry toc = zip.getEntry("toc.pb");
            if (toc != null) {
                try (InputStream in = zip.getInputStream(toc)) {
                    selected = BundleToc.select(ApkManifest.bounded(in, 8 * 1024 * 1024), device.sdk, device.density, device.abis, device.languages, device.features);
                }
            }
            Set<String> names = new HashSet<>(), found = new HashSet<>();
            List<ZipEntry> payloads = new ArrayList<>(); long planned = 0;
            for (Enumeration<? extends ZipEntry> es = zip.entries(); es.hasMoreElements();) {
                ZipEntry e = es.nextElement();
                if (++entries > ArchivePolicy.MAX_ENTRIES) throw new IOException("压缩包条目过多");
                String safe = ArchivePolicy.safeName(e.getName());
                if (!names.add(safe)) throw new IOException("压缩包含重复路径：" + safe);
                if (e.isDirectory() || ArchivePolicy.macMetadata(safe)) continue;
                String lower = safe.toLowerCase(Locale.ROOT);
                boolean apk = lower.endsWith(".apk"), obb = lower.endsWith(".obb"), nested = ArchivePolicy.container(lower);
                if (selected != null && apk && !selected.contains(safe)) continue;
                if (selected != null && !apk && !obb) continue;
                if (!apk && !obb && !nested) {
                    // Only inspect a bounded prefix, without expanding the entire ignored entry.
                    try (InputStream in=zip.getInputStream(e)) {
                        nested=ArchiveFormat.detect(in)!=ArchiveFormat.UNKNOWN;
                    }
                }
                if (!apk && !obb && !nested) continue;
                ArchivePolicy.sizes(e.getCompressedSize(), e.getSize(), expanded + planned);
                planned += e.getSize(); payloads.add(e); if (apk) found.add(safe);
            }
            if (selected != null && !found.containsAll(selected)) throw new IOException("APKS 目录中的 APK 文件缺失");
            if (planned > directory.getUsableSpace() - 32L*1024*1024) throw new IOException("空间不足：解压需要约 " + (planned / 1024 / 1024) + " MiB");
            long done = 0;
            for (ZipEntry e : payloads) {
                checkCancel();
                String lower = e.getName().toLowerCase(Locale.ROOT);
                String suffix = lower.endsWith(".obb") ? ".obb" : ".apk";
                File target = new File(directory, "entry-" + (++sequence) + suffix);
                long copied = 0;
                java.util.zip.CRC32 crc = new java.util.zip.CRC32();
                try (InputStream in = zip.getInputStream(e); FileOutputStream out = new FileOutputStream(target)) {
                    byte[] buffer = new byte[65536];
                    for (int n; (n = in.read(buffer)) != -1;) {
                        checkCancel();
                        if (n > e.getSize() - copied || n > ArchivePolicy.MAX_EXPANDED - expanded) throw new IOException("解压数据超出声明大小，已停止");
                        if (directory.getUsableSpace() < n + 32L*1024*1024) throw new IOException("空间不足，已停止解压");
                        out.write(buffer, 0, n); crc.update(buffer, 0, n); copied += n; expanded += n;
                        progress.update(done + copied, planned, "解压 " + e.getName());
                    }
                    if (copied != e.getSize()) throw new IOException("压缩包内容不完整");
                    if (crc.getValue() != e.getCrc()) throw new IOException("压缩包 CRC 校验失败，文件可能损坏");
                } catch (IOException e1) { target.delete(); throw e1; }
                done += copied;
                if (suffix.equals(".obb")) obbs.add(new Obb(target, e.getName(),progress)); else inspect(target, depth + 1);
            }
        } catch (java.util.zip.ZipException e) { throw new IOException("不是有效 ZIP/APK，文件损坏或压缩包已加密", e); }
    }
    /** Never extract to attacker-chosen paths; stream all data through one shared limit.
     * Reading ignored entries bounds output even when a solid archive decompresses them.
     */
    private void inspectExtended(File file,int depth,ArchiveFormat format) throws IOException {
        if(decoder==null) throw new IOException("此环境缺少扩展解压模块");
        Set<String> names=new HashSet<>(); long decoded=0, nameBytes=0;
        final long compressedLength=file.length();
        try(ArchiveDecoder.Reader input=decoder.open(file,format)) {
            for(ArchiveDecoder.Entry entry;(entry=input.next())!=null;) {
                checkCancel();
                if(++entries>ArchivePolicy.MAX_ENTRIES) throw new IOException("压缩包条目过多");
                if(entry.directory && entry.name.equals(".")) {
                    if(entry.size>0 || input.read(new byte[1],0,1)!=-1)
                        throw new IOException("压缩包目录包含异常数据");
                    continue;
                }
                String name=ArchivePolicy.safeName(entry.name);
                nameBytes+=name.length();
                if(nameBytes>ZipSafety.MAX_NAME_BYTES || !names.add(name))
                    throw new IOException("压缩包文件名过多或路径重复");
                if(entry.directory) {
                    if(entry.size>0 || input.read(new byte[1],0,1)!=-1)
                        throw new IOException("压缩包目录包含异常数据");
                    continue;
                }
                if(entry.size < -1 || entry.size > ArchivePolicy.MAX_SOURCE ||
                        entry.size>=0 && entry.size>ArchivePolicy.MAX_EXPANDED-expanded)
                    throw new IOException("压缩包内容过大或大小无效");
                byte[] block=new byte[65536]; int prefix=0;
                while(prefix<512) {
                    checkCancel();
                    int n=input.read(block,prefix,512-prefix);
                    if(n<0) break;
                    if(n==0 || n>512-prefix) throw new IOException("解压器返回异常长度");
                    prefix+=n;
                }
                String lower=name.toLowerCase(Locale.ROOT);
                boolean obb=!entry.raw && lower.endsWith(".obb");
                boolean candidate=!ArchivePolicy.macMetadata(name) && (obb || lower.endsWith(".apk") || ArchivePolicy.container(lower)
                        || ArchiveFormat.detect(block,prefix)!=ArchiveFormat.UNKNOWN);
                File target=candidate?new File(directory,"entry-"+(++sequence)+(obb?".obb":".apk")):null;
                long copied=0;
                try(FileOutputStream out=target==null?null:new FileOutputStream(target)) {
                    int count=prefix;
                    while(true) {
                        checkCancel();
                        if(count>0) {
                            if(count>ArchivePolicy.MAX_SOURCE-copied || count>ArchivePolicy.MAX_EXPANDED-expanded
                                    || entry.size>=0 && count>entry.size-copied)
                                throw new IOException("解压数据超出声明或安全上限");
                            copied+=count; expanded+=count; decoded+=count;
                            if(decoded>16L*1024*1024 && decoded/Math.max(1,compressedLength)>1000)
                                throw new IOException("压缩比异常，已阻止解压");
                            if(out!=null) {
                                if(directory.getUsableSpace()<count+32L*1024*1024) throw new IOException("空间不足，已停止解压");
                                out.write(block,0,count);
                            }
                            progress.update(copied,entry.size,"解压 "+name);
                        }
                        count=input.read(block,0,block.length);
                        if(count<0) break;
                        if(count==0 || count>block.length) throw new IOException("解压器返回异常长度");
                    }
                    if(entry.size>=0 && entry.size!=copied) throw new IOException("压缩包内容不完整");
                } catch(IOException | RuntimeException e) {
                    if(target!=null)target.delete();throw e;
                }
                if(target!=null) {
                    if(obb) obbs.add(new Obb(target,name,progress)); else inspect(target,depth+1);
                }
            }
        }
    }
    private void checkCancel() throws InterruptedIOException { if (progress.cancelled() || Thread.currentThread().isInterrupted()) throw new InterruptedIOException("已取消读取"); }
}

