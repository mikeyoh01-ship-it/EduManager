package kr.co.eduinsoft.eduops.common.util;

import kr.co.eduinsoft.eduops.common.api.BusinessException;
import org.springframework.http.HttpStatus;

import java.util.Map;

public final class SortAllowlist {

    private SortAllowlist() {
    }

    public static String resolve(String sortParam, Map<String, String> allowlist, String defaultClause) {
        if (sortParam == null || sortParam.isBlank()) {
            return defaultClause;
        }
        String normalized = sortParam.trim();
        String clause = allowlist.get(normalized);
        if (clause == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_SORT", "허용되지 않은 정렬 기준입니다.");
        }
        return clause;
    }
}
