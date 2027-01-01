package com.aboezzat.share.transfer;

import android.app.Activity;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.tech.IsoDep;
import android.os.Handler;
import android.os.Looper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;

/** Time-limited NFC reader used by the sender while the pairing chooser is open. */
public final class NfcTapReader implements NfcAdapter.ReaderCallback {
    public interface Listener {
        void onInvite(String invite);
        void onError(String message);
        default void onTimeout() { onError("انتهت مهلة NFC. حاول تقريب الهاتفين مرة أخرى."); }
    }
    private static final byte[] SELECT = hex("00A4040009" + NfcTapHostService.AID + "00");
    private static final byte[] READ_INVITE = hex("00CA000000");
    private final Activity activity;
    private final Listener listener;
    private final NfcAdapter adapter;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile boolean active;
    private final AtomicBoolean completed = new AtomicBoolean(false);
    private static final long DEFAULT_TIMEOUT_MS = 45_000L;

    public NfcTapReader(Activity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
        this.adapter = NfcAdapter.getDefaultAdapter(activity);
    }

    public boolean start() { return start(DEFAULT_TIMEOUT_MS); }

    public boolean start(long timeoutMs) {
        if (adapter == null) {
            listener.onError("هذا الهاتف لا يحتوي على NFC");
            return false;
        }
        if (!adapter.isEnabled()) {
            listener.onError("فعّل NFC من إعدادات الهاتف أولاً");
            return false;
        }
        if (active) stop();
        completed.set(false);
        try {
            int flags = NfcAdapter.FLAG_READER_NFC_A
                    | NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
                    | NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS;
            adapter.enableReaderMode(activity, this, flags, null);
            active = true;
            handler.postDelayed(() -> {
                if (active && completed.compareAndSet(false, true)) {
                    stop();
                    listener.onTimeout();
                }
            }, Math.max(5_000L, Math.min(timeoutMs, 120_000L)));
            return true;
        } catch (Exception error) {
            active = false;
            listener.onError("تعذّر تشغيل قارئ NFC: " + (error.getMessage() == null ? "تحقق من إعدادات NFC" : error.getMessage()));
            return false;
        }
    }

    public void stop() {
        handler.removeCallbacksAndMessages(null);
        if (active && adapter != null) {
            try { adapter.disableReaderMode(activity); } catch (Exception ignored) { }
        }
        active = false;
    }

    @Override public void onTagDiscovered(Tag tag) {
        if (!active || completed.get()) return;
        IsoDep iso = IsoDep.get(tag);
        if (iso == null) {
            handler.post(() -> { if (active) listener.onError("الهاتف القريب لا يعلن خدمة AboAdam Share عبر NFC."); });
            return;
        }
        try {
            iso.connect();
            iso.setTimeout(6000);
            byte[] selected = iso.transceive(SELECT);
            if (!hasSuccessStatus(selected)) throw new IOException("AboAdam Share NFC service not found");
            byte[] response = iso.transceive(READ_INVITE);
            if (!hasSuccessStatus(response) || response.length <= 2)
                throw new IOException("الجهاز القريب غير جاهز للاستقبال");
            String invite = new String(Arrays.copyOf(response, response.length - 2), StandardCharsets.UTF_8);
            if (!isValidInvite(invite)) throw new IOException("بيانات الاقتران المستلمة غير صالحة");
            handler.post(() -> {
                if (!completed.compareAndSet(false, true)) return;
                stop();
                listener.onInvite(invite);
            });
        } catch (Exception error) {
            handler.post(() -> { if (active && !completed.get()) listener.onError("لم يكتمل اتصال NFC. قرّب ظهر الهاتفين وحاول مجددًا."); });
        } finally {
            try { iso.close(); } catch (Exception ignored) { }
        }
    }

    private static boolean isValidInvite(String invite) {
        if (invite == null || invite.length() > 220 || invite.indexOf('\\n') >= 0 || invite.indexOf('\\r') >= 0) return false;
        try {
            android.net.Uri uri = android.net.Uri.parse(invite);
            String host = uri.getQueryParameter("host");
            int port = Integer.parseInt(uri.getQueryParameter("port"));
            String secret = uri.getQueryParameter("secret");
            return "aboadamshare".equals(uri.getScheme()) && "pair".equals(uri.getHost())
                    && host != null && !host.isEmpty() && host.length() <= 64
                    && port > 0 && port <= 65535 && secret != null && secret.matches("[0-9a-fA-F]{64}");
        } catch (Exception invalid) { return false; }
    }

    private static boolean hasSuccessStatus(byte[] response) {
        int n = response == null ? 0 : response.length;
        return n >= 2 && response[n - 2] == (byte) 0x90 && response[n - 1] == 0x00;
    }
    private static byte[] hex(String value) {
        byte[] out = new byte[value.length() / 2];
        for (int i = 0; i < out.length; i++)
            out[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        return out;
    }
}
