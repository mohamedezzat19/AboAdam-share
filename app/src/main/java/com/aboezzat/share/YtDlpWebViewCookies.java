package com.aboezzat.share;

import android.content.Context;
import android.webkit.CookieManager;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/** Creates a short-lived Netscape jar from this app's YouTube WebView session. */
final class YtDlpWebViewCookies {
    private static final String[] HOSTS = {"www.youtube.com", "youtube.com", "m.youtube.com",
            "music.youtube.com", "youtube-nocookie.com", "www.youtube-nocookie.com"};
    private YtDlpWebViewCookies() {}

    static File createTemporaryCookieFile(Context context) {
        if (context == null) return null;
        File directory = new File(context.getCacheDir(), "yt-dlp-session");
        if (!directory.exists() && !directory.mkdirs()) return null;
        Map<String, String> rows = new LinkedHashMap<>();
        try {
            CookieManager manager = CookieManager.getInstance();
            manager.setAcceptCookie(true);
            for (String host : HOSTS) {
                String header;
                try { header = manager.getCookie("https://" + host + "/"); }
                catch (Exception ignored) { continue; }
                if (header == null || header.trim().isEmpty()) continue;
                for (String pair : header.split(";")) {
                    int separator = pair.indexOf('=');
                    if (separator <= 0) continue;
                    String name = pair.substring(0, separator).trim();
                    String value = pair.substring(separator + 1).trim();
                    if (!name.matches("[A-Za-z0-9!#$%&'*+.^_`|~-]{1,128}")
                            || value.isEmpty() || value.length() > 8192
                            || containsControl(value) || value.indexOf(';') >= 0) continue;
                    String row = host + "\tFALSE\t/\tTRUE\t0\t" + name + "\t" + value;
                    rows.put(host + "\n" + name, row);
                }
            }
        } catch (Exception ignored) { return null; }
        if (rows.isEmpty()) return null;
        File output = null;
        try {
            output = new File(directory, "session-" + UUID.randomUUID().toString() + ".txt");
            try (BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(
                    new FileOutputStream(output), StandardCharsets.UTF_8))) {
                writer.write("# Netscape HTTP Cookie File\n");
                writer.write("# Temporary app-private WebView session; do not share.\n");
                for (String row : rows.values()) {
                    writer.write(row);
                    writer.write('\n');
                }
                writer.flush();
            }
            output.setReadable(false, false);
            output.setReadable(true, true);
            output.setWritable(false, false);
            output.setWritable(true, true);
            return output;
        } catch (Exception error) {
            if (output != null) output.delete();
            return null;
        }
    }

    private static boolean containsControl(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7f) return true;
        }
        return false;
    }

    static void deleteTemporary(File file) {
        if (file != null && file.isFile()) {
            try { file.delete(); } catch (Exception ignored) {}
        }
    }
}