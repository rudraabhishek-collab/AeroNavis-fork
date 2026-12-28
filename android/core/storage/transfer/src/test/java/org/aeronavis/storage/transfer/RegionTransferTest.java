package org.aeronavis.storage.transfer;

import org.junit.*;
import org.junit.rules.TemporaryFolder;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.security.cert.Certificate;
import java.util.*;
import java.util.zip.*;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.aeronavis.storage.transfer.RegionTransfer.*;
import static org.junit.Assert.*;

public class RegionTransferTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();
    private Path root, active, work;
    private byte[] pilot;
    private RegionTransfer worker;
    private final List<Progress> updates = new ArrayList<>();

    @Before public void setup() throws Exception {
        root = temp.newFolder("private").toPath();
        active = Files.writeString(temp.newFile("active").toPath(), "previous region");
        work = root.resolve("in-del-pragati-v1/2026.12.24");
        try (InputStream in = getClass().getResourceAsStream("/pilot.zip")) {
            pilot = in.readAllBytes();
        }
        worker = new RegionTransfer(root, RegionTransferTest::verify);
    }

    @After public void checkActive() throws IOException {
        assertEquals("previous region", Files.readString(active));
        assertFalse(Files.exists(work.resolve("unpack")));
    }

    private static String sign(byte[] raw) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec("test-only-signing-secret".getBytes(UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(raw));
        } catch (GeneralSecurityException e) { throw new AssertionError(e); }
    }

    private static boolean verify(String keyId, byte[] raw, String signature) {
        return "test-fixture-key-1".equals(keyId) && sign(raw).equals(signature);
    }

    private Request request(long length, long floor) {
        return new Request("in-del-pragati-v1", "2026.12.24", length, 552, floor);
    }

    private Staged stage(ArchiveSource source) throws Failure {
        return worker.stage(request(pilot.length, 0), source, () -> false, updates::add);
    }

    private ArchiveSource local(byte[] data) {
        return ArchiveSource.local(() -> new ByteArrayInputStream(data));
    }

    @Test public void importsBuilderPackAndKeepsAttribution() throws Exception {
        Staged staged = stage(local(pilot));
        assertEquals(1, staged.releaseSequence());
        assertTrue(Files.readString(staged.directory().resolve("ATTRIBUTION.txt")).contains("ODbL"));
        assertTrue(Files.exists(staged.directory().resolve("manifest.sig")));
        assertFalse(Files.exists(work.resolve("archive.part")));
        assertEquals(Code.BUSY, assertThrows(Failure.class, () -> stage(local(pilot))).code);
    }

    private byte[] modify(String key, String replacement, boolean resign) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        String signature = null;
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(pilot));
             ZipOutputStream out = new ZipOutputStream(bytes)) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) {
                String name = e.getName();
                byte[] data = in.readAllBytes();
                if (name.equals("manifest.json") && resign) {
                    data = new String(data, UTF_8).replace(key, replacement).getBytes(UTF_8);
                    signature = sign(data);
                } else if (name.equals("manifest.sig") && resign) data = signature.getBytes(UTF_8);
                else if (name.equals(key)) data = replacement.getBytes(UTF_8);
                out.putNextEntry(new ZipEntry(name));
                out.write(data);
            }
            if (key.startsWith("..")) out.putNextEntry(new ZipEntry(key));
        }
        return bytes.toByteArray();
    }

    private void rejected(byte[] data, Code expected) {
        Failure failure = assertThrows(Failure.class, () -> worker.stage(request(data.length, 0),
                local(data), () -> false, updates::add));
        assertEquals(expected, failure.code);
        assertFalse(Files.exists(work.resolve("verified")));
        assertFalse(Files.exists(work.resolve("archive.part")));
    }

    @Test public void rejectsCorruptionOversizeAndTraversal() throws Exception {
        rejected(modify("manifest.sig", "wrong", false), Code.SIGNATURE);
        rejected(modify("ATTRIBUTION.txt", "x".repeat(69), false), Code.DIGEST);
        rejected(modify("ATTRIBUTION.txt", "x".repeat(100000), false), Code.SIZE);
        rejected(modify("../../../../active", "", false), Code.ARCHIVE);
        rejected(modify("ATTRIBUTION.txt", "../../../../active", true), Code.ARCHIVE);
        rejected(new byte[]{1, 2, 3}, Code.ARCHIVE);
    }

    @Test public void rejectsIncompatibleOrOldRelease() throws Exception {
        rejected(modify("1.0.0", "2.0.0", true), Code.INCOMPATIBLE);
        rejected(modify("0.1.0", "0.2.0", true), Code.INCOMPATIBLE);
        rejected(modify("synthetic-car-graph-v1", "unknown", true), Code.INCOMPATIBLE);
        assertEquals(Code.RELEASE, assertThrows(Failure.class, () -> worker.stage(
                request(pilot.length, 1), local(pilot), () -> false, updates::add)).code);
    }

    @Test public void spaceCancellationAndTransportLimit() throws Exception {
        worker = new RegionTransfer(root, RegionTransferTest::verify,
                () -> pilot.length + 551 + PackVerifier.OVERHEAD);
        assertEquals(Code.SPACE, assertThrows(Failure.class, () -> stage(local(pilot))).code);
        worker = new RegionTransfer(root, RegionTransferTest::verify);
        assertEquals(Code.CANCELLED, assertThrows(Failure.class, () -> worker.stage(
                request(pilot.length, 0), local(pilot), () -> !updates.isEmpty(), updates::add)).code);
        assertFalse(Files.exists(work.resolve("checkpoint")));
        assertFalse(Files.exists(work.resolve("archive.part")));
        assertEquals(Code.SIZE, assertThrows(Failure.class,
                () -> stage(local(Arrays.copyOf(pilot, pilot.length + 1)))).code);
    }

    private final List<String> ranges = new ArrayList<>();
    private String etag = "\"first\"";
    private boolean interrupt = true;
    private boolean badRange;

    private ArchiveSource server() throws Exception {
        return ArchiveSource.https(new URL(null, "https://example.invalid/pilot?token=private",
                new URLStreamHandler() {
                    @Override protected URLConnection openConnection(URL url) {
                        return new HttpsURLConnection(url) {
                            int start;
                            @Override public int getResponseCode() {
                                String range = getRequestProperty("Range");
                                ranges.add(range);
                                if (range == null) return 200;
                                start = Integer.parseInt(range.substring(6, range.length() - 1));
                                return 206;
                            }
                            @Override public String getHeaderField(String name) {
                                if ("ETag".equals(name)) return etag;
                                if ("Content-Range".equals(name)) return badRange ? "invalid" :
                                        "bytes " + start + "-" + (pilot.length - 1) + "/" + pilot.length;
                                return null;
                            }
                            @Override public InputStream getInputStream() {
                                int end = interrupt ? 731 : pilot.length;
                                interrupt = false;
                                return new ByteArrayInputStream(pilot, start, end - start);
                            }
                            @Override public void connect() {}
                            @Override public void disconnect() {}
                            @Override public boolean usingProxy() { return false; }
                            @Override public String getCipherSuite() { return null; }
                            @Override public Certificate[] getLocalCertificates() { return null; }
                            @Override public Certificate[] getServerCertificates() { return null; }
                        };
                    }
                }));
    }

    private void pause(ArchiveSource source) throws Exception {
        assertEquals(Code.INTERRUPTED, assertThrows(Failure.class, () -> stage(source)).code);
        assertEquals(731, Files.size(work.resolve("archive.part")));
        assertEquals(731, updates.get(updates.size() - 1).received());
        assertFalse(new String(Files.readAllBytes(work.resolve("checkpoint")), UTF_8).contains("private"));
        worker = new RegionTransfer(root, RegionTransferTest::verify);
    }

    @Test public void resumesAfterRestart() throws Exception {
        ArchiveSource source = server();
        pause(source);
        stage(source);
        assertEquals(Arrays.asList(null, "bytes=731-"), ranges);
    }

    @Test public void reconcilesShorterFile() throws Exception {
        ArchiveSource source = server();
        pause(source);
        try (RandomAccessFile file = new RandomAccessFile(work.resolve("archive.part").toFile(), "rw")) {
            file.setLength(450);
        }
        stage(source);
        assertEquals("bytes=450-", ranges.get(1));
    }

    @Test public void changedValidatorRestarts() throws Exception {
        ArchiveSource source = server();
        pause(source);
        etag = "\"second\"";
        stage(source);
        assertEquals(Arrays.asList(null, "bytes=731-", null), ranges);
    }

    @Test public void malformedRangeNeverAppends() throws Exception {
        ArchiveSource source = server();
        pause(source);
        badRange = true;
        assertEquals(Code.RESPONSE, assertThrows(Failure.class, () -> stage(source)).code);
        assertFalse(Files.exists(work.resolve("verified")));
    }

    @Test public void refusesLinksAndCleansOrphanedExpansion() throws Exception {
        Files.createDirectories(work.resolve("unpack"));
        Files.createSymbolicLink(work.resolve("archive.part"), active);
        assertEquals(Code.STORAGE, assertThrows(Failure.class, () -> stage(local(pilot))).code);
        Files.delete(work.resolve("archive.part"));
        Files.createSymbolicLink(work.resolve("unpack/stale"), active);
        Files.writeString(work.resolve("checkpoint.tmp"), "torn");
        stage(local(pilot));
        assertFalse(Files.exists(work.resolve("checkpoint.tmp")));
    }

    @Test public void ignoresUncommittedTailAfterCrash() throws Exception {
        ArchiveSource source = server();
        pause(source);
        Files.writeString(work.resolve("archive.part"), "unsynced bytes", StandardOpenOption.APPEND);
        stage(source);
        assertEquals("bytes=731-", ranges.get(1));
    }

    @Test public void weakValidatorForcesFullRetry() throws Exception {
        ArchiveSource source = server();
        etag = "W/\"first\"";
        pause(source);
        stage(source);
        assertEquals(Arrays.asList(null, null), ranges);
    }
}
