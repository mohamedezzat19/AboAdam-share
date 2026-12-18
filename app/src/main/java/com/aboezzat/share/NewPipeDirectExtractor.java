package com.aboezzat.share;

import android.os.Handler;
import android.os.Looper;

import org.schabi.newpipe.extractor.NewPipe;
import org.schabi.newpipe.extractor.StreamingService;
import org.schabi.newpipe.extractor.exceptions.ExtractionException;
import org.schabi.newpipe.extractor.stream.AudioStream;
import org.schabi.newpipe.extractor.stream.StreamInfo;
import org.schabi.newpipe.extractor.stream.StreamType;
import org.schabi.newpipe.extractor.stream.VideoStream;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * NewPipe-backed extractor for services other than YouTube.
 * This is intentionally limited to services actually registered by the
 * bundled NewPipe Extractor; other sites continue through FastMediaExtractor.
 */
public final class NewPipeDirectExtractor {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService WORKER = Executors.newFixedThreadPool(2);

    private NewPipeDirectExtractor() {}

    public static boolean supportsUrl(String url) {
        if (url == null || url.trim().isEmpty()) return false;
        try {
            StreamingService service = NewPipe.getServiceByUrl(url.trim());
            String name = service.getServiceInfo().getName();
            return name != null && !"YouTube".equalsIgnoreCase(name);
        } catch (Exception ignored) {
            return false;
        }
    }

    public static void extract(String pageUrl, FastMediaExtractor.ExtractorCallback callback) {
        if (callback == null) return;
        WORKER.execute(() -> {
            try {
                YoutubeDirectExtractor.initialize();
                StreamingService service = NewPipe.getServiceByUrl(pageUrl);
                String serviceName = service.getServiceInfo().getName();
                StreamInfo info = StreamInfo.getInfo(service, pageUrl);
                String videoUrl = null;
                String audioUrl = null;
                String label = serviceName == null ? "NewPipe" : serviceName;

                if (info.getStreamType() == StreamType.LIVE_STREAM) {
                    videoUrl = isHttp(info.getHlsUrl()) ? info.getHlsUrl() : info.getDashMpdUrl();
                    if (!isHttp(videoUrl)) {
                        throw new IOException("الخدمة لم توفر قائمة تشغيل صالحة للبث المباشر");
                    }
                    label += " · بث مباشر";
                } else {
                    List<VideoStream> progressive = validVideo(info.getVideoStreams());
                    List<VideoStream> videoOnly = validVideo(info.getVideoOnlyStreams());
                    List<AudioStream> audioStreams = validAudio(info.getAudioStreams());

                    progressive.sort(Comparator
                            .comparingInt(NewPipeDirectExtractor::height).reversed()
                            .thenComparing(Comparator.comparingInt(VideoStream::getBitrate).reversed()));
                    videoOnly.sort(Comparator
                            .comparingInt(NewPipeDirectExtractor::height).reversed()
                            .thenComparing(Comparator.comparingInt(VideoStream::getBitrate).reversed()));
                    audioStreams.sort(Comparator.comparingInt(AudioStream::getAverageBitrate).reversed());

                    // Prefer separate tracks only when they provide a genuinely
                    // higher video resolution than the best progressive rendition.
                    // This avoids needlessly muxing two streams when the quality is
                    // the same, but does not silently cap downloads at a low
                    // progressive resolution when a higher-quality video-only
                    // stream and matching audio are available.
                    boolean betterSeparateVideo = !videoOnly.isEmpty()
                            && !audioStreams.isEmpty()
                            && (progressive.isEmpty()
                                || height(videoOnly.get(0)) > height(progressive.get(0)));

                    if (betterSeparateVideo) {
                        videoUrl = videoOnly.get(0).getContent();
                        audioUrl = audioStreams.get(0).getContent();
                        label += " · فيديو وصوت منفصلان";
                    } else if (!progressive.isEmpty()) {
                        videoUrl = progressive.get(0).getContent();
                        label += " · صوت وصورة";
                    } else if (!videoOnly.isEmpty() && !audioStreams.isEmpty()) {
                        videoUrl = videoOnly.get(0).getContent();
                        audioUrl = audioStreams.get(0).getContent();
                        label += " · فيديو وصوت منفصلان";
                    } else if (!audioStreams.isEmpty()) {
                        audioStreams.sort(Comparator.comparingInt(AudioStream::getAverageBitrate).reversed());
                        videoUrl = audioStreams.get(0).getContent();
                        label += " · صوت فقط";
                    } else if (isHttp(info.getHlsUrl())) {
                        videoUrl = info.getHlsUrl();
                        label += " · HLS";
                    } else if (isHttp(info.getDashMpdUrl())) {
                        videoUrl = info.getDashMpdUrl();
                        label += " · DASH";
                    }
                }

                if (!isHttp(videoUrl)) {
                    throw new IOException("لم توفر الخدمة رابط وسائط مباشرًا قابلًا للتنزيل");
                }
                final String resultVideo = videoUrl;
                final String resultAudio = audioUrl;
                final String resultLabel = label;
                MAIN.post(() -> callback.onSuccess(resultVideo, resultAudio, resultLabel));
            } catch (Throwable error) {
                String reason = error.getMessage();
                if (reason == null || reason.trim().isEmpty()) reason = "تعذر استخراج الوسائط من الخدمة";
                final String message = reason;
                MAIN.post(() -> callback.onError(message));
            }
        });
    }


    /**
     * Enumerate real source renditions for the download quality picker.
     * audioOnly=true returns each available audio bitrate as a separate option.
     */
    public static void extractAvailableQualities(String pageUrl, boolean audioOnly,
            YoutubeDirectExtractor.QualityCallback callback) {
        if (callback == null) return;
        WORKER.execute(() -> {
            try {
                YoutubeDirectExtractor.initialize();
                StreamingService service = NewPipe.getServiceByUrl(pageUrl);
                StreamInfo info = StreamInfo.getInfo(service, pageUrl);
                List<YoutubeDirectExtractor.QualityOption> options = new ArrayList<>();

                if (audioOnly) {
                    List<AudioStream> audio = validAudio(info.getAudioStreams());
                    audio.sort(Comparator.comparingInt(AudioStream::getAverageBitrate).reversed());
                    for (AudioStream stream : audio) {
                        int bitrate = stream.getAverageBitrate();
                        String label = bitrate > 0 ? bitrate + " kbps" : "جودة صوت متاحة";
                        options.add(new YoutubeDirectExtractor.QualityOption(
                                stream.getContent(), null, info.getName(), label));
                    }
                } else if (info.getStreamType() == StreamType.LIVE_STREAM) {
                    String live = isHttp(info.getHlsUrl()) ? info.getHlsUrl() : info.getDashMpdUrl();
                    if (isHttp(live)) options.add(new YoutubeDirectExtractor.QualityOption(
                            live, null, info.getName(), "بث مباشر · جودة تلقائية"));
                } else {
                    List<VideoStream> separate = validVideo(info.getVideoOnlyStreams());
                    List<VideoStream> combined = validVideo(info.getVideoStreams());
                    List<AudioStream> audio = validAudio(info.getAudioStreams());
                    Comparator<VideoStream> byQuality = Comparator
                            .comparingInt(NewPipeDirectExtractor::height).reversed()
                            .thenComparing(Comparator.comparingInt(VideoStream::getBitrate).reversed());
                    separate.sort(byQuality);
                    combined.sort(byQuality);
                    audio.sort(Comparator.comparingInt(AudioStream::getAverageBitrate).reversed());
                    String audioUrl = !audio.isEmpty() ? audio.get(0).getContent() : null;

                    // Merge both real source representations instead of choosing
                    // one list and silently hiding resolutions from the other.
                    // For the same resolution, prefer a progressive stream because
                    // it already contains audio and avoids a needless mux step.
                    java.util.TreeMap<Integer, VideoStream> progressiveByHeight =
                            new java.util.TreeMap<>(java.util.Collections.reverseOrder());
                    for (VideoStream stream : combined) {
                        int h = height(stream);
                        if (h > 0 && !progressiveByHeight.containsKey(h)) {
                            progressiveByHeight.put(h, stream);
                        }
                    }
                    java.util.TreeMap<Integer, VideoStream> separateByHeight =
                            new java.util.TreeMap<>(java.util.Collections.reverseOrder());
                    for (VideoStream stream : separate) {
                        int h = height(stream);
                        if (h > 0 && !separateByHeight.containsKey(h)) {
                            separateByHeight.put(h, stream);
                        }
                    }
                    java.util.TreeSet<Integer> resolutions = new java.util.TreeSet<>(
                            java.util.Collections.reverseOrder());
                    resolutions.addAll(progressiveByHeight.keySet());
                    if (audioUrl != null) resolutions.addAll(separateByHeight.keySet());

                    for (Integer h : resolutions) {
                        VideoStream progressive = progressiveByHeight.get(h);
                        VideoStream split = separateByHeight.get(h);
                        boolean useSeparate = progressive == null
                                || (split != null && h > progressiveByHeight.firstKey());
                        VideoStream selected = useSeparate ? split : progressive;
                        if (selected == null) continue;
                        String resolution = selected.getResolution();
                        if (resolution == null || resolution.trim().isEmpty()) {
                            resolution = h + "p";
                        }
                        options.add(new YoutubeDirectExtractor.QualityOption(
                                selected.getContent(), useSeparate ? audioUrl : null,
                                info.getName(), resolution + (useSeparate
                                        ? " · فيديو وصوت منفصلان" : " · صوت وصورة مدمجان")));
                    }
                    if (options.isEmpty()) {
                        String manifest = isHttp(info.getHlsUrl()) ? info.getHlsUrl() : info.getDashMpdUrl();
                        if (isHttp(manifest)) options.add(new YoutubeDirectExtractor.QualityOption(
                                manifest, null, info.getName(), "جودة تلقائية · HLS/DASH"));
                    }
                }
                if (options.isEmpty()) throw new IOException(audioOnly
                        ? "المصدر لم يوفر مسارات صوت منفصلة" : "المصدر لم يوفر جودات فيديو متعددة");
                final List<YoutubeDirectExtractor.QualityOption> result = options;
                MAIN.post(() -> callback.onSuccess(result));
            } catch (Throwable error) {
                String reason = error.getMessage();
                if (reason == null || reason.trim().isEmpty()) reason = "تعذر استخراج الجودات المتاحة";
                final String message = reason;
                MAIN.post(() -> callback.onError(message));
            }
        });
    }

    private static List<VideoStream> validVideo(List<VideoStream> source) {
        List<VideoStream> result = new ArrayList<>();
        if (source == null) return result;
        for (VideoStream stream : source) {
            if (stream != null && stream.isUrl() && isHttp(stream.getContent())) result.add(stream);
        }
        return result;
    }

    private static List<AudioStream> validAudio(List<AudioStream> source) {
        List<AudioStream> result = new ArrayList<>();
        if (source == null) return result;
        for (AudioStream stream : source) {
            if (stream != null && stream.isUrl() && isHttp(stream.getContent())) result.add(stream);
        }
        return result;
    }

    private static int height(VideoStream stream) {
        if (stream == null || stream.getResolution() == null) return 0;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(\\d+)").matcher(stream.getResolution());
        int value = 0;
        while (matcher.find()) {
            try { value = Integer.parseInt(matcher.group(1)); }
            catch (NumberFormatException ignored) { }
        }
        return value;
    }

    private static boolean isHttp(String value) {
        return value != null && (value.startsWith("https://") || value.startsWith("http://"));
    }
}
