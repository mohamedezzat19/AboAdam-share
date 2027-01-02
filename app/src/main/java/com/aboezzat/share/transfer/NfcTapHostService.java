package com.aboezzat.share.transfer;

import android.content.SharedPreferences;
import android.nfc.cardemulation.HostApduService;
import android.os.Bundle;
import android.os.SystemClock;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicLong;

/**
 * NFC card-emulation endpoint for AboAdam Share tap pairing.
 * Only a short-lived authenticated invite is exposed over NFC; file bytes
 * continue over the existing encrypted transfer channel.
 */
public final class NfcTapHostService extends HostApduService {
    public static final String AID = "F041424F4144414D01";

    private static final byte[] AID_BYTES = hex(AID);
    private static final byte[] SELECT_PREFIX = hex("00A40400");
    private static final byte[] GET_INVITE = hex("00CA000000");
    private static final int MAX_INVITE_BYTES = 220;
    private static final long INVITE_TTL_MS = 10 * 60 * 1000L;
    private static final long MIN_READ_INTERVAL_MS = 350L;
    private static final String PREFS_NAME = "transfer_service_state";
    private static final AtomicLong LAST_READ_AT = new AtomicLong(0L);

    @Override
    public byte[] processCommandApdu(byte[] commandApdu, Bundle extras) {
        if (commandApdu == null || commandApdu.length < 4) return status(0x6F00);
        if (isSelectAid(commandApdu)) return status(0x9000);
        if (!Arrays.equals(commandApdu, GET_INVITE)) return status(0x6D00);

        long nowElapsed = SystemClock.elapsedRealtime();
        long previous = LAST_READ_AT.get();
        if (nowElapsed - previous < MIN_READ_INTERVAL_MS
                || !LAST_READ_AT.compareAndSet(previous, nowElapsed)) {
            return status(0x6985);
        }

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        String invite = prefs.getString("invite", "");
        long createdAt = prefs.getLong("invite_created_at", 0L);
        long age = System.currentTimeMillis() - createdAt;
        if (!prefs.getBoolean("running", false) || !isValidInvite(invite)
                || createdAt <= 0L || age < 0L || age > INVITE_TTL_MS) {
            return status(0x6985);
        }

        byte[] payload = invite.getBytes(StandardCharsets.UTF_8);
        if (payload.length == 0 || payload.length > MAX_INVITE_BYTES) return status(0x6A84);
        byte[] response = Arrays.copyOf(payload, payload.length + 2);
        response[payload.length] = (byte) 0x90;
        response[payload.length + 1] = 0x00;
        return response;
    }

    @Override
    public void onDeactivated(int reason) {
        // No session state is retained between taps.
    }

    private static boolean isSelectAid(byte[] apdu) {
        if (apdu.length != 6 + AID_BYTES.length || !startsWith(apdu, SELECT_PREFIX)) return false;
        int aidLength = apdu[4] & 0xff;
        if (aidLength != AID_BYTES.length || apdu[apdu.length - 1] != 0x00) return false;
        for (int i = 0; i < aidLength; i++) {
            if (apdu[5 + i] != AID_BYTES[i]) return false;
        }
        return true;
    }

    private static boolean isValidInvite(String invite) {
        if (invite == null || invite.isEmpty() || invite.length() > MAX_INVITE_BYTES
                || !invite.startsWith("aboadamshare://pair?")) return false;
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
        int[] values = new int[4];
        for (int i = 0; i < octets.length; i++) {
            if (octets[i].isEmpty() || octets[i].length() > 3) return false;
            try {
                values[i] = Integer.parseInt(octets[i]);
            } catch (NumberFormatException invalid) {
                return false;
            }
            if (values[i] < 0 || values[i] > 255
                    || !String.valueOf(values[i]).equals(octets[i])) return false;
        }
        boolean privateRange = values[0] == 10
                || (values[0] == 172 && values[1] >= 16 && values[1] <= 31)
                || (values[0] == 192 && values[1] == 168);
        return privateRange && values[3] != 0 && values[3] != 255;
    }

    private static byte[] status(int value) {
        return new byte[]{(byte) (value >> 8), (byte) value};
    }

    private static boolean startsWith(byte[] value, byte[] prefix) {
        if (value.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) {
            if (value[i] != prefix[i]) return false;
        }
        return true;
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
