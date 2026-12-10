package kr.co.eduinsoft.eduops.security.domain;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record AdminUserDto(
        UUID id,
        String loginId,
        String displayName,
        boolean active,
        boolean mustChangePassword,
        long authVersion,
        int failedLoginAttempts,
        OffsetDateTime lockedUntil,
        OffsetDateTime lastLoginAt,
        OffsetDateTime createdAt,
        List<String> roles
) {
}
