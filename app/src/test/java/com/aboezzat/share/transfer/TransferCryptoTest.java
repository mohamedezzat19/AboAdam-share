package com.aboezzat.share.transfer;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public class TransferCryptoTest {
    @Test public void encryptsAndDecryptsChunk() throws Exception {
        byte[] secret = TransferCrypto.newPairingSecret();
        byte[] plain = "AboAdam Share secure transfer".getBytes("UTF-8");
        byte[] encrypted = TransferCrypto.encryptChunk(secret,
                "123e4567-e89b-12d3-a456-426614174000", "folder/file.bin", 0, plain);
        assertFalse(Arrays.equals(plain, encrypted));
        assertArrayEquals(plain, TransferCrypto.decryptChunk(secret,
                "123e4567-e89b-12d3-a456-426614174000", "folder/file.bin", 0, encrypted));
    }

    @Test public void rejectsModifiedCiphertext() throws Exception {
        byte[] secret = TransferCrypto.newPairingSecret();
        byte[] encrypted = TransferCrypto.encryptChunk(secret, "transfer-1",
                "file.bin", 0, new byte[]{1, 2, 3});
        encrypted[encrypted.length - 1] ^= 1;
        try {
            TransferCrypto.decryptChunk(secret, "transfer-1", "file.bin", 0, encrypted);
            fail("Modified ciphertext must fail authentication");
        } catch (java.security.GeneralSecurityException expected) { }
    }

    @Test public void bindsCiphertextToPathAndOffset() throws Exception {
        byte[] secret = TransferCrypto.newPairingSecret();
        byte[] encrypted = TransferCrypto.encryptChunk(secret, "transfer-1",
                "folder/a.bin", 0, new byte[]{1, 2, 3});
        try {
            TransferCrypto.decryptChunk(secret, "transfer-1", "folder/b.bin", 0, encrypted);
            fail("Wrong path must fail authentication");
        } catch (java.security.GeneralSecurityException expected) { }
        try {
            TransferCrypto.decryptChunk(secret, "transfer-1", "folder/a.bin", 1, encrypted);
            fail("Wrong offset must fail authentication");
        } catch (java.security.GeneralSecurityException expected) { }
    }
}
