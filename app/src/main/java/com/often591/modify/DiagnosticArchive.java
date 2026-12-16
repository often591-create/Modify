package com.often591.modify;

import android.content.Context;
import android.util.AtomicFile;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class DiagnosticArchive {
    private DiagnosticArchive() {}

    static DiagnosticRecord capture(Context app, Object session, AppDiagnostics.Snapshot s) throws Exception {
        AccessPolicy.Row owner = s.owner;
        List<String> certs = new ArrayList<>(s.certs);
        Collections.sort(certs);
        DiagnosticRecord row = new DiagnosticRecord(owner.pkg, owner.uid, owner.first,
                System.currentTimeMillis(), String.join(", ", certs));
        String build = DiagnosticRecord.META;
        row.add(build+"version", s.versionName+" ("+s.version+")");
        row.add(build+"lastUpdateTime", String.valueOf(owner.updated));
        row.add(build+"targetSdk", String.valueOf(owner.target));
        row.add(build+"minSdk", String.valueOf(s.minSdk));
        row.add(build+"installer", s.installer.isEmpty() ? "?" : s.installer);
        row.add(build+"APK bytes", s.apkBytes < 0 ? "?" : Long.toString(s.apkBytes));
        row.add(build+"splits", String.valueOf(s.splitCount));
        row.add(build+"debuggable", String.valueOf(s.debug));
        row.add(build+"allowBackup", String.valueOf(s.backup));
        row.add(build+"components", String.valueOf(s.componentCount));
        row.add(build+"exported", String.valueOf(s.exportedCount));
        for (int i = 0; i < AccessPolicy.NAMES.length; i++) {
            if (owner.has(i)) row.add(DiagnosticRecord.PERM+AccessPolicy.NAMES[i],
                    !owner.known(i) ? "?" : owner.granted(i) ? "granted" : "denied");
        }
        row.componentsComplete = s.componentCount == s.components.size();
        for (AppDiagnostics.Component c : s.components) {
            String key = DiagnosticRecord.COMPONENT+c.kind+"/"+c.name;
            if (c.name.isEmpty() || c.name.endsWith("…") || row.values.containsKey(key)) {
                row.componentsComplete = false;
                row.values.put(key, "?");
                continue;
            }
            String state = c.state;
            if ("1".equals(state)) state = "enabled";
            if ("2".equals(state)) state = "disabled";
            if ("3".equals(state)) state = "disabled-user";
            if ("4".equals(state)) state = "disabled-until-used";
            row.add(key, "?".equals(state) ? "?" : state+" · exported="+c.exported
                    +" · process="+c.process+" · permission="+c.gate);
        }
        if (session != null) {
            try {
                AppOpPolicy.Inventory ops = PermissionControl.audit(app, owner, session);
                row.opsComplete = ops.complete;
                for (AppOpPolicy.Entry e : ops.entries.values()) {
                    if (e.uid != null) row.add(DiagnosticRecord.OP+"UID/"+e.name, e.uid);
                    if (e.pkg != null) row.add(DiagnosticRecord.OP+"package/"+e.name, e.pkg);
                }
            } catch (Exception unavailable) { row.opsComplete = false; }
        }
        AccessPolicy.Row after = AccessStore.read(app, owner.pkg);
        if (!owner.sameBuild(after) || owner.declared != after.declared || owner.known != after.known
                || owner.granted != after.granted) throw new IOException();
        return row;
    }

    private static AtomicFile file(Context context, String pkg) {
        String id = UUID.nameUUIDFromBytes(pkg.getBytes(StandardCharsets.UTF_8)).toString();
        return new AtomicFile(new File(context.getNoBackupFilesDir(), "diagnostic-"+id));
    }

    static synchronized DiagnosticRecord read(Context context, String pkg) throws IOException {
        AtomicFile f = file(context, pkg);
        try (FileInputStream stream = f.openRead()) {
            long size = stream.getChannel().size();
            if (size > DiagnosticRecord.LIMIT) throw new IOException();
            byte[] bytes = new byte[(int)size];
            new DataInputStream(stream).readFully(bytes);
            DiagnosticRecord record = DiagnosticRecord.decode(bytes);
            if (!pkg.equals(record.pkg)) throw new IOException();
            return record;
        } catch (FileNotFoundException missing) {
            if (f.getBaseFile().exists()) throw missing;
            return null;
        }
    }

    static synchronized void save(Context context, DiagnosticRecord row) throws Exception {
        byte[] data = row.encode();
        AtomicFile f = file(context, row.pkg);
        FileOutputStream out = f.startWrite();
        try {
            out.write(data);
            out.getFD().sync();
            f.finishWrite(out);
        } catch (IOException | RuntimeException error) {
            f.failWrite(out);
            throw error;
        }
        DiagnosticRecord check = read(context, row.pkg);
        if (check == null || !Arrays.equals(data, check.encode())) throw new IOException();
    }

    static synchronized void delete(Context context, String pkg) throws IOException {
        AtomicFile f = file(context, pkg);
        f.delete();
        if (f.getBaseFile().exists()) throw new IOException();
    }
}
