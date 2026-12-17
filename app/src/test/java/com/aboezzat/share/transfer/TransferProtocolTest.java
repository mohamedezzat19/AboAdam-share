package com.aboezzat.share.transfer;

import org.junit.Test;
import static org.junit.Assert.*;

public class TransferProtocolTest {
    @Test public void acceptsFullAndFinalChunks() {
        TransferProtocol.validateChunk(TransferProtocol.CHUNK_SIZE_BYTES * 2L + 12L,
                0, TransferProtocol.CHUNK_SIZE_BYTES);
        TransferProtocol.validateChunk(TransferProtocol.CHUNK_SIZE_BYTES * 2L + 12L,
                TransferProtocol.CHUNK_SIZE_BYTES, TransferProtocol.CHUNK_SIZE_BYTES);
        TransferProtocol.validateChunk(TransferProtocol.CHUNK_SIZE_BYTES * 2L + 12L,
                TransferProtocol.CHUNK_SIZE_BYTES * 2L, 12);
    }

    @Test public void rejectsOutOfBoundsAndMisalignedChunks() {
        assertInvalid(100, 90, 11);
        assertInvalid(100, 1, 50);
        assertInvalid(100, 0, 101);
        assertInvalid(100, 0, 99);
    }

    @Test public void resumePositionRoundsDownToSafeChunkBoundary() {
        assertEquals(0, TransferProtocol.resumeOffset(100, 1000));
        assertEquals(TransferProtocol.CHUNK_SIZE_BYTES,
                TransferProtocol.resumeOffset(TransferProtocol.CHUNK_SIZE_BYTES + 99L,
                        TransferProtocol.CHUNK_SIZE_BYTES * 3L));
        assertEquals(100, TransferProtocol.resumeOffset(100, 100));
    }

    private static void assertInvalid(long size, long offset, int length) {
        try {
            TransferProtocol.validateChunk(size, offset, length);
            fail("Invalid chunk accepted");
        } catch (IllegalArgumentException expected) { }
    }
}
