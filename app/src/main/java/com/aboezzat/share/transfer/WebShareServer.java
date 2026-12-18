package com.aboezzat.share.transfer;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.provider.OpenableColumns;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Temporary, token-protected browser download server for devices on the same
 * private Wi-Fi network. It never uploads files to an external service.
 */
public final class WebShareServer implements AutoCloseable {
    public static final class SharedFile {
        public final Uri uri;
        public final String name;
        public SharedFile(Uri uri, String name) {
            if (uri == null) throw new IllegalArgumentException("Missing file URI");
            this.uri = uri;
            this.name = name == null || name.trim().isEmpty() ? "file" : name;
        }
    }

    public interface Listener {
        void onStarted(String url);
        void onError(String message);
    }

    private final Context context;
    private final ContentResolver resolver;
    private final List<SharedFile> files;
    private final Listener listener;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final ExecutorService workers = Executors.newFixedThreadPool(3);
    private volatile ServerSocket socket;
    private volatile String token;

    public WebShareServer(Context context, List<SharedFile> files, Listener listener) {
        if (context == null || files == null || files.isEmpty())
            throw new IllegalArgumentException("Select files to share");
        this.context = context.getApplicationContext();
        this.resolver = this.context.getContentResolver();
        this.files = Collections.unmodifiableList(new ArrayList<>(files));
        this.listener = listener;
    }

    public synchronized void start() throws IOException {
        if (running.get()) return;
        String ip = findPrivateWifiIpv4();
        if (ip == null) throw new IOException("اتصل بنفس شبكة Wi-Fi أو فعّل نقطة الاتصال أولاً");
        byte[] random = new byte[18];
        new SecureRandom().nextBytes(random);
        token = hex(random);
        socket = new ServerSocket(0, 8, InetAddress.getByName(ip));
        running.set(true);
        String url = "http://" + ip + ":" + socket.getLocalPort() + "/" + token + "/";
        if (listener != null) listener.onStarted(url);
        Thread accept = new Thread(() -> {
            while (running.get()) {
                try {
                    Socket client = socket.accept();
                    client.setSoTimeout(30000);
                    workers.execute(() -> handle(client));
                } catch (IOException e) {
                    if (running.get() && listener != null)
                        listener.onError("انقطع خادم المشاركة");
                } catch (RuntimeException e) {
                    if (running.get() && listener != null)
                        listener.onError("عدد اتصالات المشاركة أكبر من المسموح");
                }
            }
        }, "AboAdamWebShare");
        accept.setDaemon(true);
        accept.start();
    }

    private void handle(Socket client) {
        try (Socket ignored = client;
             BufferedInputStream in = new BufferedInputStream(client.getInputStream());
             BufferedOutputStream out = new BufferedOutputStream(client.getOutputStream())) {
            String line = readLine(in, 8192);
            if (line == null) return;
            String[] request = line.split(" ");
            if (request.length != 3 || !"GET".equals(request[0])) {
                response(out, 405, "text/plain; charset=utf-8", "Method not allowed");
                return;
            }
            String path = request[1].split("\\?", 2)[0];
            String prefix = "/" + token + "/";
            if (!path.startsWith(prefix)) {
                response(out, 404, "text/plain; charset=utf-8", "Not found");
                return;
            }
            String relative = path.substring(prefix.length());
            if (relative.isEmpty()) {
                response(out, 200, "text/html; charset=utf-8", page());
                return;
            }
            if (relative.startsWith("file/")) {
                String indexText = relative.substring(5);
                int index;
                try { index = Integer.parseInt(indexText); }
                catch (Exception bad) { response(out, 404, "text/plain", "Not found"); return; }
                if (index < 0 || index >= files.size()) {
                    response(out, 404, "text/plain", "Not found");
                    return;
                }
                streamFile(out, files.get(index));
                return;
            }
            response(out, 404, "text/plain; charset=utf-8", "Not found");
        } catch (Exception ignored) { }
    }

    private String page() {
        StringBuilder html = new StringBuilder(2048);
        html.append("<!doctype html><html lang=\"ar\" dir=\"rtl\"><meta charset=\"utf-8\">")
            .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
            .append("<title>AboAdam Share</title><style>")
            .append("body{margin:0;background:#101d35;color:#fff;font:16px system-ui;padding:22px}")
            .append("main{max-width:680px;margin:auto}h1{font-size:25px}p{color:#b7c6dc}")
            .append("a{display:block;background:#1b2c4b;color:white;text-decoration:none;padding:17px;")
            .append("border:1px solid #344c70;border-radius:15px;margin:12px 0}")
            .append("small{display:block;color:#b7c6dc;margin-top:5px}</style><main>")
            .append("<h1>AboAdam Share</h1><p>الملفات جاهزة للتنزيل من جهازك القريب.</p>");
        html.append("<p>").append(files.size()).append(" ملف جاهز للتنزيل</p>");
        for (int i = 0; i < files.size(); i++) {
            SharedFile f = files.get(i);
            long size = querySize(f.uri);
            html.append("<a href=\"").append(prefix()).append("file/").append(i).append("\" download>")
                .append(escapeHtml(f.name))
                .append("<small>").append(size >= 0 ? formatSize(size) : "الحجم غير متاح")
                .append(" • اضغط لتنزيل الملف</small></a>");
        }
        html.append("<p>المشاركة محلية ومؤقتة. أوقفها من التطبيق بعد الانتهاء.</p></main></html>");
        return html.toString();
    }

    private String prefix() { return "/" + token + "/"; }

    private static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024) return String.format(Locale.US, "%.1f KB", bytes / 1024.0);
        if (bytes < 1024L * 1024 * 1024) return String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024));
        return String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024 * 1024));
    }

    private void streamFile(BufferedOutputStream out, SharedFile file) throws IOException {
        String name = file.name.replace("\r", "_").replace("\n", "_").replace("\"", "_");
        long size = querySize(file.uri);
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n"
                + "Content-Disposition: attachment; filename*=UTF-8''"
                + URLEncoder.encode(name, "UTF-8").replace("+", "%20") + "\r\n"
                + "Cache-Control: no-store\r\nConnection: close\r\n"
                + (size >= 0 ? "Content-Length: " + size + "\r\n" : "")
                + "\r\n").getBytes(StandardCharsets.US_ASCII));
        try (InputStream input = resolver.openInputStream(file.uri)) {
            if (input == null) throw new IOException("Cannot open file");
            byte[] buffer = new byte[64 * 1024];
            int count;
            while ((count = input.read(buffer)) != -1) {
                out.write(buffer, 0, count);
                out.flush();
            }
        }
    }

    private long querySize(Uri uri) {
        try (Cursor c = resolver.query(uri, new String[]{OpenableColumns.SIZE}, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int i = c.getColumnIndex(OpenableColumns.SIZE);
                if (i >= 0 && !c.isNull(i)) return c.getLong(i);
            }
        } catch (Exception ignored) { }
        return -1;
    }

    private static void response(BufferedOutputStream out, int status, String type, String body)
            throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        String label = status == 200 ? "OK" : status == 405 ? "Method Not Allowed" : "Not Found";
        out.write(("HTTP/1.1 " + status + " " + label + "\r\nContent-Type: " + type
                + "\r\nCache-Control: no-store\r\nConnection: close\r\nContent-Length: "
                + bytes.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        out.write(bytes);
        out.flush();
    }

    private static String readLine(InputStream in, int max) throws IOException {
        StringBuilder s = new StringBuilder();
        int b;
        while ((b = in.read()) != -1 && b != '\n') {
            if (b != '\r') {
                if (s.length() >= max) throw new IOException("HTTP header too long");
                s.append((char)b);
            }
        }
        return b == -1 && s.length() == 0 ? null : s.toString();
    }

    private static String escapeHtml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;");
    }

    private static String hex(byte[] bytes) {
        StringBuilder b = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) b.append(String.format(Locale.ROOT, "%02x", value & 255));
        return b.toString();
    }

    private String findPrivateWifiIpv4() {
        try {
            ConnectivityManager manager = (ConnectivityManager)
                    context.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (manager != null) {
                Network[] networks = manager.getAllNetworks();
                for (int pass = 0; pass < 2; pass++) {
                    for (Network network : networks) {
                        NetworkCapabilities caps = manager.getNetworkCapabilities(network);
                        if (caps == null || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
                        boolean preferred = pass == 0
                                ? caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                                : caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET);
                        if (!preferred) continue;
                        LinkProperties links = manager.getLinkProperties(network);
                        if (links == null) continue;
                        for (LinkAddress link : links.getLinkAddresses()) {
                            InetAddress address = link.getAddress();
                            if (address instanceof Inet4Address && isPrivateIpv4(address)) {
                                return address.getHostAddress();
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) { }
        try {
            Enumeration<NetworkInterface> all = NetworkInterface.getNetworkInterfaces();
            while (all != null && all.hasMoreElements()) {
                NetworkInterface n = all.nextElement();
                if (!usableInterface(n)) continue;
                String name = n.getName() == null ? "" : n.getName().toLowerCase(Locale.ROOT);
                if (name.contains("tun") || name.contains("vpn") || name.contains("ppp")
                        || name.contains("wg") || name.contains("rmnet") || name.contains("ccmni")) continue;
                String ip = privateIpv4(n);
                if (ip != null) return ip;
            }
        } catch (Exception ignored) { }
        return null;
    }

    private static boolean isPrivateIpv4(InetAddress address) {
        byte[] b = address.getAddress();
        int first = b[0] & 255, second = b[1] & 255;
        return !address.isAnyLocalAddress() && !address.isLoopbackAddress()
                && !address.isLinkLocalAddress()
                && (first == 10 || (first == 192 && second == 168)
                || (first == 172 && second >= 16 && second <= 31));
    }

    private static boolean usableInterface(NetworkInterface n) {
        try { return n != null && n.isUp() && !n.isLoopback() && !n.isVirtual(); }
        catch (Exception ignored) { return false; }
    }

    private static String privateIpv4(NetworkInterface n) {
        try {
            Enumeration<InetAddress> addresses = n.getInetAddresses();
            while (addresses.hasMoreElements()) {
                InetAddress a = addresses.nextElement();
                if (!(a instanceof Inet4Address) || a.isLoopbackAddress() || a.isLinkLocalAddress()) continue;
                String ip = a.getHostAddress();
                if (ip != null && (ip.startsWith("10.") || ip.startsWith("192.168.")
                        || ip.matches("172\\.(1[6-9]|2[0-9]|3[01])\\..*"))) return ip;
            }
        } catch (Exception ignored) { }
        return null;
    }

    @Override public synchronized void close() {
        if (!running.getAndSet(false)) return;
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
        workers.shutdownNow();
        token = null;
    }
}