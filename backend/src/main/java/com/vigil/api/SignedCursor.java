package com.vigil.api;

import com.vigil.api.error.InvalidRequestException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.SecretKey;
import org.springframework.stereotype.Component;

@Component
public class SignedCursor {
    private static final int SIGNATURE_BYTES = 32;
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private final SecretKey key;

    SignedCursor(SecretKey key) {
        this.key = key;
    }

    public String encode(String purpose, UUID owner, byte[] payload) {
        return ENCODER.encodeToString(ByteBuffer.allocate(payload.length + SIGNATURE_BYTES)
                .put(payload).put(sign(purpose, owner, payload)).array());
    }

    public byte[] decode(String purpose, UUID owner, String cursor, int payloadBytes) {
        int totalBytes = payloadBytes + SIGNATURE_BYTES;
        if (cursor.length() != (totalBytes * 4 + 2) / 3) {
            throw new InvalidRequestException();
        }
        byte[] bytes;
        try {
            bytes = Base64.getUrlDecoder().decode(cursor);
        } catch (IllegalArgumentException ex) {
            throw new InvalidRequestException();
        }
        if (bytes.length != totalBytes || !ENCODER.encodeToString(bytes).equals(cursor)) {
            throw new InvalidRequestException();
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        byte[] payload = new byte[payloadBytes];
        byte[] signature = new byte[SIGNATURE_BYTES];
        buffer.get(payload).get(signature);
        if (!MessageDigest.isEqual(sign(purpose, owner, payload), signature)) {
            throw new InvalidRequestException();
        }
        return payload;
    }

    private byte[] sign(String purpose, UUID owner, byte[] payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            mac.update(purpose.getBytes(StandardCharsets.UTF_8));
            mac.update(ByteBuffer.allocate(2 * Long.BYTES)
                    .putLong(owner.getMostSignificantBits()).putLong(owner.getLeastSignificantBits()).array());
            return mac.doFinal(payload);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Cursor signing is unavailable.", ex);
        }
    }
}
