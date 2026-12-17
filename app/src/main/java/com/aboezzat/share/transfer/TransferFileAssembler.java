package com.aboezzat.share.transfer;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/**
 * Receives one manifest entry into an app-private staging file, supports
 * chunk-boundary resume, verifies the final SHA-256, then renames it into place.
 *
 * Use a fresh app-private root directory. Never point this class at shared
 * storage or a directory writable by unrelated apps.
 */
public final class TransferFileAssembler implements AutoCloseable {
    private final File root;
    private final File destination;
    private final File partial;
    private final TransferManifest.Entry entry;
    private final RandomAccessFile output;
    private long nextOffset;
    private boolean completed;
    private boolean closed;

    public TransferFileAssembler(File privateRoot, String transferId,
                                 TransferManifest.Entry entry) throws IOException {
        if (privateRoot == null || transferId == null || !transferId.matches(
                "(?i)^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
                || entry == null) {
            throw new IllegalArgumentException("Invalid transfer destination");
        }
        this.root = privateRoot.getCanonicalFile();
        if (!root.exists() && !root.mkdirs()) {
            throw new IOException("Cannot create private transfer root");
        }
        if (!root.isDirectory()) throw new IOException("Transfer root is not a directory");

        this.entry = entry;
        this.destination = TransferPathPolicy.resolveInside(root, entry.getRelativePath());
        File destinationParent = destination.getParentFile();
        if (destinationParent == null) throw new IOException("Missing destination parent");
        if (!destinationParent.exists() && !destinationParent.mkdirs()) {
            throw new IOException("Cannot create destination directory");
        }
        File canonicalParent = destinationParent.getCanonicalFile();
        requireInsideRoot(canonicalParent);
        if (destination.exists()) throw new IOException("Destination file already exists");

        File staging = new File(root, ".aboadam-staging/" + transferId.toLowerCase(java.util.Locale.ROOT));
        if (!staging.exists() && !staging.mkdirs()) throw new IOException("Cannot create staging directory");
        staging = staging.getCanonicalFile();
        requireInsideRoot(staging);
        if (!staging.isDirectory()) throw new IOException("Invalid staging directory");

        String pathKey = sha256Text(entry.getRelativePath());
        this.partial = new File(staging, pathKey + ".part").getCanonicalFile();
        requireInsideRoot(partial);
        this.output = new RandomAccessFile(partial, "rw");

        long existing = output.length();
        this.nextOffset = TransferProtocol.resumeOffset(existing, entry.getSizeBytes());
        if (existing != nextOffset) output.setLength(nextOffset);
        output.seek(nextOffset);
    }

    public synchronized long getNextOffset() { return nextOffset; }
    public synchronized long getFileSize() { return entry.getSizeBytes(); }
    public synchronized boolean isComplete() { return completed; }

    public synchronized void writeChunk(long offset, byte[] bytes) throws IOException {
        ensureOpen();
        if (bytes == null) throw new IllegalArgumentException("Chunk is missing");
        try {
            TransferProtocol.validateChunk(entry.getSizeBytes(), offset, bytes.length);
        } catch (IllegalArgumentException invalid) {
            throw new IOException("Invalid transfer chunk", invalid);
        }
        if (offset != nextOffset) throw new IOException("Unexpected chunk offset; resume from " + nextOffset);
        output.seek(offset);
        output.write(bytes);
        nextOffset += bytes.length;
    }

    /** Verifies size and digest before publishing the file at its final path. */
    public synchronized File finish() throws IOException {
        ensureOpen();
        if (nextOffset != entry.getSizeBytes() || output.length() != entry.getSizeBytes()) {
            throw new IOException("File transfer is incomplete");
        }
        output.getFD().sync();
        output.close();
        closed = true;

        String actual;
        try (FileInputStream input = new FileInputStream(partial)) {
            actual = TransferPathPolicy.sha256(input);
        }
        if (!entry.getSha256().equalsIgnoreCase(actual)) {
            throw new IOException("SHA-256 verification failed");
        }
        if (destination.exists()) throw new IOException("Destination file already exists");
        if (!partial.renameTo(destination)) throw new IOException("Cannot finalize received file");
        completed = true;
        return destination;
    }

    private void ensureOpen() throws IOException {
        if (closed || completed) throw new IOException("Transfer file is already closed");
    }

    private void requireInsideRoot(File file) throws IOException {
        String rootPath = root.getCanonicalPath();
        String filePath = file.getCanonicalPath();
        if (!filePath.equals(rootPath) && !filePath.startsWith(rootPath + File.separator)) {
            throw new SecurityException("Transfer staging path escapes private root");
        }
    }

    private static String sha256Text(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) hex.append(String.format(java.util.Locale.ROOT, "%02x", b & 0xff));
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }

    @Override public synchronized void close() throws IOException {
        if (!closed) {
            closed = true;
            output.close();
        }
    }
}
