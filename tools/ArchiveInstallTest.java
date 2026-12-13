package com.often591.modify;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.zip.CRC32;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Installer policy tests plus end-to-end extraction of the APK built by this very commit. */
public final class ArchiveInstallTest {
    private static int checks;
    private interface Checked { void run() throws Exception; }
    private static void check(boolean value) { checks++; if (!value) throw new AssertionError("check " + checks); }
    private static void rejects(Checked work) throws Exception { checks++; try { work.run(); } catch (IOException | IllegalArgumentException expected) { return; } throw new AssertionError("Accepted unsafe input at " + checks); }
    private static void rejects(Checked work, String reason) throws Exception {
        checks++;
        try { work.run(); } catch (IOException expected) {
            if (expected.getMessage().contains(reason)) return;
            throw new AssertionError("Wrong rejection: " + expected.getMessage(), expected);
        }
        throw new AssertionError("Accepted input that requires rejection: " + reason);
    }
    private static ArchiveReader reader(File directory, boolean cancelled) {
        return new ArchiveReader(directory, new ArchiveReader.Device(100, 480, new String[]{"arm64-v8a","armeabi-v7a","x86_64","x86"},new String[]{"zh","en"},Collections.emptySet()),
                new ArchiveReader.Progress() { public void update(long d,long t,String s) {} public boolean cancelled() { return cancelled; }});
    }
    private static File zip(File root, String name, String[] paths, byte[][] contents) throws Exception {
        File file = new File(root,name);
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(file.toPath()))) {
            for (int i=0;i<paths.length;i++) { ZipEntry entry=new ZipEntry(paths[i]); output.putNextEntry(entry); output.write(contents[i]); output.closeEntry(); }
        } return file;
    }
    private static File encodedZip(File root, String name, String charset, String[] paths, byte[][] contents) throws Exception {
        File file = new File(root,name);
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(file.toPath()), java.nio.charset.Charset.forName(charset))) {
            for (int i=0;i<paths.length;i++) { output.putNextEntry(new ZipEntry(paths[i])); output.write(contents[i]); output.closeEntry(); }
        } return file;
    }
    private static void codePageNames(File root) throws Exception {
        String[][] cases={{"GBK","安装说明.txt","软件包/应用程序.bin"},{"Big5","安裝說明.txt","軟體包/應用程式.bin"},
                {"Big5","一二三.txt","文件/中文.bin"},{"UTF-8","安裝說明.txt","软件/应用.bin"}};
        for (int i=0;i<cases.length;i++) {
            File file=encodedZip(root,"names"+i+".zip",cases[i][0],new String[]{cases[i][1],cases[i][2]},new byte[][]{new byte[]{1},new byte[]{2}});
            try (ZipFile zip=ZipNames.open(file)) {
                check(zip.getEntry(cases[i][1])!=null); check(zip.getEntry(cases[i][2])!=null);
            }
        }
        check(ArchivePolicy.macMetadata("__MACOSX/._app.apk") && ArchivePolicy.macMetadata("folder/._app.apk"));
        check(!ArchivePolicy.macMetadata("app.apk") && !ArchivePolicy.macMetadata("folder./app.apk"));
    }
    private static File dir(File root,String name) { File dir=new File(root,name); check(dir.mkdir()); return dir; }
    private static void untrustedResources(File root, File realApk, ApkManifest expected) throws Exception {
        byte[] binaryManifest;
        try (ZipFile input = new ZipFile(realApk);
             java.io.InputStream manifest = input.getInputStream(input.getEntry("AndroidManifest.xml"))) {
            binaryManifest = ApkManifest.bounded(manifest, ApkManifest.MAX_MANIFEST);
        }
        File resourceBomb = new File(root,"resource-bomb.apk");
        final long resourceSize = 256L * 1024 * 1024;
        // Deliberately invalid and larger than this test's 128 MiB heap. Identity parsing must never
        // inflate resources.arsc or ask PackageManager/Resources to load an APK label before consent.
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(resourceBomb.toPath()))) {
            output.putNextEntry(new ZipEntry("AndroidManifest.xml")); output.write(binaryManifest); output.closeEntry();
            output.putNextEntry(new ZipEntry("resources.arsc"));
            byte[] block = new byte[8192];
            for (long written = 0; written < resourceSize; written += block.length) output.write(block);
            output.closeEntry();
        }
        try (ZipFile input = new ZipFile(resourceBomb)) {
            check(input.getEntry("resources.arsc").getSize() == resourceSize);
            check(input.getEntry("resources.arsc").getCompressedSize() < 1024L * 1024);
        }
        ApkManifest parsed = ApkManifest.read(resourceBomb);
        check(parsed.packageName.equals(expected.packageName) && parsed.versionCode == expected.versionCode && parsed.minSdk == expected.minSdk);
        check(parsed.literalLabel.equals(expected.literalLabel) && parsed.vendingSplitsRequired == expected.vendingSplitsRequired);
        File manifestBomb = new File(root,"manifest-bomb.apk");
        try (ZipOutputStream output = new ZipOutputStream(Files.newOutputStream(manifestBomb.toPath()))) {
            output.putNextEntry(new ZipEntry("AndroidManifest.xml"));
            byte[] block = new byte[8192];
            for (int written = 0; written < ApkManifest.MAX_MANIFEST; written += block.length) output.write(block);
            output.write(0); output.closeEntry();
        }
        rejects(() -> ApkManifest.read(manifestBomb));
    }
    private static void vendingSplitSets(File root) throws Exception {
        File base = zip(root,"vending-base.apk",new String[]{"AndroidManifest.xml"},
                new byte[][]{ArchiveSecurityTest.splitMetadataFixture(true,"")});
        File feature = zip(root,"vending-feature.apk",new String[]{"AndroidManifest.xml"},
                new byte[][]{ArchiveSecurityTest.splitMetadataFixture(false,"feature_camera")});
        ApkManifest required = ApkManifest.read(base);
        check(required.vendingSplitsRequired && !required.splitRequired);
        rejects(() -> reader(dir(root,"vending-single"),false).read(Collections.singletonList(base)), "基础 APK 要求分包");
        File missing = zip(root,"vending-missing.zip",new String[]{"base.apk"},new byte[][]{Files.readAllBytes(base.toPath())});
        rejects(() -> reader(dir(root,"vending-missing"),false).read(Collections.singletonList(missing)), "基础 APK 要求分包");
        File complete = zip(root,"vending-complete.apks",new String[]{"feature.apk","base.apk"},
                new byte[][]{Files.readAllBytes(feature.toPath()),Files.readAllBytes(base.toPath())});
        java.util.List<ArchiveReader.InstallSet> sets = reader(dir(root,"vending-complete"),false).read(Collections.singletonList(complete));
        check(sets.size() == 1 && sets.get(0).parts.size() == 2 && sets.get(0).pkg.equals("com.example.safe"));
        check(sets.get(0).parts.get(0).manifest.split.isEmpty() && sets.get(0).parts.get(0).manifest.vendingSplitsRequired
                && sets.get(0).parts.get(1).manifest.split.equals("feature_camera"));
        File standalone = zip(root,"vending-optional.apk",new String[]{"AndroidManifest.xml"},
                new byte[][]{ArchiveSecurityTest.splitMetadataFixture(false,"")});
        check(reader(dir(root,"vending-optional"),false).read(Collections.singletonList(standalone)).get(0).parts.size() == 1);
    }
    public static void main(String[] args) throws Exception {
        check(ArchivePolicy.safeName("folder/base.apk").equals("folder/base.apk"));
        for (String path : new String[]{"../base.apk","/base.apk","C:/base.apk","a\\base.apk","a//b.apk","./base.apk","a/../b.apk","x\0.apk","x\n.apk"}) rejects(() -> ArchivePolicy.safeName(path));
        check(ArchivePolicy.obbPackage("Android/obb/com.example.game/main.123.com.example.game.obb").equals("com.example.game"));
        rejects(() -> ArchivePolicy.obbPackage("main.12.com.example.game.obb.exe"));
        rejects(() -> ArchivePolicy.sizes(1,17L*1024*1024,0));
        rejects(() -> ArchivePolicy.sizes(10,-1,0));
        rejects(() -> ArchivePolicy.sizes(10,100,ArchivePolicy.MAX_EXPANDED-99));
        check(InstallSessionPolicy.sessionId("0\nSuccess: created install session [2147483647]\n")==2147483647);
        check(InstallSessionPolicy.sessionId("1\nSuccess: created install session [1]")==-1);
        check(InstallSessionPolicy.sessionId("0\nSuccess: created install session [4294967295]")==-1);
        check(InstallSessionPolicy.sessionId("0\nSuccess: created install session [1]\nSuccess: created install session [2]")==-1);
        check(InstallSessionPolicy.sessionId("0\nFailure\nSuccess: created install session [1]")==-1);
        check(InstallSessionPolicy.entryName("part255.apk")); check(!InstallSessionPolicy.entryName("../../etc/passwd"));
        check(UndoPolicy.normalize("com.example.app",new String[]{"pm","enable","com.example.app"}).length==5);
        check(UndoPolicy.normalize("com.example.app",new String[]{"pm","disable-user","--user","1","com.example.app"})==null);
        check(UndoPolicy.normalize("com.example.app",new String[]{"pm","enable","com.android.systemui"})==null);
        check(UndoPolicy.normalize("@system:animation",new String[]{"settings","--user","0","put","global","window_animation_scale","1"})!=null);
        check(UndoPolicy.normalize("@system:animation",new String[]{"settings","--user","0","put","global","adb_enabled","1"})==null);
        check(UndoPolicy.normalize("@system:display",new String[]{"wm","size","1080x2400"})!=null);
        check(UndoPolicy.normalize("@system:display",new String[]{"sh","-c","wm size reset"})==null);
        check(!UndoPolicy.scope("@file:/storage/emulated/0/Android/data/../secret"));
        check(UndoPolicy.normalize("@file:/storage/emulated/0/Android/data/com.example.app/a",new String[]{"modify-file","rename","/storage/emulated/0/Android/data/com.example.app/b","/storage/emulated/0/Android/data/com.example.app/a"})!=null);
        check(UndoPolicy.normalize("@file:/storage/emulated/0/Android/data/com.example.app/a",new String[]{"modify-file","rename","/storage/emulated/0/Android/data/com.example.other/b","/storage/emulated/0/Android/data/com.example.app/a"})==null);
        if (args.length>0) {
            File apk=new File(args[0]); byte[] content=Files.readAllBytes(apk.toPath());
            ApkManifest manifest=ApkManifest.read(apk); check(manifest.packageName.equals("com.often591.modify")); check(manifest.minSdk==26);
            File root=Files.createTempDirectory("modify-archive-test").toFile();
            try {
                untrustedResources(root, apk, manifest);
                vendingSplitSets(root);
                codePageNames(root);
                File chinese=encodedZip(root,"gbk.zip","GBK",new String[]{"安装说明.txt","应用.apk","__MACOSX/._应用.apk"},
                        new byte[][]{new byte[]{1},content,new byte[]{0,5,22,7}});
                check(reader(dir(root,"out-gbk"),false).read(Collections.singletonList(chinese)).size()==1);
                File archive=zip(root,"single.zip",new String[]{"download/base.apk","notes.txt"},new byte[][]{content,"ignored".getBytes("UTF-8")});
                java.util.List<ArchiveReader.InstallSet> sets=reader(dir(root,"out1"),false).read(Collections.singletonList(archive));
                check(sets.size()==1&&sets.get(0).parts.size()==1); check(sets.get(0).pkg.equals(manifest.packageName));
                check(Arrays.equals(content,Files.readAllBytes(sets.get(0).parts.get(0).file.toPath())));
                File duplicate=zip(root,"duplicate.zip",new String[]{"base.apk","another.apk"},new byte[][]{content,content});
                rejects(() -> reader(dir(root,"out2"),false).read(Collections.singletonList(duplicate)));
                File traversal=zip(root,"traversal.zip",new String[]{"../base.apk"},new byte[][]{content});
                rejects(() -> reader(dir(root,"out3"),false).read(Collections.singletonList(traversal)));
                File nested=zip(root,"nested.zip",new String[]{"download.zip"},new byte[][]{Files.readAllBytes(archive.toPath())});
                check(reader(dir(root,"out4"),false).read(Collections.singletonList(nested)).size()==1);
                rejects(() -> reader(dir(root,"out5"),true).read(Collections.singletonList(archive)));
                File foreignObb=zip(root,"obb.xapk",new String[]{"base.apk","main.123.com.example.other.obb"},new byte[][]{content,new byte[]{1,2,3}});
                rejects(() -> reader(dir(root,"out6"),false).read(Collections.singletonList(foreignObb)));
                File noApk=zip(root,"empty.zip",new String[]{"readme.txt"},new byte[][]{new byte[]{1}});
                rejects(() -> reader(dir(root,"out7"),false).read(Collections.singletonList(noApk)));
            } finally { delete(root); }
        }
        System.out.println("ArchiveInstallTest: " + checks + " policy/extraction checks passed");
    }
    private static void delete(File f) { File[] files=f.listFiles();if(files!=null)for(File child:files)delete(child);f.delete(); }
}
