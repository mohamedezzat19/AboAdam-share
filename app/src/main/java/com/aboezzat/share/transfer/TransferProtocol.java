package com.aboezzat.share.transfer;

/**
 * Versioned, transport-neutral rules for chunked LAN file transfer.
 *
 * Networking, pairing, and socket binding are implemented by a separate
 * transport layer; this class only defines the safe wire-level limits.
 */
public final class TransferProtocol {
    public static final int VERSION = 1;
    public static final int CHUNK_SIZE_BYTES = 1024 * 1024;
    public static final int MAX_CONTROL_MESSAGE_BYTES = 64 * 1024;
    public static final String HEADER_VERSION = "X-AboAdam-Transfer-Version";
    public static final String HEADER_TRANSFER_ID = "X-AboAdam-Transfer-Id";
    public static final String HEADER_FILE_SHA256 = "X-AboAdam-File-SHA256";
    public static final String HEADER_CHUNK_OFFSET = "X-AboAdam-Chunk-Offset";

    private TransferProtocol() { }

    /**
     * Validates one chunk before it is written to a temporary destination file.
     * All non-final chunks must use the negotiated fixed chunk size.
     */
    public static void validateChunk(long fileSize, long offset, int chunkLength) {
        if (fileSize < 0 || offset < 0 || chunkLength <= 0) {
            throw new IllegalArgumentException("Invalid chunk range");
        }
        if (chunkLength > CHUNK_SIZE_BYTES) {
            throw new IllegalArgumentException("Chunk exceeds the protocol limit");
        }
        if (offset > fileSize || chunkLength > fileSize - offset) {
            throw new IllegalArgumentException("Chunk extends beyond the file");
        }
        if (offset % CHUNK_SIZE_BYTES != 0) {
            throw new IllegalArgumentException("Chunk offset is not aligned");
        }
        long remaining = fileSize - offset;
        if (remaining > CHUNK_SIZE_BYTES && chunkLength != CHUNK_SIZE_BYTES) {
            throw new IllegalArgumentException("Non-final chunk must be full-sized");
        }
        if (remaining <= CHUNK_SIZE_BYTES && chunkLength != remaining) {
            throw new IllegalArgumentException("Final chunk length does not match remaining bytes");
        }
    }

    /** Returns the next safe resume offset, rounded down to a chunk boundary. */
    public static long resumeOffset(long persistedBytes, long fileSize) {
        if (fileSize < 0 || persistedBytes < 0 || persistedBytes > fileSize) {
            throw new IllegalArgumentException("Invalid resume position");
        }
        if (persistedBytes == fileSize) return fileSize;
        return (persistedBytes / CHUNK_SIZE_BYTES) * CHUNK_SIZE_BYTES;
    }
}
