package kr.co.eduinsoft.eduops.preference.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

public record UserListPreferenceRecord(
        UUID userId,
        String menuKey,
        String historyType,
        String visibleColumns,
        int pageSize,
        OffsetDateTime updatedAt
) {
}
