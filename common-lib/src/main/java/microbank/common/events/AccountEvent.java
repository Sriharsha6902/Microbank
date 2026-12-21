package microbank.common.events;

import java.time.Instant;

public record AccountEvent(
        String eventId,
        String eventType,
        String accountId,
        String username,
        String email,
        String fullName,
        Instant occurredAt
) {
}
