package com.aboezzat.share;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Normalized metadata returned by any extraction engine. */
final class ExtractionResult {
    final String sourceUrl;
    final String title;
    final String thumbnailUrl;
    final long durationSeconds;
    final List<Format> formats;

    ExtractionResult(String sourceUrl, String title, String thumbnailUrl,
                     long durationSeconds, List<Format> formats) {
        this.sourceUrl = sourceUrl == null ? "" : sourceUrl;
        this.title = title == null || title.trim().isEmpty() ? "وسائط بدون عنوان" : title.trim();
        this.thumbnailUrl = thumbnailUrl == null ? "" : thumbnailUrl;
        this.durationSeconds = Math.max(0L, durationSeconds);
        this.formats = Collections.unmodifiableList(new ArrayList<>(
                formats == null ? Collections.emptyList() : formats));
    }

    static final class Format {
        final String formatId;
        final String label;
        final String url;
        final String audioUrl;
        final String extension;
        final String mimeType;
        final long fileSize;
        final int height;
        final int bitrate;
        final boolean audioOnly;
        final boolean videoOnly;

        Format(String formatId, String label, String url, String audioUrl, String extension,
               String mimeType, long fileSize, int height, int bitrate,
               boolean audioOnly, boolean videoOnly) {
            this.formatId = safe(formatId);
            this.label = safe(label);
            this.url = safe(url);
            this.audioUrl = safe(audioUrl);
            this.extension = safe(extension);
            this.mimeType = safe(mimeType);
            this.fileSize = Math.max(-1L, fileSize);
            this.height = Math.max(0, height);
            this.bitrate = Math.max(0, bitrate);
            this.audioOnly = audioOnly;
            this.videoOnly = videoOnly;
        }

        private static String safe(String value) { return value == null ? "" : value; }
    }
}
