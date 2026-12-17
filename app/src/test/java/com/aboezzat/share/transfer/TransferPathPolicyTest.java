package com.aboezzat.share.transfer;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;

import static org.junit.Assert.*;

public class TransferPathPolicyTest {
    @Test public void acceptsNestedRelativePath() {
        assertEquals("Photos/2026/image.jpg",
                TransferPathPolicy.validateRelativePath("Photos/2026/image.jpg"));
    }

    @Test public void rejectsTraversalAndAbsolutePaths() {
        String[] unsafe = {"../secret.txt", "Photos/../../secret.txt", "/etc/passwd",
                "C:/Windows/file.txt", "folder\\\\file.txt", "folder//file.txt",
                ".", "folder/.", "folder/..", "bad:name.txt"};
        for (String path : unsafe) {
            try {
                TransferPathPolicy.validateRelativePath(path);
                fail("Expected rejection for: " + path);
            } catch (IllegalArgumentException expected) {
                // Expected: untrusted sender paths must never be accepted.
            }
        }
    }

    @Test public void rejectsControlCharactersAndOversizedSegments() {
        try {
            TransferPathPolicy.validateRelativePath("folder/line\nfeed.txt");
            fail("Control character accepted");
        } catch (IllegalArgumentException expected) { }

        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 256; i++) longName.append('a');
        try {
            TransferPathPolicy.validateRelativePath(longName.toString());
            fail("Oversized segment accepted");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void resolvesOnlyInsideDestination() throws Exception {
        File root = new File(System.getProperty("java.io.tmpdir"), "aboadam-transfer-test");
        File target = TransferPathPolicy.resolveInside(root, "docs/report.pdf");
        assertTrue(target.getCanonicalPath().startsWith(root.getCanonicalPath() + File.separator));
    }

    @Test public void computesKnownSha256() throws Exception {
        byte[] input = "abc".getBytes("UTF-8");
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                TransferPathPolicy.sha256(new ByteArrayInputStream(input)));
    }

    @Test public void validatesSha256Shape() {
        assertTrue(TransferPathPolicy.isSha256(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"));
        assertFalse(TransferPathPolicy.isSha256("abc"));
        assertFalse(TransferPathPolicy.isSha256(null));
    }
}
