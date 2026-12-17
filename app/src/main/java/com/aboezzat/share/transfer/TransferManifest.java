package com.aboezzat.share.transfer;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Immutable description of a LAN transfer.
 *
 * The manifest contains relative paths only. It deliberately contains no
 * source URLs, cookies, authentication tokens, or destination filesystem paths.
 */
public final class TransferManifest {
    public static final int VERSION = 1;
    public static final int MAX_ENTRIES = 10000;
    public static final long MAX_TOTAL_BYTES = 1L << 40; // 1 TiB safety ceiling

    public static final class Entry {
        private final String relativePath;
        private final long sizeBytes;
        private final String sha256;

        public Entry(String relativePath, long sizeBytes, String sha256) {
            this.relativePath = TransferPathPolicy.validateRelativePath(relativePath);
            if (sizeBytes < 0) {
                throw new IllegalArgumentException("File size cannot be negative");
            }
            if (!TransferPathPolicy.isSha256(sha256)) {
                throw new IllegalArgumentException("A valid SHA-256 digest is required");
            }
            this.sizeBytes = sizeBytes;
            this.sha256 = sha256.toLowerCase(java.util.Locale.ROOT);
        }

        public String getRelativePath() { return relativePath; }
        public long getSizeBytes() { return sizeBytes; }
        public String getSha256() { return sha256; }
    }

    private final String transferId;
    private final String senderName;
    private final List<Entry> entries;
    private final long totalBytes;

    public TransferManifest(String transferId, String senderName, List<Entry> entries) {
        if (transferId == null || !transferId.matches(
                "(?i)^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")) {
            throw new IllegalArgumentException("Invalid transfer ID");
        }
        if (senderName == null || senderName.trim().isEmpty()
                || senderName.length() > 80) {
            throw new IllegalArgumentException("Invalid sender name");
        }
        if (entries == null || entries.isEmpty() || entries.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("Invalid transfer entry count");
        }

        Set<String> paths = new HashSet<>();
        List<Entry> safeEntries = new ArrayList<>(entries.size());
        long total = 0L;
        for (Entry entry : entries) {
            if (entry == null) throw new IllegalArgumentException("Missing transfer entry");
            String path = TransferPathPolicy.validateRelativePath(entry.getRelativePath());
            if (!paths.add(path)) {
                throw new IllegalArgumentException("Duplicate transfer path: " + path);
            }
            if (Long.MAX_VALUE - total < entry.getSizeBytes()) {
                throw new IllegalArgumentException("Transfer size overflow");
            }
            total += entry.getSizeBytes();
            if (total > MAX_TOTAL_BYTES) {
                throw new IllegalArgumentException("Transfer exceeds the size limit");
            }
            safeEntries.add(entry);
        }

        this.transferId = transferId.toLowerCase(java.util.Locale.ROOT);
        this.senderName = senderName.trim();
        this.entries = Collections.unmodifiableList(safeEntries);
        this.totalBytes = total;
    }

    public static TransferManifest create(String senderName, List<Entry> entries) {
        return new TransferManifest(UUID.randomUUID().toString(), senderName, entries);
    }

    public int getVersion() { return VERSION; }
    public String getTransferId() { return transferId; }
    public String getSenderName() { return senderName; }
    public List<Entry> getEntries() { return entries; }
    public long getTotalBytes() { return totalBytes; }
}
