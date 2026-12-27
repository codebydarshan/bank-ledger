package com.bankledger.idempotency;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import com.bankledger.platform.ApiException;
import com.bankledger.platform.ErrorCode;

/** Who sent the request, its key, and a fingerprint (hash) of what it asks for. */
public record IdempotentRequest(String subject, String key, String hash) {

    /** The fields must say everything the request asks for, including the operation. */
    public static IdempotentRequest of(String subject, String header, Object... fields) {
        return new IdempotentRequest(subject, validKey(header), hash(fields));
    }

    private static String validKey(String header) {
        if (header == null || header.isBlank()) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_MISSING,
                    "Send an Idempotency-Key header with a new value for each payment.");
        }
        boolean quoted = header.length() >= 2 && header.startsWith("\"") && header.endsWith("\"");
        String key = quoted ? header.substring(1, header.length() - 1) : header;
        if (!key.matches("[A-Za-z0-9-]{16,64}")) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_INVALID,
                    "Idempotency-Key must be 16 to 64 letters, digits or hyphens.");
        }
        return key;
    }

    // Each field is written with its length, so "ab" + "c" and "a" + "bc" give different hashes.
    private static String hash(Object... fields) {
        StringBuilder text = new StringBuilder();
        for (Object field : fields) {
            text.append(field == null ? "null;" : field.toString().length() + ":" + field + ";");
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
