package com.often591.modify;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Arrays;

public final class ArchivePreflightTest {
    private static int checks;
    private static void inspect(File file, byte[] bytes, ArchiveFormat format, String error) throws Exception {
        Files.write(file.toPath(), bytes);
        try {
            ArchivePreflight.check(file, format);
            if (error != null) throw new AssertionError("Unsupported RAR accepted: " + error);
        } catch (IOException rejected) {
            if (error == null || !rejected.getMessage().contains(error)) throw rejected;
        }
        checks++;
    }
    private static byte[] rar4(int flags) {
        byte[] header = new byte[20];
        byte[] magic = {'R','a','r','!',26,7,0}; System.arraycopy(magic,0,header,0,7);
        header[9]=0x73; header[10]=(byte)flags; header[11]=(byte)(flags>>8); header[12]=13;
        return header;
    }
    private static byte[] rar5(int type, int archiveFlags) {
        return new byte[]{'R','a','r','!',26,7,1,0,0,0,0,0,3,(byte)type,0,(byte)archiveFlags};
    }
    public static void main(String[] args) throws Exception {
        Path temp = Files.createTempFile("modify-rar-preflight-", ".rar"); File file=temp.toFile();
        try {
            inspect(file,rar4(0),ArchiveFormat.RAR,null);
            inspect(file,rar4(1),ArchiveFormat.RAR,"分卷");
            inspect(file,rar4(0x101),ArchiveFormat.RAR,"分卷");
            inspect(file,rar4(0x100),ArchiveFormat.RAR,"分卷");
            inspect(file,rar4(0x80),ArchiveFormat.RAR,"加密");
            inspect(file,Arrays.copyOf(rar4(0),19),ArchiveFormat.RAR,"文件头");
            inspect(file,rar5(1,0),ArchiveFormat.RAR5,null);
            inspect(file,rar5(1,1),ArchiveFormat.RAR5,"分卷");
            inspect(file,rar5(1,2),ArchiveFormat.RAR5,"分卷");
            inspect(file,rar5(1,3),ArchiveFormat.RAR5,"分卷");
            inspect(file,rar5(4,0),ArchiveFormat.RAR5,"加密");
            inspect(file,Arrays.copyOf(rar5(1,0),15),ArchiveFormat.RAR5,"文件头");
            byte[] malformed=rar5(1,0); malformed[12]=127;
            Arrays.fill(malformed,13,malformed.length,(byte)0x80);
            inspect(file,malformed,ArchiveFormat.RAR5,"文件头");
            String root="app/src/androidTest/assets/archive-fixtures/";
            for(String name:new String[]{"test_read_format_rar3_lowdist_reset.rar","test_read_format_rar5_compressed.rar"}) {
                byte[] fixture=Base64.getMimeDecoder().decode(Files.readAllBytes(java.nio.file.Paths.get(root+name+".b64")));
                inspect(file,fixture,ArchiveFormat.detect(fixture,fixture.length),null);
            }
        } finally { Files.deleteIfExists(temp); }
        System.out.println("ArchivePreflightTest: " + checks + " RAR volume/encryption/header checks passed");
    }
}
