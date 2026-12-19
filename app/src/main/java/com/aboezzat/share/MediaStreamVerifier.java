package com.aboezzat.share;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Rejects HTML shells, byte-range fragments and non-media URLs before they are offered as qualities. */
final class MediaStreamVerifier {
    private MediaStreamVerifier() {}

    static boolean isPlayableMedia(String mediaUrl, Map<String, String> headers) {
        if (mediaUrl == null || !(mediaUrl.startsWith("http://") || mediaUrl.startsWith("https://"))) return false;
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(mediaUrl).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(8000);
            connection.setReadTimeout(10000);
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("Range", "bytes=0-4095");
            connection.setRequestProperty("Accept", "video/*,application/vnd.apple.mpegurl,application/x-mpegURL,application/dash+xml,*/*;q=0.5");
            if (headers != null) {
                for (Map.Entry<String, String> entry : headers.entrySet()) {
                    String key = entry.getKey(), value = entry.getValue();
                    if (key == null || value == null || value.isEmpty() || value.length() > 8192
                            || value.indexOf('\\r') >= 0 || value.indexOf('\\n') >= 0) continue;
                    String lower = key.toLowerCase(java.util.Locale.ROOT);
                    if ("user-agent".equals(lower) || "referer".equals(lower) || "origin".equals(lower)
                            || "cookie".equals(lower) || "accept".equals(lower)
                            || "accept-language".equals(lower)) connection.setRequestProperty(key, value);
                }
            }
            int status = connection.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK && status != HttpURLConnection.HTTP_PARTIAL) return false;
            String mime = connection.getContentType();
            String lowerMime = mime == null ? "" : mime.toLowerCase(java.util.Locale.ROOT);
            if (lowerMime.contains("text/html") || lowerMime.contains("application/json")
                    || lowerMime.contains("text/plain")) return false;
            byte[] data = new byte[4096];
            int count = 0;
            try (InputStream input = connection.getInputStream()) {
                while (count < data.length) {
                    int n = input.read(data, count, data.length - count);
                    if (n < 0) break;
                    count += n;
                }
            }
            if (count < 8) return false;

            // MP4 / ISO-BMFF: require an actual ftyp box, not merely a video MIME label.
            int scanLimit = Math.min(count - 4, 128);
            for (int i = 4; i <= scanLimit; i++) {
                if (data[i] == 'f' && data[i + 1] == 't' && data[i + 2] == 'y' && data[i + 3] == 'p') return true;
            }
            // WebM / Matroska EBML signature.
            if (count >= 4 && (data[0] & 255) == 0x1A && (data[1] & 255) == 0x45
                    && (data[2] & 255) == 0xDF && (data[3] & 255) == 0xA3) return true;
            // MPEG transport stream: sync byte repeats every 188 bytes.
            if (count > 376 && (data[0] & 255) == 0x47 && (data[188] & 255) == 0x47
                    && (data[376] & 255) == 0x47) return true;
            // HLS playlist. A media playlist is valid even when it has no variant list.
            String prefix = new String(data, 0, Math.min(count, 512), StandardCharsets.UTF_8).trim();
            if (prefix.startsWith("#EXTM3U") && (lowerMime.contains("mpegurl") || prefix.contains("#EXTINF:")
                    || prefix.contains("#EXT-X-STREAM-INF"))) return true;
            // DASH manifests are XML, so require a manifest marker rather than trusting application/xml.
            if (lowerMime.contains("dash+xml") && prefix.contains("<MPD")) return true;
            return false;
        } catch (Exception ignored) {
            return false;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}
