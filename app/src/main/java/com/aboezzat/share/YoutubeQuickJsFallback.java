package com.aboezzat.share;

import android.content.Context;

import com.ytdlpdroid.YTDLPDroid;
import com.ytdlpdroid.model.ExtractionOptions;
import com.ytdlpdroid.model.StreamFormat;
import com.ytdlpdroid.model.StreamResult;

import java.io.File;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import kotlin.ResultKt;
import kotlin.coroutines.Continuation;
import kotlin.coroutines.CoroutineContext;
import kotlin.coroutines.EmptyCoroutineContext;
import kotlin.coroutines.intrinsics.IntrinsicsKt;

/** Native QuickJS/InnerTube fallback for YouTube when yt-dlp cannot resolve the page. */
final class YoutubeQuickJsFallback {
    interface Callback {
        void onProgress(String stage);
        void onSuccess(ExtractionResult result);
        void onFailure(String reason);
    }

    private static volatile YTDLPDroid engine;

    private YoutubeQuickJsFallback() {}

    static void extract(Context context, String url, Callback callback) {
        if (callback == null) return;
        if (context == null || url == null || url.trim().isEmpty()) {
            callback.onFailure("رابط يوتيوب غير صالح.");
            return;
        }
        try {
            callback.onProgress("تشغيل محلل YouTube الأصلي مع QuickJS");
            YTDLPDroid client = getEngine(context);
            AtomicBoolean completed = new AtomicBoolean(false);
            Continuation<StreamResult> continuation = new Continuation<StreamResult>() {
                @Override public CoroutineContext getContext() {
                    return EmptyCoroutineContext.INSTANCE;
                }

                @Override public void resumeWith(Object result) {
                    complete(result);
                }

                private void complete(Object result) {
                    if (!completed.compareAndSet(false, true)) return;
                    try {
                        ResultKt.throwOnFailure(result);
                        callback.onSuccess(toExtractionResult(url, (StreamResult) result));
                    } catch (Throwable error) {
                        callback.onFailure(safeMessage(error));
                    }
                }
            };
            Object immediate = client.extract(url, new ExtractionOptions(), continuation);
            if (immediate != IntrinsicsKt.getCOROUTINE_SUSPENDED()) {
                continuation.resumeWith(immediate);
            }
        } catch (Throwable error) {
            callback.onFailure(safeMessage(error));
        }
    }

    private static YTDLPDroid getEngine(Context context) {
        YTDLPDroid current = engine;
        if (current != null) return current;
        synchronized (YoutubeQuickJsFallback.class) {
            current = engine;
            if (current == null) {
                File cache = new File(context.getApplicationContext().getCacheDir(), "youtube_quickjs");
                if (!cache.exists()) cache.mkdirs();
                current = new YTDLPDroid.Builder(cache).build();
                engine = current;
            }
        }
        return current;
    }

    private static ExtractionResult toExtractionResult(String sourceUrl, StreamResult result) {
        List<ExtractionResult.Format> formats = new ArrayList<>();
        Map<String, String> headers = new LinkedHashMap<>();
        String userAgent = result.getStreamUserAgent();
        if (userAgent != null && !userAgent.trim().isEmpty()) headers.put("User-Agent", userAgent);
        headers.put("Referer", "https://www.youtube.com/");
        headers.put("Origin", "https://www.youtube.com");

        StreamFormat video = result.getVideoStream();
        StreamFormat audio = result.getAudioStream();
        StreamFormat muxed = result.getMuxedStream();

        if (video != null && audio != null) {
            formats.add(toFormat(video, audio.getUrl(), false, true, headers, "فيديو"));
        }
        if (audio != null) {
            formats.add(toFormat(audio, "", true, false, headers, "صوت"));
        }
        if (muxed != null) {
            boolean duplicate = false;
            for (ExtractionResult.Format format : formats) {
                if (muxed.getUrl().equals(format.url)) { duplicate = true; break; }
            }
            if (!duplicate) formats.add(toFormat(muxed, "", false, false, headers, "فيديو وصوت"));
        }

        if (formats.isEmpty()) throw new IllegalStateException("لم يُرجع محلل YouTube أي صيغة قابلة للتنزيل.");
        String title = result.getMetadata() == null ? "فيديو YouTube" : result.getMetadata().getTitle();
        String thumbnail = result.getMetadata() == null ? "" : result.getMetadata().getThumbnailUrl();
        long duration = result.getMetadata() == null ? 0L : result.getMetadata().getDurationSeconds();
        return new ExtractionResult(sourceUrl, title, thumbnail, duration, formats);
    }

    private static ExtractionResult.Format toFormat(StreamFormat stream, String audioUrl,
            boolean audioOnly, boolean videoOnly, Map<String, String> headers, String fallback) {
        String mime = stream.getMimeType() == null ? "" : stream.getMimeType();
        int semicolon = mime.indexOf(';');
        if (semicolon >= 0) mime = mime.substring(0, semicolon).trim();
        String ext = "";
        int slash = mime.indexOf('/');
        if (slash >= 0 && slash + 1 < mime.length()) ext = mime.substring(slash + 1);
        if ("x-m4a".equals(ext)) ext = "m4a";
        Integer height = stream.getHeight();
        int h = height == null ? 0 : height;
        Long bitrate = stream.getBitrate();
        int kbps = bitrate == null ? 0 : (int) Math.min(Integer.MAX_VALUE, bitrate / 1000L);
        String codec = stream.getCodec() == null ? "" : stream.getCodec();
        String label;
        if (audioOnly) {
            label = (kbps > 0 ? kbps + " kbps • " : "") + (codec.isEmpty() ? fallback : codec);
        } else {
            label = (h > 0 ? h + "p • " : "") + (codec.isEmpty() ? fallback : codec);
        }
        Long size = stream.getContentLength();
        return new ExtractionResult.Format("youtube-" + stream.getItag(), label, stream.getUrl(),
                audioUrl == null ? "" : audioUrl, ext, mime, size == null ? -1L : size,
                h, kbps, audioOnly, videoOnly, headers);
    }

    private static String safeMessage(Throwable error) {
        String value = error == null ? null : error.getMessage();
        if (value == null || value.trim().isEmpty()) value = error == null ? null : error.getClass().getSimpleName();
        if (value == null || value.trim().isEmpty()) return "تعذر تشغيل محلل YouTube.";
        value = value.replaceAll("[\\r\\n\\t]+", " ").trim();
        return value.length() > 500 ? value.substring(0, 500) : value;
    }
}
