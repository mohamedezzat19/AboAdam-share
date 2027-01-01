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

/** Time-limited NFC reader used by the sender while the pairing chooser is open. */
public final class NfcTapReader implements NfcAdapter.ReaderCallback {
    public interface Listener {
        void onInvite(String invite);
        void onError(String message);
    }
    private static final byte[] SELECT = hex("00A4040009" + NfcTapHostService.AID + "00");
    private static final byte[] READ_INVITE = hex("00CA000000");
    private final Activity activity;
    private final Listener listener;
    private final NfcAdapter adapter;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean active;

    public NfcTapReader(Activity activity, Listener listener) {
        this.activity = activity;
        this.listener = listener;
        this.adapter = NfcAdapter.getDefaultAdapter(activity);
    }

    public boolean start() {
        if (adapter == null) {
            listener.onError("هذا الهاتف لا يحتوي على NFC");
            return false;
        }
        if (!adapter.isEnabled()) {
            listener.onError("فعّل NFC من إعدادات الهاتف أولاً");
            return false;
        }
        try {
            adapter.enableReaderMode(activity, this,
                    NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
                    null);
            active = true;
            handler.postDelayed(this::stop, 45_000L);
            return true;
        } catch (SecurityException error) {
            listener.onError("تعذّر تشغيل قارئ NFC");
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
        IsoDep iso = IsoDep.get(tag);
        if (iso == null) return;
        try {
            iso.connect();
            iso.setTimeout(4000);
            byte[] selected = iso.transceive(SELECT);
            if (!hasSuccessStatus(selected)) throw new IOException("AboAdam Share NFC service not found");
            byte[] response = iso.transceive(READ_INVITE);
            if (!hasSuccessStatus(response) || response.length <= 2)
                throw new IOException("الجهاز القريب غير جاهز للاستقبال");
            String invite = new String(Arrays.copyOf(response, response.length - 2), StandardCharsets.UTF_8);
            if (!invite.startsWith("aboadamshare://pair?"))
                throw new IOException("بيانات الاقتران المستلمة غير صالحة");
            handler.post(() -> {
                stop();
                listener.onInvite(invite);
            });
        } catch (Exception error) {
            handler.post(() -> listener.onError("لم يكتمل اتصال NFC. قرّب ظهر الهاتفين وحاول مجددًا."));
        } finally {
            try { iso.close(); } catch (Exception ignored) { }
        }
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
