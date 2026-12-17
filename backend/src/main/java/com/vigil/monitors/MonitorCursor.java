package com.vigil.monitors;

import com.vigil.api.SignedCursor;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class MonitorCursor {
    private static final String PURPOSE = "vigil/monitors/list/v1\0";
    private static final int PAYLOAD_BYTES = Long.BYTES + Integer.BYTES + 2 * Long.BYTES;
    private final SignedCursor signer;

    MonitorCursor(SignedCursor signer) {
        this.signer = signer;
    }

    String encode(UUID owner, Monitor last) {
        Instant time = last.getCreatedAt();
        UUID id = last.getId();
        byte[] payload = ByteBuffer.allocate(PAYLOAD_BYTES)
                .putLong(time.getEpochSecond()).putInt(time.getNano())
                .putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits()).array();
        return signer.encode(PURPOSE, owner, payload);
    }

    Position decode(UUID owner, String cursor) {
        ByteBuffer fields = ByteBuffer.wrap(signer.decode(PURPOSE, owner, cursor, PAYLOAD_BYTES));
        return new Position(Instant.ofEpochSecond(fields.getLong(), fields.getInt()),
                new UUID(fields.getLong(), fields.getLong()));
    }

    record Position(Instant createdAt, UUID id) {}
}
