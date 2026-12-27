package com.pally.floatinginst;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class DownloadCoreTest {

    @Test
    public void picksStrongEtagAndRejectsWeak() {
        assertEquals("\"v1\"", DownloadCore.pickValidator("\"v1\"", "yesterday"));
        assertEquals("yesterday", DownloadCore.pickValidator("W/\"v1\"", "yesterday"));
        assertEquals("last", DownloadCore.pickValidator("w/\"v1\"", "last"));
        assertNull(DownloadCore.pickValidator("W/\"v1\"", null));
        assertFalse(DownloadCore.isStrongEtag("W/\"v1\""));
        assertTrue(DownloadCore.isStrongEtag("\"v1\""));
    }

    @Test
    public void parsesAndRejectsContentRange() {
        DownloadCore.ContentRange cr = DownloadCore.parseContentRange("bytes 100-199/1000");
        assertNotNull(cr);
        assertEquals(100, cr.start);
        assertEquals(199, cr.end);
        assertEquals(1000, cr.total);

        DownloadCore.ContentRange unknown = DownloadCore.parseContentRange("bytes 0-99/*");
        assertNotNull(unknown);
        assertEquals(-1, unknown.total);
        assertNull(DownloadCore.parseContentRange("items 0-99/1000"));
        assertNull(DownloadCore.parseContentRange("bytes 100-99/1000"));
        assertNull(DownloadCore.parseContentRange("bytes 0-1000/1000"));
    }

    @Test
    public void resumesOnlyWithMatchingRangeAndValidator() throws Exception {
        final byte[] full = "ABCDEFGHIJ".getBytes(StandardCharsets.UTF_8);
        final AtomicReference<String> rangeSeen = new AtomicReference<>();
        try (TinyHttpServer server = new TinyHttpServer()) {
            server.route("/file", (path, headers, socket) -> {
                rangeSeen.set(headers.get("range"));
                if ("bytes=4-".equals(headers.get("range"))) {
                    Map<String, String> responseHeaders = new HashMap<>();
                    responseHeaders.put("ETag", "\"same\"");
                    responseHeaders.put("Content-Range", "bytes 4-9/10");
                    return HttpReply.of(206, responseHeaders, slice(full, 4, 6));
                }
                return HttpReply.of(200, Collections.singletonMap("ETag", "\"same\""), full);
            });
            server.start();

            File tmp = Files.createTempDirectory("download-core-test").toFile();
            File part = new File(tmp, "resume.part");
            Files.write(part.toPath(), "ABCD".getBytes(StandardCharsets.UTF_8));
            try {
                String url = server.url("/file");
                DownloadCore.Request req = new DownloadCore.Request(
                        url, part, "JUnit", null, true, "\"same\"", 10,
                        null, null, new DownloadCore.Control());
                DownloadCore.Result result = DownloadCore.execute(req);
                assertEquals(DownloadCore.Status.COMPLETE, result.status);
                assertEquals(10, result.downloadedBytes);
                assertEquals("bytes=4-", rangeSeen.get());
                assertEquals("ABCDEFGHIJ", readString(part));
            } finally {
                part.delete();
                tmp.delete();
            }
        }
    }

    @Test
    public void refusedOrMismatchedResumePreservesPartialForUserDecision() throws Exception {
        final byte[] full = "ABCDEFGHIJ".getBytes(StandardCharsets.UTF_8);
        try (TinyHttpServer server = new TinyHttpServer()) {
            server.route("/file", (path, headers, socket) ->
                    HttpReply.of(200, Collections.singletonMap("ETag", "\"same\""), full));
            server.start();

            File tmp = Files.createTempDirectory("download-core-choice").toFile();
            File part = new File(tmp, "resume.part");
            Files.write(part.toPath(), "ABCD".getBytes(StandardCharsets.UTF_8));
            try {
                DownloadCore.Request req = new DownloadCore.Request(
                        server.url("/file"), part, null, null, true, "\"same\"", 10,
                        null, null, new DownloadCore.Control());
                DownloadCore.Result result = DownloadCore.execute(req);
                assertEquals(DownloadCore.Status.NEED_CHOICE, result.status);
                assertEquals("ABCD", readString(part));
            } finally {
                part.delete();
                tmp.delete();
            }
        }
    }

    @Test
    public void cannotResumeWithoutValidatorAndKeepsPartial() throws Exception {
        File tmp = Files.createTempDirectory("download-core-novalidator").toFile();
        File part = new File(tmp, "resume.part");
        Files.write(part.toPath(), "partial".getBytes(StandardCharsets.UTF_8));
        try {
            DownloadCore.Result result = DownloadCore.execute(new DownloadCore.Request(
                    "http://127.0.0.1:1/file", part, null, null, true, null, -1,
                    null, null, new DownloadCore.Control()));
            assertEquals(DownloadCore.Status.NEED_CHOICE, result.status);
            assertEquals("partial", readString(part));
        } finally {
            part.delete();
            tmp.delete();
        }
    }

    @Test
    public void changedServerSizeRequiresUserDecision() throws Exception {
        final byte[] body = "UVWXYZ".getBytes(StandardCharsets.UTF_8);
        try (TinyHttpServer server = new TinyHttpServer()) {
            server.route("/file", (path, headers, socket) -> {
                Map<String, String> responseHeaders = new HashMap<>();
                responseHeaders.put("ETag", "\"v2\"");
                responseHeaders.put("Content-Range", "bytes 4-9/12");
                return HttpReply.of(206, responseHeaders, body);
            });
            server.start();

            File tmp = Files.createTempDirectory("download-core-size").toFile();
            File part = new File(tmp, "resume.part");
            Files.write(part.toPath(), "ABCD".getBytes(StandardCharsets.UTF_8));
            try {
                DownloadCore.Result result = DownloadCore.execute(new DownloadCore.Request(
                        server.url("/file"), part, null, null, true, "\"v1\"", 10,
                        null, null, new DownloadCore.Control()));
                assertEquals(DownloadCore.Status.NEED_CHOICE, result.status);
                assertEquals("ABCD", readString(part));
            } finally {
                part.delete();
                tmp.delete();
            }
        }
    }

    @Test
    public void followsRedirectsAndSendsCookiesAndReferer() throws Exception {
        final byte[] body = "OK".getBytes(StandardCharsets.UTF_8);
        final AtomicReference<String> cookieSeen = new AtomicReference<>();
        final AtomicReference<String> refererSeen = new AtomicReference<>();
        final AtomicReference<String> uaSeen = new AtomicReference<>();
        try (TinyHttpServer server = new TinyHttpServer()) {
            server.route("/redirect", (path, headers, socket) -> {
                Map<String, String> h = new HashMap<>();
                h.put("Location", "/final");
                return HttpReply.of(302, h, new byte[0]);
            });
            server.route("/final", (path, headers, socket) -> {
                cookieSeen.set(headers.get("cookie"));
                refererSeen.set(headers.get("referer"));
                uaSeen.set(headers.get("user-agent"));
                return HttpReply.of(200, Collections.singletonMap("ETag", "\"ok\""), body);
            });
            server.start();

            File tmp = Files.createTempDirectory("download-core-redirect").toFile();
            File part = new File(tmp, "file.part");
            try {
                DownloadCore.Result result = DownloadCore.execute(new DownloadCore.Request(
                        server.url("/redirect"), part, "JUnit-UA", "https://origin.test/page", false, null, -1,
                        u -> "sid=123", null, new DownloadCore.Control()));
                assertEquals(DownloadCore.Status.COMPLETE, result.status);
                assertEquals("OK", readString(part));
                assertEquals("sid=123", cookieSeen.get());
                assertEquals("https://origin.test/page", refererSeen.get());
                assertEquals("JUnit-UA", uaSeen.get());
            } finally {
                part.delete();
                tmp.delete();
            }
        }
    }

    @Test
    public void cancelDisconnectsAndDeletesPartialFile() throws Exception {
        final CountDownLatch firstChunk = new CountDownLatch(1);
        try (TinyHttpServer server = new TinyHttpServer()) {
            server.route("/slow", (path, headers, socket) -> HttpReply.slow(100000, firstChunk));
            server.start();

            File tmp = Files.createTempDirectory("download-core-cancel").toFile();
            File part = new File(tmp, "cancel.part");
            DownloadCore.Control control = new DownloadCore.Control();
            AtomicReference<DownloadCore.Result> resultRef = new AtomicReference<>();
            Thread t = new Thread(() -> resultRef.set(DownloadCore.execute(new DownloadCore.Request(
                    server.url("/slow"), part, null, null, false, null, -1,
                    null, null, control))));
            t.setDaemon(true);
            try {
                t.start();
                assertTrue(firstChunk.await(5, TimeUnit.SECONDS));
                control.requestCancel();
                t.join(5000L);
                assertTrue(!t.isAlive());
                assertNotNull(resultRef.get());
                assertEquals(DownloadCore.Status.CANCELLED, resultRef.get().status);
                assertFalse(part.exists());
            } finally {
                control.requestCancel();
                t.join(1000L);
                part.delete();
                tmp.delete();
            }
        }
    }

    @Test
    public void parallelRangesAreValidatedAndAssembledExactlyWithRelativeSpeedCheck() throws Exception {
        final byte[] payload = new byte[3 * 1024 * 1024];
        for (int i = 0; i < payload.length; i++) payload[i] = (byte) ((i * 31 + i / 17) & 0xff);
        final java.util.concurrent.atomic.AtomicInteger rangeRequests =
                new java.util.concurrent.atomic.AtomicInteger();
        try (TinyHttpServer server = new TinyHttpServer()) {
            server.route("/range", (path, headers, socket) -> {
                Map<String, String> response = new HashMap<>();
                response.put("ETag", "\"stable-file\"");
                response.put("Accept-Ranges", "bytes");
                response.put("Content-Type", "application/octet-stream");
                String range = headers.get("range");
                if (range == null) {
                    return HttpReply.throttled(200, response, payload, 8192, 3);
                }
                rangeRequests.incrementAndGet();
                String[] bounds = range.substring("bytes=".length()).split("-");
                int start = Integer.parseInt(bounds[0]);
                int end = Integer.parseInt(bounds[1]);
                response.put("Content-Range", "bytes " + start + "-" + end + "/" + payload.length);
                return HttpReply.throttled(206, response,
                        slice(payload, start, end - start + 1), 8192, 3);
            });
            server.start();

            File tmp = Files.createTempDirectory("download-core-parallel").toFile();
            File serialPart = new File(tmp, "serial.part");
            File parallelPart = new File(tmp, "parallel.part");
            try {
                long serialStart = System.nanoTime();
                DownloadCore.Result serial = DownloadCore.execute(new DownloadCore.Request(
                        server.url("/range"), serialPart, "JUnit", null, false, null, -1,
                        null, null, new DownloadCore.Control(), false));
                long serialMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - serialStart);
                assertEquals(DownloadCore.Status.COMPLETE, serial.status);
                assertTrue(java.util.Arrays.equals(payload, Files.readAllBytes(serialPart.toPath())));

                long parallelStart = System.nanoTime();
                DownloadCore.Result parallel = DownloadCore.execute(new DownloadCore.Request(
                        server.url("/range"), parallelPart, "JUnit", null, false, null, -1,
                        null, null, new DownloadCore.Control(), true));
                long parallelMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - parallelStart);
                assertEquals(DownloadCore.Status.COMPLETE, parallel.status);
                assertEquals(payload.length, parallel.downloadedBytes);
                assertTrue(java.util.Arrays.equals(payload, Files.readAllBytes(parallelPart.toPath())));
                assertEquals(3, rangeRequests.get());
                assertTrue("parallel " + parallelMs + "ms vs serial " + serialMs + "ms",
                        parallelMs < serialMs);
                System.out.println("CONTROLLED_RANGE_BENCH serialMs=" + serialMs + " parallelMs="
                        + parallelMs + " speedup=" + String.format(java.util.Locale.ROOT, "%.2f",
                        (double) serialMs / Math.max(1L, parallelMs)) + "x");
            } finally {
                serialPart.delete();
                parallelPart.delete();
                tmp.delete();
            }
        }
    }

    @Test
    public void rejectedRangeFallsBackToVerifiedSerialDownload() throws Exception {
        final byte[] payload = new byte[2 * 1024 * 1024];
        for (int i = 0; i < payload.length; i++) payload[i] = (byte) (i & 0xff);
        final java.util.concurrent.atomic.AtomicInteger rangeRequests =
                new java.util.concurrent.atomic.AtomicInteger();
        try (TinyHttpServer server = new TinyHttpServer()) {
            server.route("/misleading-range", (path, headers, socket) -> {
                Map<String, String> response = new HashMap<>();
                response.put("ETag", "\"stable-file\"");
                response.put("Accept-Ranges", "bytes");
                if (headers.get("range") != null) rangeRequests.incrementAndGet();
                return HttpReply.of(200, response, payload);
            });
            server.start();

            File tmp = Files.createTempDirectory("download-core-fallback").toFile();
            File part = new File(tmp, "fallback.part");
            try {
                DownloadCore.Result result = DownloadCore.execute(new DownloadCore.Request(
                        server.url("/misleading-range"), part, "JUnit", null, false, null, -1,
                        null, null, new DownloadCore.Control(), true));
                assertEquals(DownloadCore.Status.COMPLETE, result.status);
                assertTrue(rangeRequests.get() > 0);
                assertTrue(java.util.Arrays.equals(payload, Files.readAllBytes(part.toPath())));
            } finally {
                part.delete();
                tmp.delete();
            }
        }
    }

    @Test
    public void pausingParallelDownloadDiscardsUncommittedSegmentsSafely() throws Exception {
        final byte[] payload = new byte[3 * 1024 * 1024];
        final CountDownLatch firstChunk = new CountDownLatch(1);
        try (TinyHttpServer server = new TinyHttpServer()) {
            server.route("/slow-range", (path, headers, socket) -> {
                Map<String, String> response = new HashMap<>();
                response.put("ETag", "\"pause-safe\"");
                response.put("Accept-Ranges", "bytes");
                if (headers.get("range") == null) return HttpReply.of(200, response, payload);
                String[] bounds = headers.get("range").substring("bytes=".length()).split("-");
                int start = Integer.parseInt(bounds[0]);
                int end = Integer.parseInt(bounds[1]);
                response.put("Content-Range", "bytes " + start + "-" + end + "/" + payload.length);
                return HttpReply.slowRange(206, response,
                        slice(payload, start, end - start + 1), firstChunk);
            });
            server.start();

            File tmp = Files.createTempDirectory("download-core-pause-parallel").toFile();
            File part = new File(tmp, "pause.part");
            DownloadCore.Control control = new DownloadCore.Control();
            AtomicReference<DownloadCore.Result> resultRef = new AtomicReference<>();
            Thread worker = new Thread(() -> resultRef.set(DownloadCore.execute(new DownloadCore.Request(
                    server.url("/slow-range"), part, "JUnit", null, false, null, -1,
                    null, null, control, true))));
            worker.setDaemon(true);
            try {
                worker.start();
                assertTrue(firstChunk.await(5, TimeUnit.SECONDS));
                control.requestPause();
                worker.join(5000L);
                assertFalse(worker.isAlive());
                assertNotNull(resultRef.get());
                assertEquals(DownloadCore.Status.PAUSED, resultRef.get().status);
                assertFalse(part.exists());
                for (int i = 0; i < DownloadCore.MAX_PARALLEL_SEGMENTS; i++) {
                    assertFalse(new File(part.getPath() + ".seg" + i).exists());
                }
            } finally {
                control.requestCancel();
                worker.join(1000L);
                for (int i = 0; i < DownloadCore.MAX_PARALLEL_SEGMENTS; i++) {
                    new File(part.getPath() + ".seg" + i).delete();
                }
                part.delete();
                tmp.delete();
            }
        }
    }

    private static String readString(File file) throws IOException {
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
    }

    private static byte[] slice(byte[] source, int start, int length) {
        byte[] out = new byte[length];
        System.arraycopy(source, start, out, 0, length);
        return out;
    }

    private interface Responder {
        HttpReply respond(String path, Map<String, String> requestHeaders, Socket socket) throws Exception;
    }

    private static final class HttpReply {
        final int status;
        final Map<String, String> headers;
        final byte[] body;
        final int slowBytes;
        final CountDownLatch firstChunk;
        final int chunkSize;
        final int delayMs;

        private HttpReply(int status, Map<String, String> headers, byte[] body,
                          int slowBytes, CountDownLatch firstChunk, int chunkSize, int delayMs) {
            this.status = status;
            this.headers = headers;
            this.body = body;
            this.slowBytes = slowBytes;
            this.firstChunk = firstChunk;
            this.chunkSize = chunkSize;
            this.delayMs = delayMs;
        }

        static HttpReply of(int status, Map<String, String> headers, byte[] body) {
            return new HttpReply(status, new HashMap<>(headers), body, 0, null, 0, 0);
        }

        static HttpReply throttled(int status, Map<String, String> headers, byte[] body,
                                   int chunkSize, int delayMs) {
            return new HttpReply(status, new HashMap<>(headers), body, 0, null, chunkSize, delayMs);
        }

        static HttpReply slow(int contentLength, CountDownLatch firstChunk) {
            Map<String, String> headers = new HashMap<>();
            headers.put("ETag", "\"slow\"");
            headers.put("Content-Type", "application/octet-stream");
            return new HttpReply(200, headers, new byte[contentLength], 1024, firstChunk, 0, 0);
        }

        static HttpReply slowRange(int status, Map<String, String> headers, byte[] body,
                                   CountDownLatch firstChunk) {
            return new HttpReply(status, new HashMap<>(headers), body, 1024, firstChunk, 0, 0);
        }

        void write(Socket socket) throws IOException {
            OutputStream out = socket.getOutputStream();
            PrintWriter writer = new PrintWriter(new OutputStreamWriter(out, StandardCharsets.ISO_8859_1));
            String reason = status == 206 ? "Partial Content" : status == 302 ? "Found" : "OK";
            writer.print("HTTP/1.1 " + status + " " + reason + "\r\n");
            for (Map.Entry<String, String> h : headers.entrySet()) {
                writer.print(h.getKey() + ": " + h.getValue() + "\r\n");
            }
            writer.print("Content-Length: " + body.length + "\r\n");
            writer.print("Connection: close\r\n\r\n");
            writer.flush();
            if (slowBytes > 0) {
                out.write(body, 0, slowBytes);
                out.flush();
                firstChunk.countDown();
                try {
                    Thread.sleep(10_000L);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            } else if (chunkSize > 0) {
                for (int offset = 0; offset < body.length; offset += chunkSize) {
                    int length = Math.min(chunkSize, body.length - offset);
                    out.write(body, offset, length);
                    out.flush();
                    try { Thread.sleep(delayMs); }
                    catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
                }
            } else if (body.length > 0) {
                out.write(body);
                out.flush();
            }
        }
    }

    private static final class TinyHttpServer implements AutoCloseable {
        private final ServerSocket server;
        private final Map<String, Responder> routes = new HashMap<>();
        private final ExecutorService clients = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "download-test-http");
            t.setDaemon(true);
            return t;
        });
        private volatile boolean running;
        private Thread acceptThread;

        TinyHttpServer() throws IOException {
            server = new ServerSocket(0, 20, InetAddress.getByName("127.0.0.1"));
        }

        void route(String path, Responder responder) {
            routes.put(path, responder);
        }

        void start() {
            running = true;
            acceptThread = new Thread(() -> {
                while (running) {
                    try {
                        Socket socket = server.accept();
                        clients.execute(() -> handle(socket));
                    } catch (IOException e) {
                        if (running) throw new RuntimeException(e);
                    }
                }
            }, "download-test-accept");
            acceptThread.setDaemon(true);
            acceptThread.start();
        }

        String url(String path) {
            return "http://127.0.0.1:" + server.getLocalPort() + path;
        }

        private void handle(Socket socket) {
            try (Socket s = socket) {
                s.setSoTimeout(5000);
                BufferedReader reader = new BufferedReader(new java.io.InputStreamReader(
                        s.getInputStream(), StandardCharsets.ISO_8859_1));
                String requestLine = reader.readLine();
                if (requestLine == null) return;
                String[] parts = requestLine.split(" ");
                String path = parts.length > 1 ? parts[1] : "/";
                Map<String, String> headers = new HashMap<>();
                String line;
                while ((line = reader.readLine()) != null && !line.isEmpty()) {
                    int colon = line.indexOf(':');
                    if (colon > 0) {
                        headers.put(line.substring(0, colon).trim().toLowerCase(java.util.Locale.ROOT),
                                line.substring(colon + 1).trim());
                    }
                }
                Responder responder = routes.get(path);
                HttpReply reply = responder != null
                        ? responder.respond(path, headers, s)
                        : HttpReply.of(404, Collections.emptyMap(), new byte[0]);
                reply.write(s);
            } catch (Exception ignored) {
            }
        }

        @Override
        public void close() {
            running = false;
            try { server.close(); } catch (IOException ignored) { }
            clients.shutdownNow();
            if (acceptThread != null) {
                try { acceptThread.join(500L); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            }
        }
    }
}
