package com.vigil.reporting;

import com.vigil.api.SignedCursor;
import com.vigil.api.error.InvalidRequestException;
import com.vigil.reporting.api.TimeWindow;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
class HistoryCursor {
    private static final String PURPOSE = "vigil/monitors/checks/v1\0";
    private static final int PAYLOAD_BYTES = 4 * Long.BYTES + 3 * (Long.BYTES + Integer.BYTES);
    private final SignedCursor signer;

    HistoryCursor(SignedCursor signer) {
        this.signer = signer;
    }

    String encode(UUID owner, UUID monitor, TimeWindow window, Instant completedAt, UUID checkId) {
        ByteBuffer buffer = ByteBuffer.allocate(PAYLOAD_BYTES);
        putUuid(buffer, monitor);
        putInstant(buffer, window.from());
        putInstant(buffer, window.to());
        putInstant(buffer, completedAt);
        putUuid(buffer, checkId);
        return signer.encode(PURPOSE, owner, buffer.array());
    }

    Position decode(UUID owner, UUID monitor, String cursor) {
        ByteBuffer buffer = ByteBuffer.wrap(signer.decode(PURPOSE, owner, cursor, PAYLOAD_BYTES));
        if (!monitor.equals(getUuid(buffer))) {
            throw new InvalidRequestException();
        }
        TimeWindow window = new TimeWindow(getInstant(buffer), getInstant(buffer));
        return new Position(window, getInstant(buffer), getUuid(buffer));
    }

    private static void putUuid(ByteBuffer buffer, UUID id) {
        buffer.putLong(id.getMostSignificantBits()).putLong(id.getLeastSignificantBits());
    }

    private static UUID getUuid(ByteBuffer buffer) {
        return new UUID(buffer.getLong(), buffer.getLong());
    }

    private static void putInstant(ByteBuffer buffer, Instant time) {
        buffer.putLong(time.getEpochSecond()).putInt(time.getNano());
    }

    private static Instant getInstant(ByteBuffer buffer) {
        return Instant.ofEpochSecond(buffer.getLong(), buffer.getInt());
    }

    record Position(TimeWindow window, Instant completedAt, UUID checkId) {}
}
