package com.aboezzat.share.transfer;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * Shared safety primitives for the local transfer protocol.
 *
 * Paths in a transfer manifest are always relative POSIX paths. They are never
 * trusted as filesystem paths until they have been validated and resolved
 * beneath the user-selected destination directory.
 */
public final class TransferPathPolicy {
    private static final int MAX_PATH_LENGTH = 4096;
    private static final int MAX_SEGMENT_LENGTH = 255;
    private static final int BUFFER_SIZE = 64 * 1024;

    private TransferPathPolicy() { }

    /** Validates a manifest path and returns its canonical slash-separated form. */
    public static String validateRelativePath(String path) {
        if (path == null || path.isEmpty()) {
            throw new IllegalArgumentException("Transfer path is empty");
        }
        if (path.length() > MAX_PATH_LENGTH) {
            throw new IllegalArgumentException("Transfer path is too long");
        }
        if (path.charAt(0) == '/' || path.charAt(0) == '\\'
                || path.matches("(?i)^[a-z]:.*")) {
            throw new IllegalArgumentException("Absolute paths are not allowed");
        }
        if (path.indexOf('\\') >= 0 || path.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("Invalid path separator or NUL character");
        }

        String[] segments = path.split("/", -1);
        for (String segment : segments) {
            if (segment.isEmpty() || ".".equals(segment) || "..".equals(segment)) {
                throw new IllegalArgumentException("Unsafe path segment");
            }
            if (segment.length() > MAX_SEGMENT_LENGTH) {
                throw new IllegalArgumentException("Path segment is too long");
            }
            if (segment.indexOf(':') >= 0) {
                throw new IllegalArgumentException("Colon is not allowed in transfer paths");
            }
            for (int i = 0; i < segment.length(); i++) {
                if (Character.isISOControl(segment.charAt(i))) {
                    throw new IllegalArgumentException("Control characters are not allowed");
                }
            }
        }
        return path;
    }

    /**
     * Resolves a validated relative path under root and rejects canonical-path
     * escapes. The caller must still avoid following pre-existing symlinks when
     * creating files (use fresh app-owned destination directories).
     */
    public static File resolveInside(File root, String relativePath) throws IOException {
        if (root == null) throw new IllegalArgumentException("Destination root is missing");
        String safePath = validateRelativePath(relativePath);
        File canonicalRoot = root.getCanonicalFile();
        File target = new File(canonicalRoot, safePath).getCanonicalFile();
        String rootPath = canonicalRoot.getPath();
        String rootPrefix = rootPath.endsWith(File.separator) ? rootPath : rootPath + File.separator;
        if (!target.getPath().startsWith(rootPrefix)) {
            throw new SecurityException("Transfer path escapes destination root");
        }
        return target;
    }

    public static boolean isSha256(String value) {
        return value != null && value.matches("(?i)^[0-9a-f]{64}$");
    }

    /** Computes SHA-256 without closing the caller-owned stream. */
    public static String sha256(InputStream input) throws IOException {
        if (input == null) throw new IllegalArgumentException("Input stream is missing");
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
        byte[] buffer = new byte[BUFFER_SIZE];
        int count;
        while ((count = input.read(buffer)) != -1) {
            if (count > 0) digest.update(buffer, 0, count);
        }
        byte[] bytes = digest.digest();
        StringBuilder result = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            result.append(String.format(Locale.ROOT, "%02x", value & 0xff));
        }
        return result.toString();
    }
}
