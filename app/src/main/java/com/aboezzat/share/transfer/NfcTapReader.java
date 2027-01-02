package com.aboezzat.share.transfer;

import android.app.Activity;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.tech.IsoDep;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/** Time-limited NFC reader used by the sender while the pairing chooser is open. */
public final class NfcTapReader implements NfcAdapter.ReaderCallback {
    public interface Listener {
        void onInvite(String invite);
        void onError(String message);
        default void onTimeout() {
            onError("انتهت مهلة NFC. حاول تقريب الهاتفين مرة أخرى.");
        }
    }

    private static final byte[] SELECT = hex("00A4040009" + NfcTapHostService.AID + "00");
    private static final byte[] READ_INVITE = hex("00CA000000");
    private static final int MAX_INVITE_BYTES = 220;
    private static final int ISO_DEP_TIMEOUT_MS = 6000;
    private static final long DEFAULT_TIMEOUT_MS = 45_000L;
    private static final long MIN_TIMEOUT_MS = 5_000L;
    private static final long MAX_TIMEOUT_MS = 120_000L;
    private static final long MIN_TAG_INTERVAL_MS = 700L;

    private final Activity activity;
    private final Listener listener;
    private final NfcAdapter adapter;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AtomicBoolean completed = new AtomicBoolean(false);
    private final AtomicLong lastTagAt = new AtomicLong(0L);
    private volatile boolean active;
    private final Runnable timeoutTask;

    public NfcTapReader(Activity activity, Listener listener) {
        if (activity == null) throw new IllegalArgumentException("Activity is required");
        if (listener == null) throw new IllegalArgumentException("Listener is required");
        this.activity = activity;
        this.listener = listener;
        this.adapter = NfcAdapter.getDefaultAdapter(activity);
        this.timeoutTask = () -> {
            if (active && completed.compareAndSet(false, true)) {
                stop();
                this.listener.onTimeout();
            }
        };
    }

    public boolean start() {
        return start(DEFAULT_TIMEOUT_MS);
    }

    public boolean start(long timeoutMs) {
        if (adapter == null) {
            notifyError("هذا الهاتف لا يحتوي على NFC");
            return false;
        }
        if (!adapter.isEnabled()) {
            notifyError("فعّل NFC من إعدادات الهاتف أولاً");
            return false;
        }
        if (activity.isFinishing() || activity.isDestroyed()) {
            notifyError("تعذّر تشغيل NFC بعد إغلاق شاشة الإرسال");
            return false;
        }
        stop();
        completed.set(false);
        lastTagAt.set(0L);
        active = true;
        try {
            int flags = NfcAdapter.FLAG_READER_NFC_A
                    | NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK
                    | NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS;
            adapter.enableReaderMode(activity, this, flags, null);
            handler.postDelayed(timeoutTask,
                    Math.max(MIN_TIMEOUT_MS, Math.min(timeoutMs, MAX_TIMEOUT_MS)));
            return true;
        } catch (Exception error) {
            active = false;
            handler.removeCallbacks(timeoutTask);
            notifyError("تعذّر تشغيل قارئ NFC: "
                    + (error.getMessage() == null ? "تحقق من إعدادات NFC" : error.getMessage()));
            return false;
        }
    }

    public void stop() {
        handler.removeCallbacks(timeoutTask);
        boolean wasActive = active;
        active = false;
        if (wasActive && adapter != null) {
            try {
                adapter.disableReaderMode(activity);
            } catch (Exception ignored) {
                // Activity may already be leaving the foreground.
            }
        }
    }

    @Override
    public void onTagDiscovered(Tag tag) {
        if (!active || completed.get() || tag == null) return;
        long now = android.os.SystemClock.elapsedRealtime();
        long previous = lastTagAt.get();
        if (now - previous < MIN_TAG_INTERVAL_MS || !lastTagAt.compareAndSet(previous, now)) return;

        IsoDep iso = IsoDep.get(tag);
        if (iso == null) {
            postRetryableError("الهاتف القريب لا يعلن خدمة AboAdam Share عبر NFC.");
            return;
        }

        try {
            iso.connect();
            iso.setTimeout(ISO_DEP_TIMEOUT_MS);
            byte[] selected = iso.transceive(SELECT);
            if (!hasSuccessStatus(selected)) {
                throw new IOException("AboAdam Share NFC service not found");
            }

            byte[] response = iso.transceive(READ_INVITE);
            if (!hasSuccessStatus(response) || response.length <= 2
                    || response.length - 2 > MAX_INVITE_BYTES) {
                throw new IOException("الجهاز القريب غير جاهز للاستقبال");
            }

            String invite = decodeInvite(response, response.length - 2);
            if (!isValidInvite(invite)) {
                throw new IOException("بيانات الاقتران المستلمة غير صالحة");
            }

            handler.post(() -> {
                if (!active || !completed.compareAndSet(false, true)) return;
                stop();
                listener.onInvite(invite);
            });
        } catch (Exception error) {
            postRetryableError("لم يكتمل اتصال NFC. قرّب ظهر الهاتفين وحاول مجددًا.");
        } finally {
            try {
                iso.close();
            } catch (Exception ignored) {
                // Closing a failed NFC link is best-effort.
            }
        }
    }

    private void postRetryableError(String message) {
        handler.post(() -> {
            if (active && !completed.get()) listener.onError(message);
        });
    }

    private void notifyError(String message) {
        handler.post(() -> listener.onError(message));
    }

    private static String decodeInvite(byte[] response, int length)
            throws CharacterCodingException {
        return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(response, 0, length))
                .toString();
    }

    private static boolean isValidInvite(String invite) {
        if (invite == null || invite.isEmpty() || invite.length() > MAX_INVITE_BYTES
                || invite.indexOf('\n') >= 0 || invite.indexOf('\r') >= 0) {
            return false;
        }
        try {
            android.net.Uri uri = android.net.Uri.parse(invite);
            if (uri.getQueryParameters("host").size() != 1
                    || uri.getQueryParameters("port").size() != 1
                    || uri.getQueryParameters("secret").size() != 1
                    || uri.getQueryParameters("version").size() != 1) return false;
            String host = uri.getQueryParameter("host");
            String portValue = uri.getQueryParameter("port");
            String secret = uri.getQueryParameter("secret");
            String version = uri.getQueryParameter("version");
            int port = Integer.parseInt(portValue);
            return "aboadamshare".equals(uri.getScheme())
                    && "pair".equals(uri.getHost())
                    && uri.getUserInfo() == null
                    && uri.getFragment() == null
                    && uri.getEncodedQuery() != null
                    && String.valueOf(TransferProtocol.VERSION).equals(version)
                    && isPrivateIpv4(host)
                    && port > 0 && port <= 65535
                    && secret != null && secret.matches("(?i)^[0-9a-f]{64}$");
        } catch (Exception invalid) {
            return false;
        }
    }

    private static boolean isPrivateIpv4(String host) {
        if (host == null || host.length() > 15) return false;
        String[] octets = host.split("\\.", -1);
        if (octets.length != 4) return false;
        for (String octet : octets) {
            if (octet.isEmpty() || octet.length() > 3) return false;
            int value;
            try {
                value = Integer.parseInt(octet);
            } catch (NumberFormatException invalid) {
                return false;
            }
            if (value < 0 || value > 255 || !String.valueOf(value).equals(octet)) return false;
        }
        int first = Integer.parseInt(octets[0]);
        int second = Integer.parseInt(octets[1]);
        boolean privateRange = first == 10 || (first == 172 && second >= 16 && second <= 31)
                || (first == 192 && second == 168);
        return privateRange && !host.endsWith(".0") && !host.endsWith(".255");
    }

    private static boolean hasSuccessStatus(byte[] response) {
        int length = response == null ? 0 : response.length;
        return length >= 2 && response[length - 2] == (byte) 0x90
                && response[length - 1] == 0x00;
    }

    private static byte[] hex(String value) {
        if ((value.length() & 1) != 0) throw new IllegalArgumentException("Invalid hex length");
        byte[] out = new byte[value.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }
}
