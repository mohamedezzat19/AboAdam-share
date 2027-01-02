package com.aboezzat.share.transfer;

import android.net.Uri;

import java.nio.charset.StandardCharsets;

/**
 * Canonical validation for short-lived AboAdam Share pairing invitations.
 * Shared by NFC reader, HCE host, and browser pairing entry points.
 */
public final class PairingInviteValidator {
    private static final int MAX_INVITE_BYTES = 220;
    private static final int REQUIRED_QUERY_FIELDS = 4;

    private PairingInviteValidator() { }

    public static boolean isValid(String invite) {
        if (invite == null || invite.isEmpty()
                || invite.getBytes(StandardCharsets.UTF_8).length > MAX_INVITE_BYTES) return false;
        for (int i = 0; i < invite.length(); i++) {
            char c = invite.charAt(i);
            if (c <= 0x20 || c == 0x7f || c == '\\' || c == '<' || c == '>' || c == '"') return false;
        }
        try {
            Uri uri = Uri.parse(invite);
            if (!"aboadamshare".equals(uri.getScheme())
                    || !"pair".equals(uri.getHost())
                    || uri.getPort() != -1
                    || uri.getUserInfo() != null
                    || (uri.getPath() != null && !uri.getPath().isEmpty())
                    || uri.getFragment() != null
                    || uri.getQueryParameterNames().size() != REQUIRED_QUERY_FIELDS
                    || uri.getQueryParameters("host").size() != 1
                    || uri.getQueryParameters("port").size() != 1
                    || uri.getQueryParameters("secret").size() != 1
                    || uri.getQueryParameters("version").size() != 1) return false;

            String host = uri.getQueryParameter("host");
            String portText = uri.getQueryParameter("port");
            String secret = uri.getQueryParameter("secret");
            String version = uri.getQueryParameter("version");
            if (!isPrivateIpv4(host) || portText == null || portText.isEmpty()
                    || !portText.matches("^[1-9][0-9]{0,4}$")
                    || secret == null || !secret.matches("(?i)^[0-9a-f]{64}$")
                    || !String.valueOf(TransferProtocol.VERSION).equals(version)) return false;
            int port = Integer.parseInt(portText);
            return port >= 1 && port <= 65535;
        } catch (Exception invalid) {
            return false;
        }
    }

    private static boolean isPrivateIpv4(String host) {
        if (host == null || host.length() > 15) return false;
        String[] octets = host.split("\\\\.", -1);
        if (octets.length != 4) return false;
        int[] values = new int[4];
        for (int i = 0; i < 4; i++) {
            String part = octets[i];
            if (part.isEmpty() || part.length() > 3) return false;
            try {
                values[i] = Integer.parseInt(part);
            } catch (NumberFormatException invalid) {
                return false;
            }
            if (values[i] < 0 || values[i] > 255
                    || !String.valueOf(values[i]).equals(part)) return false;
        }
        boolean privateRange = values[0] == 10
                || (values[0] == 172 && values[1] >= 16 && values[1] <= 31)
                || (values[0] == 192 && values[1] == 168);
        return privateRange && values[3] != 0 && values[3] != 255;
    }
}
