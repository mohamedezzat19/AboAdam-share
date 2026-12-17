package com.aboezzat.share.transfer;

import org.junit.Test;
import java.io.File;
import java.io.FileInputStream;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import static org.junit.Assert.*;

public class TransferFileAssemblerTest {
    @Test public void assemblesAndVerifiesFile() throws Exception {
        File root = Files.createTempDirectory("aboadam-transfer").toFile();
        byte[] content = "AboAdam Share file transfer".getBytes("UTF-8");
        String hash = sha256(content);
        TransferManifest.Entry entry = new TransferManifest.Entry("docs/report.txt", content.length, hash);
        TransferFileAssembler assembler = new TransferFileAssembler(root,
                "123e4567-e89b-12d3-a456-426614174000", entry);
        assembler.writeChunk(0, content);
        File result = assembler.finish();
        assertTrue(result.isFile());
        assertArrayEquals(content, Files.readAllBytes(result.toPath()));
        assertTrue(assembler.isComplete());
    }

    @Test public void refusesWrongDigestAndDoesNotPublishFile() throws Exception {
        File root = Files.createTempDirectory("aboadam-transfer-bad").toFile();
        byte[] content = new byte[]{1, 2, 3};
        String wrongHash = sha256(new byte[]{3, 2, 1});
        TransferManifest.Entry entry = new TransferManifest.Entry("bad.bin", 3, wrongHash);
        TransferFileAssembler assembler = new TransferFileAssembler(root,
                "123e4567-e89b-12d3-a456-426614174000", entry);
        assembler.writeChunk(0, content);
        try {
            assembler.finish();
            fail("Wrong digest must not be published");
        } catch (java.io.IOException expected) { }
        assertFalse(new File(root, "bad.bin").exists());
    }

    @Test public void rejectsOutOfOrderChunks() throws Exception {
        File root = Files.createTempDirectory("aboadam-transfer-order").toFile();
        byte[] content = new byte[]{1, 2, 3};
        TransferManifest.Entry entry = new TransferManifest.Entry("a.bin", 3, sha256(content));
        TransferFileAssembler assembler = new TransferFileAssembler(root,
                "123e4567-e89b-12d3-a456-426614174000", entry);
        try {
            assembler.writeChunk(1, content);
            fail("Out-of-order chunk accepted");
        } catch (java.io.IOException expected) { }
        assembler.close();
    }

    private static String sha256(byte[] bytes) throws Exception {
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
        StringBuilder value = new StringBuilder();
        for (byte b : digest) value.append(String.format("%02x", b & 0xff));
        return value.toString();
    }
}
