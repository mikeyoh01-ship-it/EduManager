package kr.co.eduinsoft.eduops.audit.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

public record AuditEventRecord(
        Long id,
        UUID actorId,
        String actorLoginId,
        String action,
        String targetType,
        String targetId,
        String outcome,
        String requestId,
        String safeDetails,
        OffsetDateTime occurredAt
) {
}
