package com.aboezzat.share.transfer;

import org.junit.Test;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

public class TransferManifestTest {
    private static final String HASH =
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad";
    private static final String ID = "123e4567-e89b-12d3-a456-426614174000";

    @Test public void createsManifestAndTotalsFiles() {
        TransferManifest manifest = TransferManifest.create("Phone",
                Arrays.asList(new TransferManifest.Entry("Photos/a.jpg", 10, HASH),
                        new TransferManifest.Entry("Docs/b.pdf", 25, HASH)));
        assertEquals(TransferManifest.VERSION, manifest.getVersion());
        assertEquals(35L, manifest.getTotalBytes());
        assertEquals(2, manifest.getEntries().size());
        assertEquals("Phone", manifest.getSenderName());
    }

    @Test public void rejectsDuplicatePaths() {
        try {
            new TransferManifest(ID, "Phone", Arrays.asList(
                    new TransferManifest.Entry("same.txt", 1, HASH),
                    new TransferManifest.Entry("same.txt", 2, HASH)));
            fail("Duplicate paths must be rejected");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void rejectsInvalidIdAndEmptyManifest() {
        try {
            new TransferManifest("not-an-id", "Phone",
                    Collections.singletonList(new TransferManifest.Entry("a.txt", 0, HASH)));
            fail("Invalid transfer ID accepted");
        } catch (IllegalArgumentException expected) { }

        try {
            new TransferManifest(ID, "Phone", Collections.<TransferManifest.Entry>emptyList());
            fail("Empty manifest accepted");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void rejectsInvalidHashAndNegativeSize() {
        try {
            new TransferManifest.Entry("a.txt", 1, "bad");
            fail("Invalid digest accepted");
        } catch (IllegalArgumentException expected) { }

        try {
            new TransferManifest.Entry("a.txt", -1, HASH);
            fail("Negative file size accepted");
        } catch (IllegalArgumentException expected) { }
    }

    @Test public void rejectsManifestSizeLimit() {
        try {
            new TransferManifest(ID, "Phone", Arrays.asList(
                    new TransferManifest.Entry("a.bin", TransferManifest.MAX_TOTAL_BYTES, HASH),
                    new TransferManifest.Entry("b.bin", 1, HASH)));
            fail("Oversized manifest accepted");
        } catch (IllegalArgumentException expected) { }
    }
}
