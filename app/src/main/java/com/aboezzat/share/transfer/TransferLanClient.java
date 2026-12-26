package com.aboezzat.share.transfer;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkInfo;
import java.net.InetAddress;
import java.net.SocketException;
import android.provider.OpenableColumns;

import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Sends SAF-selected files to a paired private-LAN AboAdam Share receiver.
 * Every manifest and chunk is AES-GCM authenticated; the invite secret never
 * travels in HTTP headers or URLs.
 */
public final class TransferLanClient {
    public static final class SourceFile {
        public final Uri uri;
        public final String relativePath;

        public SourceFile(Uri uri, String relativePath) {
            if (uri == null) throw new IllegalArgumentException("Missing file URI");
            this.uri = uri;
            this.relativePath = TransferPathPolicy.validateRelativePath(relativePath);
        }
    }

    public interface Listener {
        void onProgress(String relativePath, long fileBytes, long fileSize,
                        long totalSentBytes, long totalBytes);
        void onComplete(int fileCount, long totalBytes);
        void onError(String message);
    }

    private static final MediaType BINARY = MediaType.parse("application/octet-stream");
    private static final OkHttpClient HTTP = new OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .writeTimeout(180, TimeUnit.SECONDS)
            .callTimeout(0, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(true)
            .build();

    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private volatile okhttp3.Call activeCall;
    private volatile OkHttpClient transferHttp = HTTP;

    public void cancel() {
        cancelled.set(true);
        okhttp3.Call call = activeCall;
        if (call != null) call.cancel();
    }

    public void send(Context context, String invite, List<SourceFile> files,
                     String senderName, Listener listener) {
        if (context == null || files == null || files.isEmpty()) {
            throw new IllegalArgumentException("Select at least one file");
        }
        cancelled.set(false);
        Thread worker = new Thread(() -> {
            try {
                sendBlocking(context.getApplicationContext(), invite, files,
                        senderName == null ? "AboAdam device" : senderName, listener);
            } catch (Exception error) {
                if (listener != null && !cancelled.get()) {
                    listener.onError("فشل النقل: " + safeMessage(error));
                }
            }
        }, "AboAdamTransferSender");
        worker.setDaemon(true);
        worker.start();
    }

    private void sendBlocking(Context context, String invite, List<SourceFile> files,
                              String senderName, Listener listener) throws Exception {
        Invite target = Invite.parse(invite);
        // Do not pin sockets to Android's default Wi-Fi Network. A phone may
        // expose both an upstream wlan0 and a local hotspot ap0 interface.
        // Binding to wlan0 breaks connections to peers on the hotspot subnet;
        // let Android's routing table select the interface for target.host.
        transferHttp = createLanBoundClient(context, target.host);
        ContentResolver resolver = context.getContentResolver();
        ArrayList<TransferManifest.Entry> entries = new ArrayList<>();
        ArrayList<Long> sizes = new ArrayList<>();
        long totalBytes = 0L;

        for (SourceFile file : files) {
            checkCancelled();
            long size = querySize(resolver, file.uri);
            if (size < 0) size = countBytes(resolver, file.uri);
            if (Long.MAX_VALUE - totalBytes < size) throw new IOException("Transfer size overflow");
            totalBytes += size;
            if (totalBytes > TransferManifest.MAX_TOTAL_BYTES) throw new IOException("Transfer is too large");
            String digest;
            try (InputStream input = resolver.openInputStream(file.uri)) {
                if (input == null) throw new IOException("Cannot open selected file");
                digest = TransferPathPolicy.sha256(input);
            }
            entries.add(new TransferManifest.Entry(file.relativePath, size, digest));
            sizes.add(size);
        }

        TransferManifest manifest = TransferManifest.create(senderName, entries);
        JSONObject manifestJson = new JSONObject();
        manifestJson.put("version", manifest.getVersion());
        manifestJson.put("transferId", manifest.getTransferId());
        manifestJson.put("senderName", manifest.getSenderName());
        JSONArray array = new JSONArray();
        for (TransferManifest.Entry entry : manifest.getEntries()) {
            JSONObject item = new JSONObject();
            item.put("path", entry.getRelativePath());
            item.put("size", entry.getSizeBytes());
            item.put("sha256", entry.getSha256());
            array.put(item);
        }
        manifestJson.put("entries", array);
        byte[] manifestBytes = manifestJson.toString().getBytes(StandardCharsets.UTF_8);
        byte[] encryptedManifest = TransferCrypto.encryptChunk(target.secret,
                manifest.getTransferId(), "__manifest__.json", 0, manifestBytes);
        JSONObject manifestReply = post(target, "/v1/manifest/" + manifest.getTransferId(),
                encryptedManifest);
        if (!manifestReply.optBoolean("ok", false)) throw new IOException("Receiver rejected transfer manifest");

        long totalSent = 0L;
        for (int i = 0; i < files.size(); i++) {
            checkCancelled();
            SourceFile source = files.get(i);
            long fileSize = sizes.get(i);
            long offset = 0L;
            InputStream input = resolver.openInputStream(source.uri);
            if (input == null) throw new IOException("Cannot open selected file for sending");
            try {
                while (offset < fileSize) {
                    checkCancelled();
                    byte[] plain = readChunk(input, (int) Math.min(
                            TransferProtocol.CHUNK_SIZE_BYTES, fileSize - offset));
                    if (plain.length == 0) throw new IOException("Source file changed during transfer");
                    byte[] encrypted = TransferCrypto.encryptChunk(target.secret,
                            manifest.getTransferId(), source.relativePath, offset, plain);
                    String pathQuery = URLEncoder.encode(source.relativePath, "UTF-8");
                    JSONObject reply;
                    try {
                        reply = post(target, "/v1/chunk/" + manifest.getTransferId()
                                + "?path=" + pathQuery + "&offset=" + offset, encrypted);
                    } catch (HttpStatusException status) {
                        if (status.statusCode == 409 && status.body.has("nextOffset")) {
                            long resume = status.body.getLong("nextOffset");
                            if (resume < 0 || resume > fileSize
                                    || (resume != fileSize && resume % TransferProtocol.CHUNK_SIZE_BYTES != 0)) {
                                throw new IOException("Receiver returned an invalid resume offset");
                            }
                            input.close();
                            input = resolver.openInputStream(source.uri);
                            if (input == null) throw new IOException("Cannot reopen source file");
                            skipFully(input, resume);
                            offset = resume;
                            totalSent = recalculateCompletedBytes(sizes, i) + offset;
                            if (offset == fileSize && listener != null) {
                                listener.onProgress(source.relativePath, offset, fileSize, totalSent, totalBytes);
                            }
                            continue;
                        }
                        throw status;
                    }
                    long next = reply.getLong("nextOffset");
                    boolean receiverAlreadyComplete = reply.optBoolean("complete", false)
                            && next == fileSize && next != offset + plain.length;
                    if (next != offset + plain.length && !receiverAlreadyComplete) {
                        throw new IOException("Receiver acknowledged an unexpected offset");
                    }
                    offset = next;
                    totalSent = recalculateCompletedBytes(sizes, i) + offset;
                    if (listener != null) listener.onProgress(source.relativePath,
                            offset, fileSize, totalSent, totalBytes);
                }
            } finally {
                try { input.close(); } catch (IOException ignored) { }
            }
        }
        if (listener != null) listener.onComplete(files.size(), totalBytes);
    }

    private JSONObject post(Invite target, String path, byte[] payload) throws Exception {
        checkCancelled();
        String url = "http://" + target.host + ":" + target.port + path;
        Request request = new Request.Builder().url(url)
                .post(RequestBody.create(payload, BINARY))
                .header("Content-Type", "application/octet-stream")
                .header("Cache-Control", "no-store")
                .build();
        IOException lastConnectionError = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            checkCancelled();
            okhttp3.Call call = transferHttp.newCall(request);
            activeCall = call;
            try (Response response = call.execute()) {
                String text = response.body() == null ? "{}" : response.body().string();
                JSONObject json = new JSONObject(text);
                if (!response.isSuccessful()) throw new HttpStatusException(response.code(), json);
                return json;
            } catch (IOException error) {
                if (!isRetryableTransferFailure(error) || attempt == 2) throw error;
                lastConnectionError = error;
                try { Thread.sleep(500L * (attempt + 1)); }
                catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IOException("تم إيقاف محاولة الاتصال", interrupted);
                }
            } finally {
                activeCall = null;
            }
        }
        throw lastConnectionError == null ? new IOException("تعذّر الاتصال بجهاز الاستقبال") : lastConnectionError;
    }

    private static boolean isConnectFailure(IOException error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof java.net.ConnectException) return true;
            String message = current.getMessage();
            if (message != null && message.toLowerCase(Locale.ROOT).contains("failed to connect"))
                return true;
            current = current.getCause();
        }
        return false;
    }

    // A chunk is idempotent by transfer ID + file path + offset. If the receiver
    // stored it but its HTTP reply was lost, retrying returns 409 with nextOffset
    // and the caller resumes from the receiver's durable offset.
    private static boolean isRetryableTransferFailure(IOException error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof java.net.SocketTimeoutException
                    || current instanceof java.net.SocketException
                    || current instanceof java.io.EOFException
                    || current instanceof java.net.ConnectException) return true;
            String message = current.getMessage();
            if (message != null) {
                String lower = message.toLowerCase(Locale.ROOT);
                if (lower.contains("failed to connect") || lower.contains("connection reset")
                        || lower.contains("unexpected end of stream") || lower.contains("broken pipe")
                        || lower.contains("socket closed") || lower.contains("timed out")) return true;
            }
            current = current.getCause();
        }
        return false;
    }

    /**
     * Force transfer sockets through the active Wi-Fi LAN network. Without this,
     * Android may route private RFC1918 traffic into an enabled VPN and fail with
     * ECONNREFUSED/timeout even though both phones share the same hotspot.
     */
    private static OkHttpClient createLanBoundClient(Context context, String host) throws IOException {
        ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return HTTP;
        Network selected = null;
        Network active = cm.getActiveNetwork();
        Network[] networks = cm.getAllNetworks();
        if (active != null) {
            NetworkCapabilities caps = cm.getNetworkCapabilities(active);
            if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
                selected = active;
        }
        if (selected == null) {
            for (Network network : networks) {
                NetworkCapabilities caps = cm.getNetworkCapabilities(network);
                if (caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
                    selected = network;
                    break;
                }
            }
        }
        if (selected == null) return HTTP;
        final Network lan = selected;
        return HTTP.newBuilder()
                .socketFactory(lan.getSocketFactory())
                .dns(hostname -> {
                    try { return java.util.Arrays.asList(lan.getAllByName(hostname)); }
                    catch (Exception error) { throw new java.net.UnknownHostException(hostname); }
                })
                .build();
    }

    private static long querySize(ContentResolver resolver, Uri uri) {
        try (Cursor cursor = resolver.query(uri, new String[]{OpenableColumns.SIZE},
                null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int index = cursor.getColumnIndex(OpenableColumns.SIZE);
                if (index >= 0 && !cursor.isNull(index)) return cursor.getLong(index);
            }
        } catch (Exception ignored) { }
        return -1L;
    }

    private static long countBytes(ContentResolver resolver, Uri uri) throws IOException {
        long total = 0L;
        try (InputStream input = resolver.openInputStream(uri)) {
            if (input == null) throw new IOException("Cannot open selected file");
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > TransferManifest.MAX_TOTAL_BYTES) throw new IOException("File is too large");
            }
        }
        return total;
    }

    private static byte[] readChunk(InputStream input, int expected) throws IOException {
        byte[] result = new byte[expected];
        int offset = 0;
        while (offset < expected) {
            int count = input.read(result, offset, expected - offset);
            if (count < 0) break;
            offset += count;
        }
        if (offset == expected) return result;
        return java.util.Arrays.copyOf(result, offset);
    }

    private static void skipFully(InputStream input, long amount) throws IOException {
        long remaining = amount;
        while (remaining > 0) {
            long skipped = input.skip(remaining);
            if (skipped <= 0) {
                if (input.read() == -1) throw new IOException("Cannot resume source file");
                skipped = 1;
            }
            remaining -= skipped;
        }
    }

    private static long recalculateCompletedBytes(List<Long> sizes, int currentIndex) {
        long total = 0L;
        for (int i = 0; i < currentIndex; i++) total += sizes.get(i);
        return total;
    }

    private void checkCancelled() throws IOException {
        if (cancelled.get()) throw new IOException("Transfer cancelled");
    }

    private static String safeMessage(Exception error) {
        String message = error.getMessage();
        if (message == null || message.trim().isEmpty()) return error.getClass().getSimpleName();
        return message.length() > 120 ? message.substring(0, 120) : message;
    }

    private static final class Invite {
        final String host;
        final int port;
        final byte[] secret;

        Invite(String host, int port, byte[] secret) {
            this.host = host;
            this.port = port;
            this.secret = secret;
        }

        private static boolean isPrivateIpv4(String host) {
            if (host == null) return false;
            String[] parts = host.split("\\.", -1);
            if (parts.length != 4) return false;
            int[] octets = new int[4];
            try {
                for (int i = 0; i < 4; i++) {
                    if (parts[i].isEmpty() || !parts[i].matches("[0-9]{1,3}")) return false;
                    octets[i] = Integer.parseInt(parts[i]);
                    if (octets[i] < 0 || octets[i] > 255) return false;
                }
            } catch (NumberFormatException invalid) { return false; }
            return octets[0] == 10
                    || (octets[0] == 192 && octets[1] == 168)
                    || (octets[0] == 172 && octets[1] >= 16 && octets[1] <= 31);
        }

        static Invite parse(String value) throws Exception {
            Uri uri = Uri.parse(value == null ? "" : value.trim());
            if (!"aboadamshare".equals(uri.getScheme()) || !"pair".equals(uri.getHost())) {
                throw new IllegalArgumentException("رابط اقتران AboAdam Share غير صالح");
            }
            String host = uri.getQueryParameter("host");
            String portText = uri.getQueryParameter("port");
            String secretHex = uri.getQueryParameter("secret");
            if (!isPrivateIpv4(host)) {
                throw new IllegalArgumentException("عنوان الجهاز المرسل في الرمز ليس IPv4 صالحًا للشبكة المحلية: "
                        + (host == null ? "غير موجود" : host));
            }
            int port = Integer.parseInt(portText);
            if (port < 1 || port > 65535 || secretHex == null
                    || !secretHex.matches("(?i)^[0-9a-f]{64}$")) {
                throw new IllegalArgumentException("بيانات الاقتران غير مكتملة");
            }
            byte[] secret = new byte[32];
            for (int i = 0; i < secret.length; i++) {
                secret[i] = (byte) Integer.parseInt(secretHex.substring(i * 2, i * 2 + 2), 16);
            }
            return new Invite(host, port, secret);
        }
    }

    private static final class HttpStatusException extends IOException {
        final int statusCode;
        final JSONObject body;
        HttpStatusException(int statusCode, JSONObject body) {
            super("Receiver returned HTTP " + statusCode);
            this.statusCode = statusCode;
            this.body = body;
        }
    }
}
