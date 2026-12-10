package kr.co.eduinsoft.eduops.common.api;

import java.util.Map;

public record ApiErrorResponse(
        String code,
        String message,
        Map<String, String> fieldErrors,
        String requestId
) {
}
