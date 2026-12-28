package org.aeronavis.storage.transfer;

import com.google.gson.*;
import com.google.gson.stream.JsonReader;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.zip.*;

import static org.aeronavis.storage.transfer.RegionTransfer.*;

final class PackVerifier {
    static final long OVERHEAD = 1024 * 1024;
    // The #23 synthetic format has a closed file inventory. Never resolve a ZIP-supplied path.
    private static final Map<String, String> FILES = new LinkedHashMap<>();
    static {
        FILES.put("tiles", "tiles/region_tiles.json");
        FILES.put("style", "style/style.json");
        FILES.put("glyphs", "glyphs/NotoSans-Regular.pbf");
        FILES.put("sprites", "sprites/sprites.json");
        FILES.put("graph", "routing/car_graph.json");
        FILES.put("name_index", "search/names.json");
        FILES.put("car_profile", "routing/car_profile.json");
        FILES.put("maneuver_text", "routing/maneuvers_en.json");
        FILES.put("license_credits", "ATTRIBUTION.txt");
    }

    // Current Android versionName. Compare numeric components, not strings.
    private static boolean supports(String minimum) {
        if (!minimum.matches("[0-9]+\\.[0-9]+\\.[0-9]+")) return false;
        String[] parts = minimum.split("\\.");
        int[] current = {0, 1, 0};
        for (int i = 0; i < current.length; i++) {
            int required = Integer.parseInt(parts[i]);
            if (required != current[i]) return required < current[i];
        }
        return true;
    }

    static long extract(Path archive, Path output, Request req, SignatureVerifier verifier,
                        BooleanSupplier cancelled) throws Failure, IOException {
        try (ZipFile zip = new ZipFile(archive.toFile())) {
            Set<String> expected = new HashSet<>(FILES.values());
            expected.add("manifest.json");
            expected.add("manifest.sig");
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry e = entries.nextElement();
                if (!expected.remove(e.getName()) || e.isDirectory()) throw new Failure(Code.ARCHIVE);
            }
            if (!expected.isEmpty()) throw new Failure(Code.ARCHIVE);

            byte[] raw = smallFile(zip, "manifest.json", 256 * 1024);
            byte[] sig = smallFile(zip, "manifest.sig", 8192);
            JsonReader reader = new JsonReader(new StringReader(new String(raw, StandardCharsets.UTF_8)));
            reader.setStrictness(Strictness.STRICT);
            JsonObject manifest = JsonParser.parseReader(reader).getAsJsonObject();
            if (reader.peek() != com.google.gson.stream.JsonToken.END_DOCUMENT)
                throw new Failure(Code.ARCHIVE);
            if (!verifier.verify(text(manifest, "signing_key_id"), raw,
                    new String(sig, StandardCharsets.UTF_8).trim())) throw new Failure(Code.SIGNATURE);
            if (!"1.0.0".equals(text(manifest, "schema_version"))
                    || !"synthetic-car-graph-v1".equals(text(manifest, "graph_format"))
                    || !req.region().equals(text(manifest, "region_id"))
                    || !req.version().equals(text(manifest, "version"))
                    || !supports(text(manifest, "minimum_app_version")))
                throw new Failure(Code.INCOMPATIBLE);
            long release = number(manifest, "release_sequence");
            if (release <= req.installedSequence()) throw new Failure(Code.RELEASE);
            long remaining = number(manifest, "expanded_size_bytes");
            if (remaining > req.expansionLimit()) throw new Failure(Code.SIZE);
            JsonObject assets = manifest.getAsJsonObject("assets");
            if (assets == null || !assets.keySet().equals(FILES.keySet())) throw new Failure(Code.ARCHIVE);
            for (Map.Entry<String, String> file : FILES.entrySet()) {
                check(cancelled);
                JsonObject asset = assets.get(file.getKey()).getAsJsonObject();
                String path = file.getValue();
                if (!path.equals(text(asset, "path"))) throw new Failure(Code.ARCHIVE);
                long size = number(asset, "bytes");
                if (size > remaining) throw new Failure(Code.SIZE);
                remaining -= size;
                Path target = output.resolve(path);
                Files.createDirectories(target.getParent());
                try (OutputStream out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW)) {
                    byte[] digest = stream(zip, path, size, out, cancelled);
                    StringBuilder hex = new StringBuilder();
                    for (byte b : digest) hex.append(String.format(Locale.ROOT, "%02x", b));
                    if (!hex.toString().equals(text(asset, "sha256"))) throw new Failure(Code.DIGEST);
                }
            }
            if (remaining != 0) throw new Failure(Code.SIZE);
            Files.write(output.resolve("manifest.json"), raw);
            Files.write(output.resolve("manifest.sig"), sig);
            return release;
        } catch (ZipException | EOFException | JsonParseException | IllegalArgumentException |
                 IllegalStateException | ClassCastException badPack) {
            throw new Failure(Code.ARCHIVE);
        }
    }

    private static String text(JsonObject object, String name) throws Failure {
        JsonElement item = object.get(name);
        if (item == null || !item.isJsonPrimitive() || !item.getAsJsonPrimitive().isString())
            throw new Failure(Code.ARCHIVE);
        return item.getAsString();
    }

    private static long number(JsonObject object, String name) throws Failure {
        JsonElement item = object.get(name);
        if (item == null || !item.isJsonPrimitive() || !item.getAsJsonPrimitive().isNumber()
                || !item.getAsString().matches("[1-9][0-9]*")) throw new Failure(Code.SIZE);
        return item.getAsLong();
    }

    private static byte[] smallFile(ZipFile zip, String name, int max) throws IOException, Failure {
        long size = zip.getEntry(name).getSize();
        if (size <= 0 || size > max) throw new Failure(Code.SIZE);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        stream(zip, name, size, out, () -> false);
        return out.toByteArray();
    }

    private static byte[] stream(ZipFile zip, String name, long size, OutputStream out,
                                 BooleanSupplier cancelled) throws IOException, Failure {
        ZipEntry entry = zip.getEntry(name);
        if (entry.getSize() != size) throw new Failure(Code.SIZE);
        MessageDigest digest = ArchiveSource.sha256();
        byte[] buf = new byte[65536];
        try (InputStream in = zip.getInputStream(entry)) {
            int n;
            while ((n = in.read(buf)) != -1) {
                check(cancelled);
                if (n > size) throw new Failure(Code.SIZE);
                out.write(buf, 0, n);
                digest.update(buf, 0, n);
                size -= n;
            }
        }
        if (size != 0) throw new Failure(Code.SIZE);
        return digest.digest();
    }
}
