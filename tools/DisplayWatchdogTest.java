package com.often591.modify;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** Runs the preserved v0.5 guard against a fake wm to verify upgrade-safe rollback. */
public final class DisplayWatchdogTest {
    private static int checks;
    private static void check(boolean ok, String detail) { checks++; if (!ok) throw new AssertionError(detail); }
    private static String read(Path p) throws Exception { return Files.exists(p) ? new String(Files.readAllBytes(p), StandardCharsets.UTF_8).trim() : ""; }
    private static void write(Path p, String text) throws Exception { Files.write(p, text.getBytes(StandardCharsets.UTF_8)); }
    private static final class TestRun implements AutoCloseable {
        final Path root = Files.createTempDirectory("modify-watchdog-test-");
        final Path dir, current, wm, am;
        Process process;
        boolean autoGo = true;
        TestRun(String old) throws Exception {
            String token = UUID.randomUUID().toString().replace("-", "");
            dir = Files.createDirectory(root.resolve(token));
            Path active = Files.createDirectory(root.resolve("active")); write(active.resolve("owner"), token);
            current = root.resolve("current"); write(current, old);
            write(root.resolve("user"), "0");
            wm = root.resolve("wm");
            write(wm, "#!/bin/sh\nr=\"$(dirname \"$0\")\"\nif [ \"$#\" = 1 ]; then\n echo 'Physical density: 440'\n old=$(cat \"$r/current\")\n [ \"$old\" = reset ] || [ \"$old\" = 440 ] || echo \"Override density: $old\"\n exit 0\nfi\nprintf '%s\\n' \"$2\" > \"$r/current\"\nprintf '%s\\n' \"$2\" >> \"$r/mutations\"\nif [ -f \"$r/fail\" ] && [ \"$2\" = 420 ]; then exit 1; fi\nexit 0\n");
            wm.toFile().setExecutable(true);
            am = root.resolve("am"); write(am, "#!/bin/sh\ncat \"$(dirname \"$0\")/user\"\n"); am.toFile().setExecutable(true);
            write(dir.resolve("state"), "preparing"); write(dir.resolve("guard.sh"), DisplayWatchdog.script());
        }
        void start(String old, String duration, boolean detach) throws Exception {
            java.util.List<String> cmd = new java.util.ArrayList<>();
            if (detach) {
                cmd.add("/bin/sh"); cmd.add("-c");
                cmd.add("setsid /bin/sh \"$@\" </dev/null & exec sleep 60"); cmd.add("launcher");
            } else cmd.add("/bin/sh");
            java.util.Collections.addAll(cmd, dir.resolve("guard.sh").toString(), dir.toString(), "density", "420", old,
                    wm.toString(), "/usr/bin/timeout", duration, "/usr/bin:/bin", am.toString());
            process = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(dir.resolve("log").toFile()).start();
            if (await("armed", "restored").equals("armed") && autoGo) write(dir.resolve("go.request"), "1");
        }
        void retry(String original) throws Exception {
            write(dir.resolve("state"), "restoring");
            process = new ProcessBuilder("/bin/sh", dir.resolve("guard.sh").toString(), dir.toString(), "density", "420", original,
                    wm.toString(), "/usr/bin/timeout", "300", "/usr/bin:/bin", am.toString(), "restore")
                    .redirectErrorStream(true).redirectOutput(dir.resolve("retry.log").toFile()).start();
        }
        String await(String... acceptable) throws Exception {
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(7);
            do {
                String state = read(dir.resolve("state"));
                for (String a : acceptable) if (a.equals(state)) return state;
                Thread.sleep(10);
            } while (System.nanoTime() < end);
            throw new AssertionError("Timeout, state="+read(dir.resolve("state"))+" log="+read(dir.resolve("log")));
        }
        @Override public void close() throws Exception {
            // A terminal status is published just before the guard removes its files.
            // Let a directly owned guard exit before removing its working directory.
            if (process != null && process.isAlive() && !process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                if (!process.waitFor(2, TimeUnit.SECONDS)) throw new IOException("Guard process did not exit during cleanup");
            }
            // The detached-guard test cannot wait on the guard through its launcher.
            // Missing entries are therefore expected, but other I/O errors must fail.
            Files.walkFileTree(root, new SimpleFileVisitor<Path>() {
                @Override public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                    Files.deleteIfExists(file);
                    return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult visitFileFailed(Path file, IOException error) throws IOException {
                    if (!(error instanceof NoSuchFileException)) throw error;
                    return FileVisitResult.CONTINUE;
                }
                @Override public FileVisitResult postVisitDirectory(Path directory, IOException error) throws IOException {
                    if (error != null && !(error instanceof NoSuchFileException)) throw error;
                    Files.deleteIfExists(directory);
                    return FileVisitResult.CONTINUE;
                }
            });
        }
    }
    public static void main(String[] args) throws Exception {
        check(DisplayWatchdog.decide("0123456789abcdef0123456789abcdef", true).startsWith("-1\n"),
                "Removed tuning feature must not accept a request to keep an old preview");
        try (TestRun r = new TestRun("reset")) {
            r.start("reset", "300", false); r.await("restored");
            check(read(r.current).equals("reset"), "Timeout did not reset absent override");
            check(read(r.root.resolve("mutations")).equals("420\nreset"), "Wrong timeout command order");
        }
        try (TestRun r = new TestRun("560")) {
            r.start("560", "300", false); r.await("restored");
            check(read(r.current).equals("560"), "Existing override lost; must not blindly reset");
        }
        try (TestRun r = new TestRun("reset")) {
            r.start("reset", "900", false); r.await("waiting"); write(r.dir.resolve("keep.request"), "1"); r.await("kept");
            check(read(r.current).equals("420"), "Timely confirmed change was rolled back");
        }
        try (TestRun r = new TestRun("reset")) {
            r.start("reset", "200", false); r.await("restored"); write(r.dir.resolve("keep.request"), "1");
            check(read(r.current).equals("reset") && read(r.dir.resolve("state")).equals("restored"), "Late keep overrode timeout");
        }
        try (TestRun r = new TestRun("560")) {
            write(r.root.resolve("fail"), "1"); r.start("560", "900", false); r.await("restored");
            check(read(r.current).equals("560"), "Partially applied command failure did not restore original");
        }
        try (TestRun r = new TestRun("480")) {
            r.start("reset", "300", false); r.await("restored");
            check(read(r.current).equals("480") && !Files.exists(r.root.resolve("mutations")), "Stale original overwrote newer setting");
        }
        try (TestRun r = new TestRun("reset")) {
            r.start("reset", "700", true); r.await("waiting"); r.process.destroyForcibly();
            r.await("restored"); check(read(r.current).equals("reset"), "Detached guard died with launcher");
        }
        try (TestRun r = new TestRun("reset")) {
            write(r.root.resolve("user"), "10"); r.start("reset", "300", false); r.await("restored");
            check(!Files.exists(r.root.resolve("mutations")), "Modified a secondary user");
        }
        try (TestRun r = new TestRun("560")) {
            r.start("560", "700", false); r.await("waiting"); write(r.root.resolve("user"), "10"); r.await("failed");
            check(read(r.root.resolve("mutations")).equals("420"), "Rollback modified switched foreground user's density");
            write(r.root.resolve("user"), "0"); r.retry("560"); r.await("restored");
            check(read(r.current).equals("560"), "Explicit retry did not restore correct original after user returned");
        }
        try (TestRun r = new TestRun("reset")) {
            r.autoGo = false; r.start("reset", "300", false); r.await("restored");
            check(!Files.exists(r.root.resolve("mutations")), "Guard mutated before two-phase go permission");
        }
        System.out.println("DisplayWatchdogTest: " + checks + " scenarios/checks passed");
    }
}
