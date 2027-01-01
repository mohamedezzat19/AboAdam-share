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

    @Override public byte[] processCommandApdu(byte[] commandApdu, Bundle extras) {
        if (commandApdu == null) return status(0x6F00);
        if (startsWith(commandApdu, SELECT_PREFIX) && contains(commandApdu, hex(AID))) {
            return status(0x9000);
        }
        if (Arrays.equals(commandApdu, GET_INVITE)) {
            SharedPreferences prefs = getSharedPreferences("transfer_service_state", MODE_PRIVATE);
            String invite = prefs.getString("invite", "");
            if (!prefs.getBoolean("running", false) || !invite.startsWith("aboadamshare://pair?"))
                return status(0x6985);
            byte[] payload = invite.getBytes(StandardCharsets.UTF_8);
            if (payload.length > 240) return status(0x6A84);
            byte[] response = Arrays.copyOf(payload, payload.length + 2);
            response[payload.length] = (byte) 0x90;
            response[payload.length + 1] = 0x00;
            return response;
        }
        return status(0x6D00);
    }

    @Override public void onDeactivated(int reason) { }

    private static byte[] status(int value) {
        return new byte[]{(byte) (value >> 8), (byte) value};
    }
    private static boolean startsWith(byte[] value, byte[] prefix) {
        if (value.length < prefix.length) return false;
        for (int i = 0; i < prefix.length; i++) if (value[i] != prefix[i]) return false;
        return true;
    }
    private static boolean contains(byte[] value, byte[] part) {
        outer: for (int i = 0; i <= value.length - part.length; i++) {
            for (int j = 0; j < part.length; j++) if (value[i + j] != part[j]) continue outer;
            return true;
        }
        return false;
    }
    private static byte[] hex(String value) {
        byte[] out = new byte[value.length() / 2];
        for (int i = 0; i < out.length; i++)
            out[i] = (byte) Integer.parseInt(value.substring(i * 2, i * 2 + 2), 16);
        return out;
    }
}
