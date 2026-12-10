package kr.co.eduinsoft.eduops.common.api;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

public record ApiPageResponse<T>(
        List<T> rows,
        long totalCount,
        Map<String, Object> totals,
        Map<String, Long> missingCounts,
        int page,
        int size,
        OffsetDateTime asOf
) {
}
