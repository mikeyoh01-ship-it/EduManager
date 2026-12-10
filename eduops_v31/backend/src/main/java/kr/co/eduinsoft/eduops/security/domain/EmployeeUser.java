package kr.co.eduinsoft.eduops.security.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

public record EmployeeUser(
        UUID id,
        String loginId,
        String displayName,
        String passwordHash,
        boolean active,
        boolean mustChangePassword,
        long authVersion,
        int failedLoginAttempts,
        OffsetDateTime lockedUntil,
        OffsetDateTime lastLoginAt,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
