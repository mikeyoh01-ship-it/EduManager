package kr.co.eduinsoft.eduops.audit.web;

import jakarta.servlet.http.HttpServletResponse;
import kr.co.eduinsoft.eduops.audit.domain.AuditEventRecord;
import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import org.springframework.http.HttpStatus;
import kr.co.eduinsoft.eduops.common.util.CsvSafeUtil;
import kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/audit")
public class AuditController {

    private static final DateTimeFormatter TS_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final AuditService auditService;

    public AuditController(AuditService auditService) {
        this.auditService = auditService;
    }

    @GetMapping
    @RequirePermission(resource = "AUDIT", action = "READ")
    public ApiPageResponse<AuditEventRecord> list(
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String outcome,
            @RequestParam(required = false) String actor,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "occurredAt,desc") String sort
    ) {
        return auditService.search(action, outcome, actor, keyword, from, to, page, size, sort);
    }

    @GetMapping("/export")
    @RequirePermission(resource = "AUDIT", action = "DOWNLOAD")
    public void exportCsv(
            @AuthenticationPrincipal EduUserPrincipal principal,
            @RequestParam(required = false) String action,
            @RequestParam(required = false) String outcome,
            @RequestParam(required = false) String actor,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "occurredAt,desc") String sort,
            @RequestParam(required = false) List<String> columns,
            HttpServletResponse response
    ) throws IOException {
        List<String> selectedColumns = resolveExportColumns(columns);
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=\"audit-events.csv\"");
        try (PrintWriter writer = new PrintWriter(new OutputStreamWriter(response.getOutputStream(), StandardCharsets.UTF_8))) {
            auditService.streamExport(action, outcome, actor, keyword, from, to, sort, count -> {
                auditService.recordIndependent(principal.getId(), principal.getLoginId(), "AUDIT_EXPORT",
                        "AUDIT", null, "SUCCESS", Map.of("rowCount", count));
                writer.write('\uFEFF');
                writer.println(String.join(",", selectedColumns.stream().map(AuditController::headerLabel).map(CsvSafeUtil::escapeCsvCell).toList()));
            }, row -> {
                List<String> cells = selectedColumns.stream().map(col -> CsvSafeUtil.escapeCsvCell(cellValue(row, col))).toList();
                writer.println(String.join(",", cells));
            });
            if (writer.checkError()) throw new IOException("Audit CSV output failed");
        }
    }

    private static List<String> resolveExportColumns(List<String> requested) {
        List<String> allowed = List.of("occurredAt", "actorLoginId", "action", "outcome", "targetType", "targetId", "requestId", "safeDetails");
        if (requested == null) return allowed;
        if (requested.isEmpty() || !allowed.containsAll(requested) || requested.stream().distinct().count() != requested.size()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_AUDIT_COLUMNS", "감사 이력 출력 열을 확인하세요.");
        }
        return requested;
    }

    private static String headerLabel(String col) {
        Map<String, String> labels = new LinkedHashMap<>();
        labels.put("occurredAt", "발생시각");
        labels.put("actorLoginId", "수행자");
        labels.put("action", "행위");
        labels.put("outcome", "결과");
        labels.put("targetType", "대상유형");
        labels.put("targetId", "대상ID");
        labels.put("requestId", "요청ID");
        labels.put("safeDetails", "안전 상세정보");
        return labels.getOrDefault(col, col);
    }

    private static String cellValue(AuditEventRecord row, String col) {
        return switch (col) {
            case "occurredAt" -> row.occurredAt() == null ? "" : row.occurredAt().atZoneSameInstant(KoreanBusinessDate.SEOUL_ZONE).format(TS_FMT);
            case "actorLoginId" -> row.actorLoginId() == null ? "" : row.actorLoginId();
            case "action" -> row.action() == null ? "" : row.action();
            case "outcome" -> row.outcome() == null ? "" : row.outcome();
            case "targetType" -> row.targetType() == null ? "" : row.targetType();
            case "targetId" -> row.targetId() == null ? "" : row.targetId();
            case "requestId" -> row.requestId() == null ? "" : row.requestId();
            case "safeDetails" -> row.safeDetails() == null ? "" : row.safeDetails();
            default -> "";
        };
    }
}
