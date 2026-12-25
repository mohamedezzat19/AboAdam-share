package com.aboezzat.share;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.util.zip.GZIPInputStream;

/** Applies a verified AOD1 delta to the currently installed base APK. */
public final class ApkDeltaPatcher {
    private static final int MAX_OPERATIONS = 2_000_000;
    private static final int MAX_DATA_BLOCK = 16 * 1024 * 1024;

    private ApkDeltaPatcher() {}

    public static boolean apply(File baseApk, File patchFile, File outputApk) throws Exception {
        if (baseApk == null || !baseApk.isFile() || !patchFile.isFile()) {
            throw new IllegalArgumentException("Missing delta input");
        }
        if (outputApk.exists() && !outputApk.delete()) {
            throw new IllegalStateException("Cannot clear old delta output");
        }

        byte[] expectedHash;
        long expectedSize;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new GZIPInputStream(new FileInputStream(patchFile), 64 * 1024)));
             RandomAccessFile base = new RandomAccessFile(baseApk, "r");
             FileOutputStream out = new FileOutputStream(outputApk)) {
            byte[] magic = new byte[4];
            in.readFully(magic);
            if (magic[0] != 'A' || magic[1] != 'O' || magic[2] != 'D' || magic[3] != '1') {
                throw new IllegalStateException("Unknown delta format");
            }
            expectedSize = in.readLong();
            expectedHash = new byte[32];
            in.readFully(expectedHash);
            int count = in.readInt();
            if (expectedSize <= 0 || count < 0 || count > MAX_OPERATIONS) {
                throw new IllegalStateException("Invalid delta header");
            }

            byte[] buffer = new byte[64 * 1024];
            long written = 0;
            for (int i = 0; i < count; i++) {
                int type = in.readUnsignedByte();
                if (type == 0) {
                    long offset = in.readLong();
                    int length = in.readInt();
                    if (offset < 0 || length <= 0 || offset + (long) length > base.length()
                            || written + length > expectedSize) {
                        throw new IllegalStateException("Invalid COPY operation");
                    }
                    base.seek(offset);
                    int remaining = length;
                    while (remaining > 0) {
                        int n = base.read(buffer, 0, Math.min(buffer.length, remaining));
                        if (n < 0) throw new IllegalStateException("Unexpected end of base APK");
                        out.write(buffer, 0, n);
                        remaining -= n;
                    }
                    written += length;
                } else if (type == 1) {
                    int length = in.readInt();
                    if (length <= 0 || length > MAX_DATA_BLOCK || written + length > expectedSize) {
                        throw new IllegalStateException("Invalid DATA operation");
                    }
                    int remaining = length;
                    while (remaining > 0) {
                        int n = in.read(buffer, 0, Math.min(buffer.length, remaining));
                        if (n < 0) throw new IllegalStateException("Truncated DATA operation");
                        out.write(buffer, 0, n);
                        remaining -= n;
                    }
                    written += length;
                } else {
                    throw new IllegalStateException("Unknown delta operation");
                }
            }
            out.getFD().sync();
            if (written != expectedSize || in.read() != -1) {
                throw new IllegalStateException("Delta output length mismatch");
            }
        } catch (Exception error) {
            outputApk.delete();
            throw error;
        }

        byte[] actual = sha256(outputApk);
        if (!MessageDigest.isEqual(expectedHash, actual)) {
            outputApk.delete();
            throw new SecurityException("Reconstructed APK SHA-256 mismatch");
        }
        return true;
    }

    private static byte[] sha256(File file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buffer = new byte[128 * 1024];
            int n;
            while ((n = in.read(buffer)) != -1) digest.update(buffer, 0, n);
        }
        return digest.digest();
    }
}
