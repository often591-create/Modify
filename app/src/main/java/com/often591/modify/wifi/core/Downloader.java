package com.often591.modify.wifi.core;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Segmented, resumable HTTP download. No Android dependency. */
public final class Downloader {
    // Error codes; the app turns them into text. Codes ending in ':' are followed by a detail.
    public static final String CHANGED = "changed", BAD_REDIRECT = "bad_redirect", TOO_MANY_REDIRECTS = "redirects",
            WEB_PAGE = "web_page", NO_SPACE = "no_space", CANNOT_WRITE = "cannot_write", NO_RESUME = "no_resume",
            STATUS = "status:", NETWORK = "network:", INTERNAL = "internal:";

    public static final long BLOCK = 8L << 20;
    /** Sent as User-Agent; the app sets it to its own name and version. */
    public static volatile String agent = "WiFiAnalyzer";

    public interface Opener {
        HttpURLConnection open(URL url) throws IOException;
    }

    /** One attempt's cancellation, including its initial probe and redirect connections. */
    public static final class Cancellation {
        private final Set<HttpURLConnection> active = ConcurrentHashMap.newKeySet();
        private volatile boolean stopped;

        public boolean isStopped() { return stopped; }

        public void stop() {
            stopped = true;
            for (HttpURLConnection c : active) disconnectQuietly(c);
        }

        private void check() throws InterruptedIOException {
            if (stopped) throw new InterruptedIOException("download stopped");
        }

        private void track(HttpURLConnection c) throws InterruptedIOException {
            active.add(c);
            if (stopped) {
                close(c);
                check();
            }
        }

        private void close(HttpURLConnection c) {
            active.remove(c);
            disconnectQuietly(c);
        }

        private static void disconnectQuietly(HttpURLConnection c) {
            // JDK/vendor HttpURLConnection can throw during concurrent disconnect/headers.
            // The cancellation flag remains authoritative; cleanup must not mask the result.
            try { c.disconnect(); } catch(RuntimeException ignored) { }
        }

        private void cancellationFailure(Throwable cause) throws InterruptedIOException {
            if(stopped){InterruptedIOException stoppedError=new InterruptedIOException("download stopped");stoppedError.initCause(cause);throw stoppedError;}
        }
    }

    /** A failure that retrying cannot fix. */
    public static final class Fatal extends IOException {
        public Fatal(String m) { super(m); }
    }

    public static final class Info {
        public String url, name, tag = "";
        /** Final HTTP resource after redirects. A validator is only meaningful within this resource. */
        public String resource = "";
        // Populated only by a successful probe. Never use a saved checkpoint as a request URL.
        private String resolvedRequest;
        public long size = -1;
        public boolean ranges;
        /** The final address after redirects is plain http (an https link was downgraded, or was never secure). */
        public boolean insecure;
    }

    /** @param ifRange validator sent with range requests so a changed file answers 200 instead of mixing versions. */
    private static HttpURLConnection connect(Opener o, String url, long from, long to, String ifRange,
                                             Cancellation cancellation) throws IOException {
        for (int i = 0; i < 8; i++) {
            cancellation.check();
            URL target = new URL(url);
            if (!"http".equalsIgnoreCase(target.getProtocol()) && !"https".equalsIgnoreCase(target.getProtocol()))
                throw new Fatal(BAD_REDIRECT);
            HttpURLConnection c;
            try { c=o.open(target); } catch(IOException | RuntimeException e) { cancellation.cancellationFailure(e);throw e; }
            boolean returned = false;
            try {
                // Track before getResponseCode(), which can block before any response headers arrive.
                cancellation.track(c);
                c.setInstanceFollowRedirects(false);
                c.setConnectTimeout(15000);
                c.setReadTimeout(20000);
                c.setRequestProperty("Accept-Encoding", "identity");
                c.setRequestProperty("User-Agent", agent);
                if (from >= 0) c.setRequestProperty("Range", "bytes=" + from + "-" + to);
                if (from >= 0 && ifRange != null && validator(ifRange)) c.setRequestProperty("If-Range", ifRange);
                cancellation.check();
                int code = c.getResponseCode();
                cancellation.check();
                if (code != 301 && code != 302 && code != 303 && code != 307 && code != 308) {
                    returned = true;
                    return c;
                }
                String next = c.getHeaderField("Location");
                if (next == null) throw new Fatal(BAD_REDIRECT);
                url = new URL(new URL(url), next).toString();
            } catch(IOException | RuntimeException e) {
                cancellation.cancellationFailure(e);throw e;
            } finally {
                if (!returned) cancellation.close(c);
            }
        }
        throw new Fatal(TOO_MANY_REDIRECTS);
    }

    public static Info probe(Opener o, String url) throws IOException {
        return probe(o, url, new Cancellation());
    }

    public static final class TemporaryStatus extends IOException {
        public final long waitMs;
        TemporaryStatus(int code, String retryAfter) {
            super(STATUS + code);
            waitMs = retryDelay(retryAfter, System.currentTimeMillis());
        }
    }

    static long retryDelay(String value, long now) {
        if (value == null) return 0;
        String v = value.trim();
        if (v.matches("[0-9]+")) {
            try { return Math.min(86400, Long.parseLong(v)) * 1000L; }
            catch (NumberFormatException overflow) { return 86400000L; }
        }
        try {
            long at = java.time.ZonedDateTime.parse(v, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
                    .toInstant().toEpochMilli();
            return Math.min(86400000L, Math.max(0, at - now));
        } catch (java.time.DateTimeException | ArithmeticException invalid) { return 0; }
    }

    // The interactive check has no background service yet. Keep it short and cancellable.
    public static Info preview(Opener o, String url, Cancellation cancellation) throws IOException {
        for (int attempt = 0; ; attempt++) {
            try { return probe(o, url, cancellation); }
            catch (TemporaryStatus e) {
                if (attempt >= 2 || e.waitMs > 5000) throw new Fatal(e.getMessage());
                long until = System.nanoTime() + Math.max(e.waitMs, 1000L << attempt) * 1000000L;
                while (System.nanoTime() < until) {
                    cancellation.check();
                    try { Thread.sleep(100); }
                    catch (InterruptedException stop) {
                        Thread.currentThread().interrupt();
                        throw new InterruptedIOException("probe interrupted");
                    }
                }
            }
        }
    }

    public static Info probe(Opener o, String url, Cancellation cancellation) throws IOException {
        HttpURLConnection c = connect(o, url, 0, 0, null, cancellation);
        try {
            cancellation.check();
            int code = c.getResponseCode();
            cancellation.check();
            if (code == 429 || (code >= 500 && code <= 599))
                throw new TemporaryStatus(code, c.getHeaderField("Retry-After"));
            if (code != 200 && code != 206) throw new Fatal(STATUS + code);
            Info i = new Info();
            i.url = url;
            i.resource = resource(c.getURL());
            // Signed CDNs generate a new query on every trip through the original link. Pin the
            // exact probed URI for this attempt, retaining the final URI check on every response.
            if (c.getURL().getQuery() != null && !i.resource.equals(resource(new URL(url))))
                i.resolvedRequest = i.resource;
            i.insecure = "http".equalsIgnoreCase(c.getURL().getProtocol());
            String type = String.valueOf(c.getContentType());
            if (type.startsWith("text/html")) throw new Fatal(WEB_PAGE);
            if (code == 206) {
                long[] r = range(c.getHeaderField("Content-Range"));
                if (r != null) { i.size = r[1]; i.ranges = true; }
            } else {
                i.size = length(c.getHeaderField("Content-Length"));
            }
            String tag = c.getHeaderField("ETag");
            if (tag == null) tag = c.getHeaderField("Last-Modified");
            if (tag != null) i.tag = tag;
            i.name = name(c.getHeaderField("Content-Disposition"), c.getURL().getPath());
            cancellation.check();return i;
        } catch(IOException | RuntimeException e) {
            cancellation.cancellationFailure(e);throw e;
        } finally {
            cancellation.close(c);
        }
    }

    /** What to do with half a download when it is started again. */
    public enum Resume { RESUME, RESTART, CHANGED }

    /**
     * Decides whether saved progress may be continued. A different size or a different ETag / Last-Modified means the
     * file changed. Only an equal strong ETag proves byte-for-byte identity here. A weak ETag or a date alone
     * does not, so without a user-provided SHA-256 that will check the final file, start over.
     */
    public static Resume resume(long oldSize, long newSize, String oldTag, String newTag, boolean hasSha256) {
        if (oldSize != newSize) return Resume.CHANGED;
        boolean bothTagged = oldTag != null && newTag != null && !oldTag.isEmpty() && !newTag.isEmpty();
        if (bothTagged && !oldTag.equals(newTag)) return Resume.CHANGED;
        return hasSha256 || bothTagged && strongTag(oldTag) ? Resume.RESUME : Resume.RESTART;
    }

    /**
     * Strong ETags do not identify bytes across different resources (RFC 9110 section 8.8.1).
     * Older checkpoints did not save the final resource, so restart those unless a final expected
     * SHA-256 can prove the complete file. The original user-entered URL is not a resource identity.
     */
    public static Resume resume(long oldSize, long newSize, String oldTag, String newTag,
                                String oldResource, String newResource, boolean hasSha256) {
        Resume result = resume(oldSize, newSize, oldTag, newTag, hasSha256);
        if (result != Resume.RESUME || hasSha256) return result;
        if (oldResource == null || oldResource.isEmpty() || newResource == null || newResource.isEmpty())
            return Resume.RESTART;
        if (oldResource.equals(newResource)) return Resume.RESUME;
        // A refreshed query can also select different bytes. Never splice across queries.
        int query = oldResource.indexOf('?');
        if (query > 0 && query == newResource.indexOf('?')
                && oldResource.regionMatches(0, newResource, 0, query)) return Resume.RESTART;
        return Resume.CHANGED;
    }

    /** Fragments are not sent in HTTP requests; otherwise compare conservatively without DNS lookups. */
    static String resource(URL url) {
        String address = url.toExternalForm();
        int fragment = address.indexOf('#');
        return fragment < 0 ? address : address.substring(0, fragment);
    }

    /** A monotonic recovery budget shared by failed attempts; real new bytes start a new window. */
    public static final class Recovery {
        private final long limitMs;
        private long until = -1, bestBytes = -1;

        public Recovery(long limitMs) {
            if (limitMs <= 0) throw new IllegalArgumentException("Recovery window must be positive");
            this.limitMs = limitMs;
        }

        public long afterFailure(long nowMs, long received) {
            if (until < 0 || received > bestBytes) until = nowMs + limitMs;
            bestBytes = Math.max(bestBytes, received);
            return until;
        }
    }

    private static boolean strongTag(String tag) {
        return tag != null && tag.matches("\"[\\x21\\x23-\\x7e\\x80-\\xff]*\"");
    }

    /** Dates require additional freshness evidence to be strong; this downloader only sends strong ETags. */
    static boolean validator(String tag) {
        return strongTag(tag);
    }

    /** SHA-256 of the first {@code size} bytes of a file, lowercase hex. */
    public static String sha256(FileChannel in, long size) throws IOException {
        return sha256(in, size, new Cancellation());
    }

    public static String sha256(FileChannel in, long size, Cancellation cancellation) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            ByteBuffer buf = ByteBuffer.allocate((int)Math.max(1, Math.min(size, 1 << 17)));
            for (long pos = 0; pos < size; ) {
                cancellation.check();
                buf.clear();
                if (size - pos < buf.capacity()) buf.limit((int) (size - pos));
                int n = in.read(buf, pos);
                if (n <= 0) throw new IOException("file ended before its recorded length");
                pos += n;
                md.update(buf.array(),0,n);
            }
            byte[] digest=md.digest();
            char[] hex=new char[digest.length*2];
            for(int i=0;i<digest.length;i++){
                int value=digest[i]&255;
                hex[2*i]=Character.forDigit(value>>>4,16);
                hex[2*i+1]=Character.forDigit(value&15,16);
            }
            return new String(hex);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /** {first byte, total size, last byte} from "bytes a-b/total", or null. */
    static long[] range(String h) {
        if (h == null) return null;
        Matcher m = Pattern.compile("bytes (\\d+)-(\\d+)/(\\d+)").matcher(h.trim());
        if (!m.matches()) return null;
        try {
            long start = Long.parseLong(m.group(1)), end = Long.parseLong(m.group(2)), size = Long.parseLong(m.group(3));
            return start <= end && end < size ? new long[]{start, size, end} : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static long length(String h) {
        try {
            return h == null ? -1 : Long.parseLong(h.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static String name(String disposition, String path) {
        String n = null;
        if (disposition != null) {
            Matcher m = Pattern.compile("filename\\*?=(?:UTF-8'')?\"?([^\";]+)", Pattern.CASE_INSENSITIVE)
                    .matcher(disposition);
            if (m.find()) n = m.group(1);
        }
        if (n == null) n = path.substring(path.lastIndexOf('/') + 1);
        try {
            n = URLDecoder.decode(n.replace("+", "%2B"), "UTF-8");
        } catch (Exception ignored) { }
        n = n.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").trim();
        return n.length() == 0 ? "download.bin" : n;
    }

    // Size comes from a server header. Bound checkpoint memory before allocating arrays.
    static final int MAX_BLOCKS = 262144;
    private static boolean canSegment(Info i) {
        return i.ranges && i.size > 0 && i.size <= BLOCK * MAX_BLOCKS;
    }

    public enum Strategy {
        NO_RANGES, UNKNOWN_SIZE, TOO_LARGE, UNVERIFIED, STRONG_TAG, FINAL_HASH;
        public boolean resumable() { return this == STRONG_TAG || this == FINAL_HASH; }
    }

    public static Strategy strategy(Info info, boolean expectedSha256) {
        if (!info.ranges) return Strategy.NO_RANGES;
        if (info.size <= 0) return Strategy.UNKNOWN_SIZE;
        if (!canSegment(info)) return Strategy.TOO_LARGE;
        if (expectedSha256) return Strategy.FINAL_HASH;
        return validator(info.tag) ? Strategy.STRONG_TAG : Strategy.UNVERIFIED;
    }

    public static int workers(int requested, int remainingBlocks) {
        return Math.min(Math.max(0, remainingBlocks), Math.min(16, Math.max(1, requested)));
    }

    public static int blocks(Info i) {
        return canSegment(i) ? (int) (1 + (i.size - 1) / BLOCK) : 1;
    }

    // ---- one run ----

    private final Opener opener;
    private final Info info;
    private final FileChannel out;
    private final boolean ranged;
    private final boolean expectedSha256;
    private final String resource;
    /** Bytes already written in each block; persist this to resume. */
    public final AtomicLongArray done;
    public final AtomicLong received = new AtomicLong();
    private final AtomicInteger next = new AtomicInteger();
    private final Cancellation cancellation;
    private volatile String error;
    /** The run ended because the network kept failing, so waiting for it to return and resuming makes sense. */
    public volatile boolean networkLost;
    private final Pacer pacer=new Pacer();

    /** One monotonic schedule across workers. A new rate invalidates outstanding reservations. */
    static final class Pacer {
        private volatile int rate;
        private volatile long generation;
        private long next;
        synchronized void set(int value){
            if(value!=0&&(value<65536||value>128*1024*1024))throw new IllegalArgumentException();
            next=System.nanoTime();rate=value;generation++;
        }
        synchronized long reserve(long now,int bytes){
            if(rate==0)return now;
            if(next-now<0)next=now;
            next+=(bytes*1000000000L+rate-1)/rate;
            return next;
        }
        int chunk(int max){int current=rate;return current==0?max:Math.min(max,Math.max(4096,current/32));}
    }
    public void limitBytesPerSecond(int value){pacer.set(value);}
    private void throttle(int bytes)throws IOException{
        if(pacer.rate==0)return;
        long version=pacer.generation,until=pacer.reserve(System.nanoTime(),bytes);
        while(pacer.generation==version&&error==null){
            cancellation.check();
            long left=until-System.nanoTime();
            if(left<=0)return;
            try{Thread.sleep(Math.min(80,Math.max(1,left/1000000)));}
            catch(InterruptedException stop){Thread.currentThread().interrupt();throw new InterruptedIOException();}
        }
    }

    public Downloader(Opener opener, Info info, FileChannel out, long[] progress) throws IOException {
        this(opener, info, out, progress, new Cancellation());
    }

    public Downloader(Opener opener, Info info, FileChannel out, long[] progress, Cancellation cancellation) throws IOException {
        this(opener, info, out, progress, cancellation, false);
    }

    /** Unvalidated ranges are allowed only when the caller will verify an expected SHA-256 before reporting success. */
    public Downloader(Opener opener, Info info, FileChannel out, long[] progress, Cancellation cancellation,
                      boolean expectedSha256) throws IOException {
        this.opener = opener;
        this.info = info;
        this.out = out;
        this.cancellation = cancellation;
        this.expectedSha256 = expectedSha256;
        resource = info.resource == null || info.resource.isEmpty() ? resource(new URL(info.url)) : info.resource;
        // A restarted run can also retry internally. Without byte identity, use one complete response instead
        // of silently mixing blocks (or retries) from representations sharing a weak ETag.
        ranged = strategy(info, expectedSha256).resumable();
        done = new AtomicLongArray(ranged ? blocks(info) : 1);
        // The document can have been edited/truncated while paused. Validate every claimed block, not the sum.
        if (ranged && validProgress(info, progress, out.size()))
            for (int i = 0; i < progress.length; i++) {
                done.set(i, progress[i]);
                received.addAndGet(progress[i]);
            }
    }

    static boolean validProgress(Info info, long[] progress, long localSize) {
        if (!canSegment(info) || progress == null || progress.length != blocks(info)
                || localSize < 0 || localSize > info.size) return false;
        for (int b = 0; b < progress.length; b++) {
            long start = b * BLOCK, bytes = progress[b], limit = Math.min(BLOCK, info.size - start);
            if (bytes < 0 || bytes > limit || bytes > 0 && start + bytes > localSize) return false;
        }
        return true;
    }

    public void stop() { cancellation.stop(); }

    public boolean expiredRedirect(String failure) {
        return !expectedSha256 && info.resolvedRequest != null && (STATUS + 403).equals(failure);
    }

    private long blockSize(int b) { return Math.min(BLOCK, info.size - b * BLOCK); }

    /** Blocks until finished, stopped or failed. Returns null on success or stop, else the reason. */
    public String run(int threads) {
        List<Thread> list = new ArrayList<Thread>();
        int remaining = 0;
        for (int b = 0; b < done.length(); b++)
            if (!ranged || done.get(b) < blockSize(b)) remaining++;
        int count = workers(threads, remaining);
        for (int i = 0; i < count; i++) {
            Thread t = new Thread() {
                @Override public void run() { work(); }
            };
            list.add(t);
            t.start();
        }
        boolean interrupted = false;
        for (Thread t : list)
            while (t.isAlive()) try {
                t.join();
            } catch (InterruptedException e) {
                interrupted = true;
                stop();
            }
        if (interrupted) Thread.currentThread().interrupt();
        return error;
    }

    public boolean complete() {
        return !cancellation.isStopped() && error == null && (info.size < 0 || received.get() == info.size);
    }

    private void work() {
        for (int b; !cancellation.isStopped() && error == null && (b = next.getAndIncrement()) < done.length(); ) {
            int failures = 0;
            while (!cancellation.isStopped() && error == null && !(ranged && done.get(b) >= blockSize(b))) {
                long before = done.get(b);
                try {
                    fetch(b);
                    if (!ranged) break;
                } catch (Fatal e) {
                    error = e.getMessage();
                } catch (IOException e) {
                    if (cancellation.isStopped()) break;
                    if (done.get(b) > before && ranged) failures = 0;
                    if (String.valueOf(e.getMessage()).contains("ENOSPC")) error = NO_SPACE;
                    else if (!ranged) error = NO_RESUME;
                    else if (++failures >= 8) { networkLost = true; error = NETWORK + e.getClass().getSimpleName(); }
                    else pause(Math.min(failures * 1500, 8000));
                } catch (RuntimeException e) {
                    if(cancellation.isStopped())break;
                    error = INTERNAL + e.getClass().getSimpleName();
                }
            }
        }
    }

    private void pause(long ms) {
        for (long t = 0; t < ms && !cancellation.isStopped() && error == null; t += 200)
            try {
                Thread.sleep(200);
            } catch (InterruptedException e) {
                stop();
            }
    }

    private void fetch(int b) throws IOException {
        long start = ranged ? b * BLOCK + done.get(b) : -1;
        long end = ranged ? b * BLOCK + blockSize(b) - 1 : -1;
        String request = !expectedSha256 && info.resolvedRequest != null ? info.resolvedRequest : info.url;
        HttpURLConnection c = connect(opener, request, start, end, ranged ? info.tag : null, cancellation);
        try {
            cancellation.check();
            int code = c.getResponseCode();
            cancellation.check();
            if (code >= 500 || code == 429) throw new IOException("server " + code);
            if (ranged && code == 200) throw new Fatal(CHANGED);
            if (code != (ranged ? 206 : 200)) throw new Fatal(STATUS + code);
            // Recheck after every redirect chain. Rotating signed URLs may change the resource URI,
            // but only an expected final SHA-256 can safely prove identity across those requests.
            if (!expectedSha256 && !resource.equals(resource(c.getURL()))) throw new Fatal(CHANGED);
            String responseTag = c.getHeaderField("ETag");
            if (ranged && validator(info.tag) && responseTag != null && !info.tag.equals(responseTag))
                throw new Fatal(CHANGED);
            if ("text/html".equalsIgnoreCase(String.valueOf(c.getHeaderField("Content-Type")).split(";",2)[0].trim()))
                throw new Fatal(WEB_PAGE);
            long responseEnd = end;
            if (ranged) {
                long[] r = range(c.getHeaderField("Content-Range"));
                if (r == null || r[0] != start || r[1] != info.size || r[2] > end) throw new Fatal(CHANGED);
                responseEnd = r[2]; // A server may return a smaller valid range; fetch its remaining suffix next.
            }
            InputStream in = c.getInputStream();
            byte[] buf = new byte[1 << 17];
            long position = ranged ? start : 0;
            long left = ranged ? responseEnd - start + 1 : Long.MAX_VALUE;
            for (int n; left > 0 && !cancellation.isStopped() && error == null
                    && (n = in.read(buf, 0, pacer.chunk((int)Math.min(buf.length,left)))) >= 0; ) {
                if (n == 0) throw new IOException("read made no progress");
                if (!ranged && info.size >= 0 && n > info.size - position) throw new Fatal(CHANGED);
                throttle(n);
                cancellation.check();
                if(error!=null)return;
                ByteBuffer data = ByteBuffer.wrap(buf, 0, n);
                try {
                    while (data.hasRemaining()) {
                        int written = out.write(data, position);
                        if (written <= 0) throw new IOException("output made no progress");
                        position += written;
                    }
                } catch (IOException e) {
                    throw new Fatal(String.valueOf(e.getMessage()).contains("ENOSPC") ? NO_SPACE : CANNOT_WRITE);
                }
                left -= n;
                done.addAndGet(b, n);
                received.addAndGet(n);
            }
            cancellation.check();
            if (error == null && (ranged ? left > 0 : info.size >= 0 && received.get() < info.size))
                throw new IOException("connection closed early");
        } catch(IOException | RuntimeException e) {
            cancellation.cancellationFailure(e);throw e;
        } finally {
            cancellation.close(c);
        }
    }
}

