package com.aboezzat.share.transfer;

import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Authenticated encryption for transfer chunks. The 256-bit pairing secret
 * must be exchanged out-of-band (for example, by scanning a QR code).
 * Each encrypted chunk carries a fresh 96-bit nonce followed by AES-GCM data.
 */
public final class TransferCrypto {
    private static final int KEY_BYTES = 32;
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private TransferCrypto() { }

    public static byte[] newPairingSecret() {
        byte[] secret = new byte[KEY_BYTES];
        RANDOM.nextBytes(secret);
        return secret;
    }

    public static byte[] encryptChunk(byte[] secret, String transferId,
                                      String relativePath, long offset, byte[] plain)
            throws GeneralSecurityException {
        validateContext(secret, transferId, relativePath, offset, plain);
        byte[] nonce = new byte[NONCE_BYTES];
        RANDOM.nextBytes(nonce);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(secret, "AES"),
                new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD(aad(transferId, relativePath, offset));
        byte[] encrypted = cipher.doFinal(plain);
        byte[] envelope = Arrays.copyOf(nonce, nonce.length + encrypted.length);
        System.arraycopy(encrypted, 0, envelope, nonce.length, encrypted.length);
        return envelope;
    }

    public static byte[] decryptChunk(byte[] secret, String transferId,
                                      String relativePath, long offset, byte[] envelope)
            throws GeneralSecurityException {
        if (secret == null || secret.length != KEY_BYTES || envelope == null
                || envelope.length < NONCE_BYTES + 16) {
            throw new GeneralSecurityException("Invalid encrypted chunk");
        }
        TransferPathPolicy.validateRelativePath(relativePath);
        if (transferId == null || transferId.isEmpty() || offset < 0) {
            throw new GeneralSecurityException("Invalid chunk context");
        }
        byte[] nonce = Arrays.copyOfRange(envelope, 0, NONCE_BYTES);
        byte[] ciphertext = Arrays.copyOfRange(envelope, NONCE_BYTES, envelope.length);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(secret, "AES"),
                new GCMParameterSpec(TAG_BITS, nonce));
        cipher.updateAAD(aad(transferId, relativePath, offset));
        return cipher.doFinal(ciphertext);
    }

    private static void validateContext(byte[] secret, String transferId,
                                        String relativePath, long offset, byte[] plain) {
        if (secret == null || secret.length != KEY_BYTES) {
            throw new IllegalArgumentException("Pairing secret must be 256 bits");
        }
        if (transferId == null || transferId.isEmpty() || offset < 0 || plain == null) {
            throw new IllegalArgumentException("Invalid chunk context");
        }
        TransferPathPolicy.validateRelativePath(relativePath);
    }

    private static byte[] aad(String transferId, String relativePath, long offset) {
        String value = TransferProtocol.VERSION + "\n" + transferId + "\n"
                + relativePath + "\n" + offset;
        return value.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }
}
