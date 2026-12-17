package com.vigil.incidents;

import com.vigil.api.SignedCursor;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class IncidentCursor {
    private static final int PAYLOAD_BYTES = 3 * Long.BYTES + Integer.BYTES;
    private final SignedCursor signer;

    IncidentCursor(SignedCursor signer) {
        this.signer = signer;
    }

    String encode(UUID owner, UUID monitor, Instant openedAt, UUID incident) {
        byte[] payload = ByteBuffer.allocate(PAYLOAD_BYTES)
                .putLong(openedAt.getEpochSecond()).putInt(openedAt.getNano())
                .putLong(incident.getMostSignificantBits()).putLong(incident.getLeastSignificantBits()).array();
        return signer.encode(purpose(monitor), owner, payload);
    }

    Position decode(UUID owner, UUID monitor, String cursor) {
        ByteBuffer bytes = ByteBuffer.wrap(signer.decode(purpose(monitor), owner, cursor, PAYLOAD_BYTES));
        return new Position(Instant.ofEpochSecond(bytes.getLong(), bytes.getInt()), new UUID(bytes.getLong(), bytes.getLong()));
    }

    private static String purpose(UUID monitor) {
        return monitor == null ? "vigil/incidents/active/v1\0" : "vigil/monitors/incidents/v1\0" + monitor;
    }

    record Position(Instant openedAt, UUID incidentId) {}
}
