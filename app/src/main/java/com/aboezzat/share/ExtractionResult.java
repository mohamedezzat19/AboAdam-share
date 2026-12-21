package com.aboezzat.share;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;

/** Normalized metadata returned by any extraction engine. */
final class ExtractionResult {
    final String sourceUrl;
    final String title;
    final String thumbnailUrl;
    final long durationSeconds;
    final List<Format> formats;
    final List<Subtitle> subtitles;
    final String uploader;
    final String uploadDate;
    final String description;
    final String mediaId;
    final long viewCount;
    final List<Chapter> chapters;

    ExtractionResult(String sourceUrl, String title, String thumbnailUrl,
                     long durationSeconds, List<Format> formats) {
        this(sourceUrl, title, thumbnailUrl, durationSeconds, formats, Collections.emptyList());
    }

    ExtractionResult(String sourceUrl, String title, String thumbnailUrl,
                     long durationSeconds, List<Format> formats, List<Subtitle> subtitles) {
        this(sourceUrl, title, thumbnailUrl, durationSeconds, formats, subtitles,
                "", "", 0L, "", "", Collections.emptyList());
    }

    ExtractionResult(String sourceUrl, String title, String thumbnailUrl,
                     long durationSeconds, List<Format> formats, List<Subtitle> subtitles,
                     String uploader, String uploadDate, long viewCount,
                     String description, String mediaId, List<Chapter> chapters) {
        this.sourceUrl = sourceUrl == null ? "" : sourceUrl;
        this.title = title == null || title.trim().isEmpty() ? "وسائط بدون عنوان" : title.trim();
        this.thumbnailUrl = thumbnailUrl == null ? "" : thumbnailUrl;
        this.durationSeconds = Math.max(0L, durationSeconds);
        this.formats = Collections.unmodifiableList(new ArrayList<>(
                formats == null ? Collections.emptyList() : formats));
        this.subtitles = Collections.unmodifiableList(new ArrayList<>(
                subtitles == null ? Collections.emptyList() : subtitles));
        this.uploader = safe(uploader);
        this.uploadDate = safe(uploadDate);
        this.viewCount = Math.max(0L, viewCount);
        this.description = safe(description);
        this.mediaId = safe(mediaId);
        this.chapters = Collections.unmodifiableList(new ArrayList<>(
                chapters == null ? Collections.emptyList() : chapters));
    }

    static final class Chapter {
        final double startSeconds;
        final double endSeconds;
        final String title;
        Chapter(double startSeconds, double endSeconds, String title) {
            this.startSeconds = Double.isFinite(startSeconds) ? Math.max(0.0, startSeconds) : 0.0;
            this.endSeconds = Double.isFinite(endSeconds) ? Math.max(this.startSeconds, endSeconds) : this.startSeconds;
            this.title = safe(title);
        }
    }

    private static String safe(String value) { return value == null ? "" : value; }

    static final class Subtitle {
        final String language;
        final String name;
        final String extension;
        final String url;
        final boolean automatic;

        Subtitle(String language, String name, String extension, String url, boolean automatic) {
            this.language = safe(language);
            this.name = safe(name);
            this.extension = safe(extension);
            this.url = safe(url);
            this.automatic = automatic;
        }

        private static String safe(String value) { return value == null ? "" : value; }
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
        final Map<String, String> headers;
        final String formatNote;
        final String videoCodec;
        final String audioCodec;
        final double fps;
        final String dynamicRange;
        final int audioChannels;
        final String language;
        final String protocol;
        final int audioBitrate;
        final int audioSampleRate;

        Format(String formatId, String label, String url, String audioUrl, String extension,
               String mimeType, long fileSize, int height, int bitrate,
               boolean audioOnly, boolean videoOnly, Map<String, String> headers) {
            this(formatId, label, url, audioUrl, extension, mimeType, fileSize, height, bitrate,
                    audioOnly, videoOnly, headers, "", "", "", 0.0, "", 0, "", "", 0, 0);
        }

        Format(String formatId, String label, String url, String audioUrl, String extension,
               String mimeType, long fileSize, int height, int bitrate,
               boolean audioOnly, boolean videoOnly, Map<String, String> headers,
               String formatNote, String videoCodec, String audioCodec, double fps, String dynamicRange, int audioChannels,
               String language, String protocol, int audioBitrate, int audioSampleRate) {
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
            this.headers = headers == null ? Collections.emptyMap()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(headers));
            this.formatNote = safe(formatNote);
            this.videoCodec = safe(videoCodec);
            this.audioCodec = safe(audioCodec);
            this.fps = Double.isFinite(fps) ? Math.max(0.0, fps) : 0.0;
            this.dynamicRange = safe(dynamicRange);
            this.audioChannels = Math.max(0, audioChannels);
            this.language = safe(language);
            this.protocol = safe(protocol);
            this.audioBitrate = Math.max(0, audioBitrate);
            this.audioSampleRate = Math.max(0, audioSampleRate);
        }

        private static String safe(String value) { return value == null ? "" : value; }
    }
}
