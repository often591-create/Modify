package com.often591.modify;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;

public final class ApkSharePathTest {
    private static int assertions;
    private interface Work { void run() throws Exception; }
    private static void check(boolean value,String reason) { assertions++; if (!value) throw new AssertionError(reason); }
    private static void rejected(Work work,String reason) throws Exception {
        try { work.run(); } catch (IOException e) { assertions++; return; }
        throw new AssertionError(reason);
    }
    public static void main(String[] args) throws Exception {
        String id="0123456789abcdef0123456789abcdef";
        check(ApkSharePath.valid("/"+id+"/source-0.apk"),"source APK");
        check(ApkSharePath.valid("/"+id+"/entry-12345.apk"),"archive APK");
        for (String value : new String[]{null,"",id+"/source-0.apk","/"+id+"/source-0.apk/",
                "/"+id+"/../source-0.apk","/"+id+"//source-0.apk","/"+id+"/source-0.obb",
                "/"+id+"/source-0.zip","/"+id+"/config.xml","/"+id+"/entry--1.apk",
                "/"+id+"/source-0000000.apk","/"+id.toUpperCase()+"/source-0.apk",
                "/"+id+"/source-0.apk?x=y","/"+id+"/source-0.apk\u0000",
                "/"+id+"/%2e%2e/source-0.apk","/"+id+"%2fsource-0.apk","/"+id+"/source-0.apk\n"}) {
            check(!ApkSharePath.valid(value),"reject non-exact URI path: "+value);
        }
        Path temporary=Files.createTempDirectory("modify-share-test-");
        try {
            File cache=temporary.resolve("cache").toFile();
            Path session=cache.toPath().resolve("installer").resolve(id); Files.createDirectories(session);
            File apk=session.resolve("source-0.apk").toFile(); Files.write(apk.toPath(),new byte[]{1,2});
            String uriPath="/"+id+"/source-0.apk";
            check(ApkSharePath.resolve(cache,uriPath).equals(apk),"resolves exact cache file");
            check(ApkSharePath.relative(cache,apk).equals(uriPath),"constructs exact URI path");
            rejected(() -> ApkSharePath.relative(cache,temporary.resolve("source-0.apk").toFile()),"outside cache forbidden");
            rejected(() -> ApkSharePath.relative(cache,new File(session.toFile(),"../"+id+"/source-0.apk")),"noncanonical path forbidden");
            Path privateFile=temporary.resolve("preferences.xml"); Files.write(privateFile,new byte[]{3});
            Path symlink=session.resolve("entry-1.apk"); Files.createSymbolicLink(symlink,privateFile);
            rejected(() -> ApkSharePath.resolve(cache,"/"+id+"/entry-1.apk"),"symlink leaf denied");
            rejected(() -> ApkSharePath.relative(cache,symlink.toFile()),"symlink cannot receive grant");
            Path other=temporary.resolve("outside"); Files.createDirectories(other); Files.write(other.resolve("source-0.apk"),new byte[]{4});
            String second="11111111111111111111111111111111";
            Files.createSymbolicLink(cache.toPath().resolve("installer").resolve(second),other);
            rejected(() -> ApkSharePath.resolve(cache,"/"+second+"/source-0.apk"),"symlink ancestor denied");
        } finally {
            try (java.util.stream.Stream<Path> stream=Files.walk(temporary)) {
                stream.sorted(Comparator.reverseOrder()).forEach(path -> { try { Files.deleteIfExists(path); } catch (IOException e) { throw new RuntimeException(e); } });
            }
        }
        System.out.println("APK provider path regression checks passed: "+assertions);
    }
}
