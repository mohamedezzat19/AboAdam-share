package com.aboezzat.share.transfer;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Private-LAN receiver for encrypted AboAdam Share transfers.
 *
 * It binds to a private Wi-Fi IPv4 address (never 0.0.0.0), accepts only
 * AES-GCM authenticated manifests/chunks, and stores incomplete files under
 * the app-private files directory. The invite secret must be shared by QR or
 * another trusted out-of-band method.
 */
public final class TransferLanServer implements AutoCloseable {
    // Browser uploads use the same local Wi-Fi receiver and are indexed as received files.
    public interface Listener {
        void onStarted(String host, int port, String invitePayload);
        void onProgress(String relativePath, long receivedBytes, long totalBytes, boolean complete);
        void onError(String message);
    }

    private static final int MAX_HEADER_BYTES = 16 * 1024;
    private static final int MAX_MANIFEST_BYTES = 64 * 1024;
    private static final int MAX_ENCRYPTED_CHUNK_BYTES = TransferProtocol.CHUNK_SIZE_BYTES + 64;
    private final Context context;
    private final File privateRoot;
    private final Listener listener;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Map<String, Session> sessions = new HashMap<>();
    private final ExecutorService workers = Executors.newFixedThreadPool(2);
    private volatile ServerSocket serverSocket;
    private volatile byte[] pairingSecret;
    private volatile String host = "";
    private volatile int port;

    private static final class Session {
        final TransferManifest manifest;
        final Map<String, TransferFileAssembler> files = new HashMap<>();
        Session(TransferManifest manifest) { this.manifest = manifest; }
    }

    public TransferLanServer(Context context, Listener listener) {
        if (context == null) throw new IllegalArgumentException("Context is required");
        this.context = context.getApplicationContext();
        this.privateRoot = new File(context.getFilesDir(), "received-transfers");
        this.listener = listener;
    }

    public synchronized void start() throws IOException {
        if (running.get()) return;
        String localIp = findPrivateWifiIpv4();
        if (localIp == null) throw new IOException("اتصل بشبكة Wi‑Fi محلية أولاً");
        byte[] secret = TransferCrypto.newPairingSecret();
        // Listen on every local interface. The advertised host remains the selected
        // Wi-Fi IPv4 address, but binding only to that address can leave the receiver
        // unreachable after Android switches between Wi-Fi/hotspot interfaces.
        ServerSocket socket = new ServerSocket();
        socket.setReuseAddress(true);
        socket.bind(new InetSocketAddress(0), 16);
        this.pairingSecret = secret;
        this.host = localIp;
        this.port = socket.getLocalPort();
        this.serverSocket = socket;
        running.set(true);
        String invite = "aboadamshare://pair?host=" + host + "&port=" + port
                + "&secret=" + toHex(secret) + "&version=" + TransferProtocol.VERSION;
        if (listener != null) listener.onStarted(host, port, invite);
        Thread acceptThread = new Thread(this::acceptLoop, "AboAdamTransferAccept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    public boolean isRunning() { return running.get(); }
    public String getHost() { return host; }
    public int getPort() { return port; }

    private void acceptLoop() {
        while (running.get()) {
            try {
                Socket client = serverSocket.accept();
                client.setSoTimeout(180000); // tolerate temporary Wi-Fi stalls during large file chunks
                workers.execute(() -> handleClient(client));
            } catch (IOException error) {
                if (running.get() && listener != null) listener.onError("تعذّر استقبال اتصال النقل");
            } catch (RuntimeException rejected) {
                if (running.get() && listener != null) listener.onError("عدد اتصالات النقل أكبر من المسموح");
            }
        }
    }

    private void handleClient(Socket socket) {
        String diagnosticStage = "HTTP_REQUEST";
        try (Socket client = socket;
             InputStream input = new BufferedInputStream(client.getInputStream());
             BufferedOutputStream output = new BufferedOutputStream(client.getOutputStream())) {
            String requestLine = readLine(input, 8192);
            if (requestLine == null) return;
            String[] request = requestLine.split(" ");
            if (request.length != 3 || !request[2].startsWith("HTTP/1.")) {
                respond(output, 405, "{\"error\":\"method_not_allowed\"}");
                return;
            }
            if ("GET".equals(request[0])) {
                URI browserUri = new URI(request[1]);
                if ("/pair".equals(browserUri.getPath())) {
                    Map<String, String> query = parseQuery(browserUri.getRawQuery());
                    String invite = query.get("invite");
                    if (invite == null || !invite.startsWith("aboadamshare://pair?")) {
                        respondHtml(output, 400, "<h2>رمز الاقتران غير صالح</h2>");
                    } else {
                        Uri inviteUri = Uri.parse(invite);
                        String secret = inviteUri.getQueryParameter("secret");
                        if (!PairingInviteValidator.isValid(invite)) {
                            respondHtml(output, 400, "<h2>رمز الاقتران غير صالح أو منتهي الصلاحية</h2>");
                            return;
                        }
                        String safeInvite = escapeHtml(invite);
                        String latestApkUrl = "https://github.com/mohamedezzat19/AboAdam-share/releases/latest/download/app-release.apk";
                        String appIntent = "intent://pair" + inviteUri.getEncodedQuery()
                                + "#Intent;scheme=aboadamshare;package=com.aboezzat.share;S.browser_fallback_url="
                                + Uri.encode(latestApkUrl) + ";end";
                        String safeAppIntent = escapeHtml(appIntent);
                        String safeLatestApk = escapeHtml(latestApkUrl);
                        String safeKey = escapeHtml(secret);
                        String html = "<!doctype html><html lang='ar' dir='rtl'><meta charset='utf-8'>"
                                + "<meta name='viewport' content='width=device-width,initial-scale=1,maximum-scale=1'>"
                                + "<title>AboAdam Share • مشاركة الملفات</title><style>"
                                + "*{box-sizing:border-box}body{margin:0;padding:24px 16px;background:radial-gradient(ellipse at top,#203b63 0,#101827 58%,#0b1220 100%);color:#f8fafc;font:16px system-ui,-apple-system,sans-serif;min-height:100vh}"
                                + "main{max-width:520px;margin:0 auto}.brand{display:flex;align-items:center;gap:12px;margin:8px 0 22px}.mark{width:48px;height:48px;border-radius:15px;background:linear-gradient(145deg,#ef4444,#b91c1c);display:grid;place-items:center;font-weight:900;font-size:20px;box-shadow:0 8px 24px #b91c1c55}h1{font-size:23px;margin:0;letter-spacing:.2px}.tag{color:#a9bad1;font-size:13px;margin-top:4px}.hero{padding:20px;border:1px solid #314663;border-radius:22px;background:linear-gradient(145deg,#1c2d47,#142238);box-shadow:0 18px 45px #0004}h2{font-size:19px;margin:0 0 8px}.intro{color:#bdcbe0;line-height:1.8;font-size:14px;margin:0 0 18px}.drop{display:block;border:1.5px dashed #54749c;border-radius:17px;padding:22px 14px;text-align:center;background:#0f1b2e;color:#dce8f8} .drop strong{display:block;font-size:15px;margin-bottom:6px}.drop span{font-size:12px;color:#9fb2cc}input{display:block;width:100%;margin-top:14px;color:#dce8f8;font:14px system-ui}button,.pick{display:block;width:100%;border:0;border-radius:14px;padding:15px;margin-top:14px;font:700 15px system-ui;text-align:center;text-decoration:none;cursor:pointer}.primary{background:linear-gradient(100deg,#ef4444,#c02626);color:#fff;box-shadow:0 8px 22px #dc262644}.pick{background:#243a58;color:#e8f0fb;border:1px solid #3b5578}button:disabled{opacity:.55;cursor:wait}#status{margin:16px 0 0;padding:12px;border-radius:12px;background:#0e1a2b;color:#9edcf5;font-size:13px;line-height:1.7;min-height:44px}.note{color:#91a5bf;font-size:12px;line-height:1.7;text-align:center;margin:16px 4px 0}.secure{display:flex;justify-content:center;gap:7px;align-items:center;color:#83d7bd;font-size:12px;margin-top:16px}"
                                + "</style><main><header class='brand'><div class='mark'>A</div><div><h1>AboAdam Share</h1><div class='tag'>نقل ملفات سريع عبر الشبكة المحلية</div></div></header>"
                                + "<section class='hero'><h2>إرسال ملفات إلى هذا الجهاز</h2>"
                                + "<p class='intro'>اختر الصور أو الفيديوهات أو المستندات أو أي ملفات من هاتفك، وسيتم إرسالها مباشرة إلى الجهاز المتصل بنفس شبكة Wi-Fi.</p>"
                                + "<label class='drop'><strong>اختر الملفات التي تريد إرسالها</strong><span>يمكنك تحديد أكثر من ملف في المرة الواحدة</span><input id='files' type='file' multiple></label><button class='primary' id='send'>إرسال الملفات الآن</button>"
                                + "<p id='status'>لم يتم اختيار ملفات بعد. اختر الملفات للبدء.</p></section><p class='secure'>● اتصال محلي مباشر • لا يتم رفع ملفاتك إلى الإنترنت</p>"
                                + "<section class='card'><h3>تطبيق AboAdam Share</h3>"
                                + "<p>اضغط لفتح التطبيق إذا كان مثبتًا. إذا لم يكن موجودًا، سيُفتح تنزيل أحدث إصدار متاح تلقائيًا.</p>"
                                + "<a class='pick' href='" + safeAppIntent + "'>فتح التطبيق / تحميل أحدث نسخة</a>"
                                + "<p><a style='color:#55d8e8' href='" + safeLatestApk + "'>تحميل التطبيق مباشرةً</a></p>"
                                + "</section></main>"
                                + "<script>const key='" + safeKey + "';const btn=document.getElementById('send');"
                                + "const input=document.getElementById('files');input.addEventListener('change',()=>{const n=input.files.length;document.getElementById('status').textContent=n?'تم اختيار '+n+' ملف. جاهز للإرسال.':'لم يتم اختيار ملفات بعد.';});"
                                + "btn.onclick=async()=>{const fs=[...input.files];if(!fs.length){alert('اختر ملفًا واحدًا على الأقل');return;}btn.disabled=true;let done=0;"
                                + "const st=document.getElementById('status');try{for(let i=0;i<fs.length;i++){const f=fs[i];st.textContent='جارٍ إرسال '+f.name+' • '+(i+1)+' من '+fs.length;"
                                + "const u='/browser-upload?key='+encodeURIComponent(key)+'&name='+encodeURIComponent(f.name);"
                                + "const r=await fetch(u,{method:'POST',headers:{'Content-Type':'application/octet-stream'},body:f});"
                                + "if(!r.ok)throw new Error('تعذر إرسال '+f.name+' (رمز '+r.status+')');done++;}"
                                + "st.textContent='اكتمل الإرسال بنجاح. تم إرسال '+done+' ملف إلى الجهاز المستقبل.';input.value='';"
                                + "}catch(e){st.textContent='توقف الإرسال: '+e.message+' • يمكنك إعادة المحاولة.';}finally{btn.disabled=false;}};</script></html>";
                        respondHtml(output, 200, html);
                    }
                } else respond(output, 404, "{\"error\":\"not_found\"}");
                return;
            }
            if (!"POST".equals(request[0])) {
                respond(output, 405, "{\"error\":\"method_not_allowed\"}");
                return;
            }
            diagnosticStage = "HTTP_HEADERS";
            Map<String, String> headers = readHeaders(input);
            if (headers == null) {
                respond(output, 400, "{\"error\":\"bad_headers\"}");
                return;
            }
            String transferEncoding = headers.get("transfer-encoding");
            if (transferEncoding != null) {
                respond(output, 400, "{\"error\":\"chunked_not_supported\"}");
                return;
            }
            int length;
            try { length = Integer.parseInt(headers.get("content-length")); }
            catch (Exception invalid) {
                respond(output, 411, "{\"error\":\"content_length_required\"}");
                return;
            }
            diagnosticStage = "HTTP_ROUTE";
            URI uri = new URI(request[1]);
            String path = uri.getPath();
            if ("/browser-upload".equals(path)) {
                Map<String, String> query = parseQuery(uri.getRawQuery());
                String suppliedKey = query.get("key");
                if (pairingSecret == null || suppliedKey == null
                        || !constantTimeEquals(suppliedKey, toHex(pairingSecret))) {
                    respond(output, 403, "{\"error\":\"invalid_pairing_key\"}");
                    return;
                }
                if (length <= 0 || length > 1024 * 1024 * 1024) {
                    respond(output, 413, "{\"error\":\"file_too_large\"}");
                    return;
                }
                String name = query.get("name");
                if (name == null || name.trim().isEmpty()) name = "browser-file";
                name = new File(name).getName().replace("/", "_").replace("\\\\", "_").replace("\\r", "_").replace("\\n", "_");
                File destinationDir = new File(context.getFilesDir(), "received-transfers/browser");
                if (!destinationDir.exists() && !destinationDir.mkdirs()) {
                    respond(output, 500, "{\"error\":\"storage_unavailable\"}");
                    return;
                }
                File destination = new File(destinationDir, System.currentTimeMillis() + "_" + name);
                try (java.io.FileOutputStream fileOut = new java.io.FileOutputStream(destination)) {
                    byte[] buffer = new byte[64 * 1024];
                    int remaining = length;
                    while (remaining > 0) {
                        int count = input.read(buffer, 0, Math.min(buffer.length, remaining));
                        if (count < 0) throw new IOException("Incomplete browser upload");
                        fileOut.write(buffer, 0, count);
                        remaining -= count;
                    }
                    fileOut.getFD().sync();
                } catch (Exception failure) {
                    // Remove partial data; never publish an incomplete upload.
                    //noinspection ResultOfMethodCallIgnored
                    destination.delete();
                    throw failure;
                }
                if (listener != null) listener.onProgress("browser/" + destination.getName(), length, length, true);
                respond(output, 200, "{\"ok\":true}");
                return;
            }
            int limit = path != null && path.startsWith("/v1/manifest/")
                    ? MAX_MANIFEST_BYTES : MAX_ENCRYPTED_CHUNK_BYTES;
            if (length <= 0 || length > limit) {
                    respond(output, 413, "{\"error\":\"file_too_large\"}");
                return;
            }
            diagnosticStage = "HTTP_BODY";
            byte[] body = readExact(input, length);
            if (body == null) {
                respond(output, 400, "{\"error\":\"incomplete_body\"}");
                return;
            }
            if (path != null && path.startsWith("/v1/manifest/")) {
                diagnosticStage = "MANIFEST_AUTHENTICATION_AND_VALIDATION";
                acceptManifest(path.substring("/v1/manifest/".length()), body, output);
            } else if (path != null && path.startsWith("/v1/chunk/")) {
                diagnosticStage = "CHUNK_AUTHENTICATION_AND_VALIDATION";
                acceptChunk(path.substring("/v1/chunk/".length()), uri.getRawQuery(), body, output);
            } else {
                respond(output, 404, "{\"error\":\"not_found\"}");
            }
        } catch (Exception error) {
            // Never return exception messages, file paths, or secret material to a remote peer.
            if (listener != null && running.get()) listener.onError(
                    "فشل التحقق من بيانات النقل [" + diagnosticStage + "/" + diagnosticCause(error) + "]");
        }
    }

    private void acceptManifest(String transferId, byte[] encrypted, BufferedOutputStream output)
            throws Exception {
        if (!isUuid(transferId)) {
            respond(output, 400, "{\"error\":\"invalid_transfer_id\"}");
            return;
        }
        byte[] plain = TransferCrypto.decryptChunk(pairingSecret, transferId,
                "__manifest__.json", 0, encrypted);
        if (plain.length > MAX_MANIFEST_BYTES) {
            respond(output, 413, "{\"error\":\"manifest_too_large\"}");
            return;
        }
        JSONObject json = new JSONObject(new String(plain, StandardCharsets.UTF_8));
        if (!transferId.equalsIgnoreCase(json.optString("transferId", ""))) {
            respond(output, 400, "{\"error\":\"manifest_id_mismatch\"}");
            return;
        }
        if (json.optInt("version", -1) != TransferManifest.VERSION) {
            respond(output, 400, "{\"error\":\"unsupported_version\"}");
            return;
        }
        JSONArray array = json.optJSONArray("entries");
        if (array == null || array.length() == 0 || array.length() > TransferManifest.MAX_ENTRIES) {
            respond(output, 400, "{\"error\":\"invalid_manifest_entries\"}");
            return;
        }
        java.util.ArrayList<TransferManifest.Entry> entries = new java.util.ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject item = array.optJSONObject(i);
            if (item == null) throw new IOException("Invalid manifest entry");
            entries.add(new TransferManifest.Entry(item.getString("path"),
                    item.getLong("size"), item.getString("sha256")));
        }
        TransferManifest manifest = new TransferManifest(transferId,
                json.optString("senderName", "AboAdam device"), entries);
        Session session = new Session(manifest);
        synchronized (sessions) {
            if (sessions.containsKey(transferId)) {
                respond(output, 409, "{\"error\":\"transfer_already_exists\"}");
                return;
            }
            sessions.put(transferId, session);
        }
        // Empty files have no chunks, but still require digest verification before publishing.
        for (TransferManifest.Entry entry : entries) {
            if (entry.getSizeBytes() == 0) {
                TransferFileAssembler assembler = new TransferFileAssembler(privateRoot,
                        transferId, entry);
                File received = assembler.finish();
                if (listener != null) listener.onProgress(entry.getRelativePath(), 0, 0, true);
            }
        }
        respond(output, 200, "{\"ok\":true,\"transferId\":\"" + transferId + "\"}");
    }

    private void acceptChunk(String transferId, String rawQuery, byte[] encrypted,
                             BufferedOutputStream output)
            throws IOException, GeneralSecurityException {
        if (!isUuid(transferId)) {
            respond(output, 400, "{\"error\":\"invalid_transfer_id\"}");
            return;
        }
        Map<String, String> query = parseQuery(rawQuery);
        String relativePath = query.get("path");
        long offset;
        try { offset = Long.parseLong(query.get("offset")); }
        catch (Exception invalid) {
            respond(output, 400, "{\"error\":\"invalid_offset\"}");
            return;
        }
        TransferPathPolicy.validateRelativePath(relativePath);
        byte[] plain = TransferCrypto.decryptChunk(pairingSecret, transferId,
                relativePath, offset, encrypted);
        Session session;
        synchronized (sessions) { session = sessions.get(transferId); }
        if (session == null) {
            respond(output, 404, "{\"error\":\"manifest_required\"}");
            return;
        }
        TransferManifest.Entry entry = null;
        for (TransferManifest.Entry candidate : session.manifest.getEntries()) {
            if (candidate.getRelativePath().equals(relativePath)) { entry = candidate; break; }
        }
        if (entry == null) {
            respond(output, 404, "{\"error\":\"file_not_in_manifest\"}");
            return;
        }
        synchronized (session) {
            TransferFileAssembler assembler = session.files.get(relativePath);
            if (assembler == null) {
                assembler = new TransferFileAssembler(privateRoot, transferId, entry);
                session.files.put(relativePath, assembler);
            }
            if (assembler.getNextOffset() == entry.getSizeBytes()) {
                assembler.finish();
                session.files.remove(relativePath);
                respond(output, 200, "{\"ok\":true,\"nextOffset\":" + entry.getSizeBytes()
                        + ",\"complete\":true}");
                return;
            }
            if (offset != assembler.getNextOffset()) {
                respond(output, 409, "{\"error\":\"resume_offset_required\",\"nextOffset\":"
                        + assembler.getNextOffset() + "}");
                return;
            }
            assembler.writeChunk(offset, plain);
            long received = assembler.getNextOffset();
            boolean complete = received == entry.getSizeBytes();
            if (complete) {
                assembler.finish();
                session.files.remove(relativePath);
            }
            if (listener != null) listener.onProgress(relativePath, received, entry.getSizeBytes(), complete);
            respond(output, 200, "{\"ok\":true,\"nextOffset\":" + received
                    + ",\"complete\":" + complete + "}");
        }
    }

    private static Map<String, String> parseQuery(String raw) throws IOException {
        if (raw == null || raw.isEmpty()) throw new IOException("Missing query");
        Map<String, String> values = new HashMap<>();
        for (String pair : raw.split("&")) {
            int equals = pair.indexOf('=');
            if (equals <= 0) continue;
            String key = URLDecoder.decode(pair.substring(0, equals), "UTF-8");
            String value = URLDecoder.decode(pair.substring(equals + 1), "UTF-8");
            if (key.isEmpty() || values.containsKey(key)) {
                throw new IOException("Duplicate or empty query parameter");
            }
            values.put(key, value);
        }
        return values;
    }

    private static Map<String, String> readHeaders(InputStream input) throws IOException {
        Map<String, String> result = new HashMap<>();
        int consumed = 0;
        while (true) {
            String line = readLine(input, 8192);
            if (line == null) return null;
            consumed += line.length() + 2;
            if (consumed > MAX_HEADER_BYTES) return null;
            if (line.isEmpty()) return result;
            int colon = line.indexOf(':');
            if (colon <= 0) return null;
            String name = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            if (name.isEmpty() || result.containsKey(name)) return null;
            result.put(name, value);
        }
    }

    private static String readLine(InputStream input, int maxLength) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        int value;
        while ((value = input.read()) != -1) {
            if (value == '\n') break;
            if (value != '\r') {
                if (line.size() >= maxLength) throw new IOException("HTTP line too long");
                line.write(value);
            }
        }
        if (value == -1 && line.size() == 0) return null;
        return line.toString("US-ASCII");
    }

    private static byte[] readExact(InputStream input, int length) throws IOException {
        byte[] result = new byte[length];
        int offset = 0;
        while (offset < length) {
            int count = input.read(result, offset, length - offset);
            if (count < 0) return null;
            offset += count;
        }
        return result;
    }

    private static String escapeHtml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static void respondHtml(BufferedOutputStream output, int status, String html) throws IOException {
        byte[] body = html.getBytes(StandardCharsets.UTF_8);
        String label = status == 200 ? "OK" : "Bad Request";
        output.write(("HTTP/1.1 " + status + " " + label + "\r\n"
                + "Content-Type: text/html; charset=utf-8\r\nCache-Control: no-store\r\n"
                + "Connection: close\r\nContent-Length: " + body.length + "\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII));
        output.write(body);
        output.flush();
    }

    private static void respond(BufferedOutputStream output, int status, String json) throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        String label = status == 200 ? "OK" : status == 400 ? "Bad Request"
                : status == 404 ? "Not Found" : status == 405 ? "Method Not Allowed"
                : status == 409 ? "Conflict" : status == 411 ? "Length Required"
                : status == 413 ? "Payload Too Large" : "Error";
        output.write(("HTTP/1.1 " + status + " " + label + "\r\n"
                + "Content-Type: application/json; charset=utf-8\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\nContent-Length: " + body.length + "\r\n\r\n")
                .getBytes(StandardCharsets.US_ASCII));
        output.write(body);
        output.flush();
    }

    private static String diagnosticCause(Throwable error) {
        Throwable root = error;
        for (int depth = 0; depth < 8 && root.getCause() != null && root.getCause() != root; depth++)
            root = root.getCause();
        return root.getClass().getSimpleName();
    }

    private static boolean constantTimeEquals(String a, String b) {
        if (a == null || b == null) return false;
        return java.security.MessageDigest.isEqual(
                a.getBytes(StandardCharsets.US_ASCII), b.getBytes(StandardCharsets.US_ASCII));
    }

    private static boolean isUuid(String value) {
        return value != null && value.matches(
                "(?i)^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$");
    }

    private static String toHex(byte[] bytes) {
        StringBuilder value = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) value.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        return value.toString();
    }

    private String findPrivateWifiIpv4() {
        // Use Android's actual Wi-Fi/Ethernet network properties instead of
        // assuming a vendor-specific interface name such as wlan0 or ap0.
        try {
            ConnectivityManager manager = (ConnectivityManager)
                    context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (manager != null) {
                // Prefer the active default LAN route. Enumerating every network first
                // can select a stale Wi-Fi/VPN address that the sender cannot reach.
                Network active = manager.getActiveNetwork();
                String activeAddress = privateAddressForNetwork(manager, active);
                if (activeAddress != null) return activeAddress;
                Network[] networks = manager.getAllNetworks();
                for (Network network : networks) {
                    String candidate = privateAddressForNetwork(manager, network);
                    if (candidate != null) return candidate;
                }
            }
        } catch (Exception ignored) { }

        // Compatibility fallback for vendor hotspot implementations.
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            java.util.ArrayList<NetworkInterface> candidates = new java.util.ArrayList<>();
            while (interfaces != null && interfaces.hasMoreElements()) candidates.add(interfaces.nextElement());
            java.util.Collections.sort(candidates, (a, b) ->
                    Integer.compare(interfaceRank(a), interfaceRank(b)));
            for (NetworkInterface network : candidates) {
                if (!network.isUp() || network.isLoopback() || network.isVirtual()) continue;
                String name = network.getName() == null ? "" : network.getName().toLowerCase(Locale.ROOT);
                if (name.contains("tun") || name.contains("vpn") || name.contains("ppp")
                        || name.contains("wg") || name.contains("rmnet") || name.contains("ccmni")) continue;
                Enumeration<InetAddress> addresses = network.getInetAddresses();
                while (addresses.hasMoreElements()) {
                    InetAddress address = addresses.nextElement();
                    if (address instanceof Inet4Address && isPrivateIpv4(address))
                        return address.getHostAddress();
                }
            }
        } catch (Exception ignored) { }
        return null;
    }

    private static String privateAddressForNetwork(ConnectivityManager manager, Network network) {
        if (manager == null || network == null) return null;
        try {
            NetworkCapabilities caps = manager.getNetworkCapabilities(network);
            if (caps == null || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                    || !(caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) return null;
            LinkProperties links = manager.getLinkProperties(network);
            if (links == null) return null;
            for (LinkAddress link : links.getLinkAddresses()) {
                InetAddress address = link.getAddress();
                if (address instanceof Inet4Address && isPrivateIpv4(address))
                    return address.getHostAddress();
            }
        } catch (Exception ignored) { }
        return null;
    }

    private static int interfaceRank(NetworkInterface network) {
        String name = network == null || network.getName() == null
                ? "" : network.getName().toLowerCase(Locale.ROOT);
        if (name.contains("wlan") || name.contains("ap") || name.contains("softap")) return 0;
        if (name.contains("p2p")) return 1;
        return 2;
    }

    private static boolean isPrivateIpv4(InetAddress address) {
        if (address == null || address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress()) return false;
        byte[] b = address.getAddress();
        int first = b[0] & 0xff, second = b[1] & 0xff;
        boolean privateRange = first == 10 || (first == 192 && second == 168)
                || (first == 172 && second >= 16 && second <= 31);
        int last = b[3] & 0xff;
        return privateRange && last != 0 && last != 255;
    }

    @Override public synchronized void close() {
        if (!running.getAndSet(false)) return;
        try { if (serverSocket != null) serverSocket.close(); } catch (IOException ignored) { }
        workers.shutdownNow();
        synchronized (sessions) {
            for (Session session : sessions.values()) {
                for (TransferFileAssembler assembler : session.files.values()) {
                    try { assembler.close(); } catch (IOException ignored) { }
                }
            }
            sessions.clear();
        }
        if (pairingSecret != null) java.util.Arrays.fill(pairingSecret, (byte) 0);
        pairingSecret = null;
        host = "";
        port = 0;
    }
}
