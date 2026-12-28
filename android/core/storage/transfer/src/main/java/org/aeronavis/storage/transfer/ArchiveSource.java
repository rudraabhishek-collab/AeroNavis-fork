package org.aeronavis.storage.transfer;

import java.io.*;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import javax.net.ssl.HttpsURLConnection;

import static org.aeronavis.storage.transfer.RegionTransfer.*;

@FunctionalInterface
public interface ArchiveSource {
    Response open(long offset, String validator, long expected) throws Failure;

    record Response(InputStream stream, long offset, String validator) implements AutoCloseable {
        @Override public void close() throws Failure {
            try { stream.close(); }
            catch (IOException e) { throw new Failure(Code.INTERRUPTED); }
        }
    }

    @FunctionalInterface
    interface LocalFile { InputStream open() throws IOException; }

    /** Supports a fresh ContentResolver stream on each attempt. */
    static ArchiveSource local(LocalFile file) {
        return (offset, validator, total) -> {
            try { return new Response(file.open(), 0, ""); }
            catch (IOException e) { throw new Failure(Code.INTERRUPTED); }
        };
    }

    static ArchiveSource https(URL url) {
        if (!"https".equals(url.getProtocol()) || url.getUserInfo() != null || url.getHost().isEmpty())
            throw new IllegalArgumentException("Expected HTTPS without user information");
        return (offset, validator, total) -> download(url, offset, validator, total);
    }

    private static Response download(URL url, long offset, String previous, long total) throws Failure {
        HttpsURLConnection connection;
        try { connection = (HttpsURLConnection) url.openConnection(); }
        catch (IOException e) { throw new Failure(Code.INTERRUPTED); }
        boolean handedOff = false;
        try {
            connection.setInstanceFollowRedirects(false);
            connection.setUseCaches(false);
            connection.setConnectTimeout(15000);
            connection.setReadTimeout(30000);
            connection.setRequestProperty("Accept-Encoding", "identity");
            if (offset > 0) connection.setRequestProperty("Range", "bytes=" + offset + "-");
            int status = connection.getResponseCode();
            String tag = connection.getHeaderField("ETag");
            String token = "";
            if (tag != null && tag.matches("\"[^\"\\s]*\"")) {
                // A validator belongs to one resource. Never serialize its URL or credentials.
                byte[] identity = (url.toExternalForm() + "\n" + tag).getBytes(StandardCharsets.UTF_8);
                token = Base64.getEncoder().encodeToString(sha256().digest(identity));
            }
            if (offset > 0 && (status == 416 || status == 206 && !token.equals(previous))) {
                connection.disconnect();
                return download(url, 0, "", total);
            }
            if (status == 200) offset = 0;
            else if (status != 206 || offset == 0 ||
                    !("bytes " + offset + "-" + (total - 1) + "/" + total)
                            .equals(connection.getHeaderField("Content-Range")))
                throw new Failure(Code.RESPONSE);
            long length = connection.getContentLengthLong();
            String encoding = connection.getContentEncoding();
            if (length >= 0 && length != total - offset ||
                    encoding != null && !"identity".equalsIgnoreCase(encoding))
                throw new Failure(Code.RESPONSE);
            InputStream stream = new FilterInputStream(connection.getInputStream()) {
                @Override public void close() throws IOException {
                    try { super.close(); } finally { connection.disconnect(); }
                }
            };
            handedOff = true;
            return new Response(stream, offset, token);
        } catch (IOException e) {
            throw new Failure(Code.INTERRUPTED);
        } finally {
            if (!handedOff) connection.disconnect();
        }
    }

    static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }
}
