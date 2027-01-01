package com.aboezzat.share.transfer;

import android.nfc.cardemulation.HostApduService;
import android.os.Bundle;
import android.content.SharedPreferences;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * NFC card-emulation endpoint for AboAdam Share tap pairing.
 * The receiver advertises only its short-lived, authenticated LAN invite;
 * file bytes continue over the existing encrypted transfer channel.
 */
public final class NfcTapHostService extends HostApduService {
    public static final String AID = "F041424F4144414D01";
    private static final byte[] SELECT_PREFIX = hex("00A40400");
    private static final byte[] GET_INVITE = hex("00CA000000");
    private static final int MAX_INVITE_BYTES = 220;
    private static final long INVITE_TTL_MS = 10 * 60 * 1000L;
    private static volatile long lastReadAt;

    @Override public byte[] processCommandApdu(byte[] commandApdu, Bundle extras) {
        if (commandApdu == null) return status(0x6F00);
        if (isSelectAid(commandApdu)) return status(0x9000);
        if (Arrays.equals(commandApdu, GET_INVITE)) {
            long now = android.os.SystemClock.elapsedRealtime();
            if (now - lastReadAt < 350L) return status(0x6985);
            lastReadAt = now;
            SharedPreferences prefs = getSharedPreferences("transfer_service_state", MODE_PRIVATE);
            String invite = prefs.getString("invite", "");
            long createdAt = prefs.getLong("invite_created_at", 0L);
            if (!prefs.getBoolean("running", false) || !isValidInvite(invite)
                    || createdAt <= 0L || System.currentTimeMillis() - createdAt > INVITE_TTL_MS)
                return status(0x6985);
            byte[] payload = invite.getBytes(StandardCharsets.UTF_8);
            if (payload.length > MAX_INVITE_BYTES) return status(0x6A84);
            byte[] response = Arrays.copyOf(payload, payload.length + 2);
            response[payload.length] = (byte) 0x90;
            response[payload.length + 1] = 0x00;
            return response;
        }
        return status(0x6D00);
    }

    @Override public void onDeactivated(int reason) { }

    private static boolean isSelectAid(byte[] apdu) {
        if (apdu.length != 5 + hex(AID).length + 1 || !startsWith(apdu, SELECT_PREFIX)) return false;
        int length = apdu[4] & 0xff;
        if (length != hex(AID).length || apdu.length != 6 + length) return false;
        for (int i = 0; i < length; i++) if (apdu[5 + i] != hex(AID)[i]) return false;
        return true;
    }
    private static boolean isValidInvite(String invite) {
        if (invite == null || invite.length() > MAX_INVITE_BYTES || !invite.startsWith("aboadamshare://pair?")) return false;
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

    private static byte[] status(int value) {
        return new byte[]{(byte) (value >> 8), (byte) value};
    }
    private static boolean startsWith(byte[] value, byte[] prefix) {
        if (value.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) if (value[i] != prefix[i]) return false;
        return true;
    }
    private static byte[] hex(String value) {
        byte[] out = new byte[value.length() / 2];
        for (int i = 0; i < out.length; i++)
            out[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        return out;
    }
}
