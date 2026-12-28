package kr.co.eduinsoft.eduops.common.csv;

import jakarta.servlet.http.HttpServletResponse;
import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.common.util.CsvSafeUtil;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.stream.Collectors;

@Service
public class GridCsvService {
    private final AuditService audit;
    private final SqlSessionTemplate session;

    public GridCsvService(AuditService audit, SqlSessionTemplate session) {
        this.audit = audit;
        this.session = session;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public <T> void export(EduUserPrincipal actor, GridReport<T> report, String parent,
                           List<String> keys, HttpServletResponse response,
                           BiFunction<Integer, Integer, ApiPageResponse<T>> fetch) throws IOException {
        requireDownload(actor, report.resource());
        if (parent != null) requireDownload(actor, parent);
        if (report == GridReport.COURSE_RUN) {
            if (keys.contains("confirmedBookCost")) requireLedgerExport(actor, "BOOK_ORDER");
            if (keys.contains("paymentLedgerStatus")) requireLedgerExport(actor, "INSTRUCTOR_PAYMENT");
        }
        if (keys.isEmpty() || keys.size() > report.columns().size() || !report.columns().keySet().containsAll(keys)
                || keys.stream().distinct().count() != keys.size()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_EXPORT_COLUMNS", "출력할 목록 열을 확인하세요.");
        }
        var columns = keys.stream().map(report.columns()::get).toList();
        boolean finance = actor.hasPermission(report == GridReport.TASK ? "COURSE_RUN" : report.resource(), "READ_FINANCE");
        if ((!finance && columns.stream().anyMatch(GridReport.Column::financial))
                || (keys.contains("instructorNames") && !actor.hasPermission("INSTRUCTOR", "READ"))
                || (keys.contains("renewalLeadDays") && !actor.hasPermission("TASK", "READ"))) {
            throw new AccessDeniedException("Missing column permission");
        }
        int size = report == GridReport.COURSE_RUN ? 500 : 100;
        var first = fetch.apply(1, size);
        audit.recordIndependent(actor.getId(), actor.getLoginId(), "GRID_EXPORT", report.resource(), null,
                "SUCCESS", Map.of("rowCount", first.totalCount(), "columns", keys));
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=\"" + report.filename() + ".csv\"");
        response.setHeader("Cache-Control", "no-store");
        var writer = new BufferedWriter(new OutputStreamWriter(response.getOutputStream(), StandardCharsets.UTF_8));
        writer.write('\uFEFF');
        line(writer, columns.stream().map(GridReport.Column::title).toList());
        long sent = 0;
        for (int page = 1; sent < first.totalCount(); page++) {
            var batch = page == 1 ? first : fetch.apply(page, size);
            if (batch.rows().size() != Math.min(size, first.totalCount() - sent)) {
                throw new IOException("Unexpected export page length");
            }
            for (T row : batch.rows()) {
                line(writer, columns.stream().map(column -> column.value().apply(row)).toList());
            }
            sent += batch.rows().size();
            // MyBatis normally retains every page for the life of the transaction.
            session.clearCache();
        }
        String summary = "검색 결과 " + sent + "건";
        if (finance && first.totals().get("netBookCost") != null) {
            summary += " · 순교재비 " + first.totals().get("netBookCost") + "원";
        }
        // An entirely unknown payment amount has a missing count but no entry in totals.
        boolean hasTotals = finance && keys.stream().anyMatch(k ->
                first.totals().containsKey(k) || first.missingCounts().getOrDefault(k, 0L) > 0);
        if (hasTotals) summary += " · 다음 행은 전체 합계";
        writer.write(CsvSafeUtil.escapeCsvCell(summary) + ",".repeat(keys.size() - 1) + "\r\n");
        if (hasTotals) {
            line(writer, keys.stream().map(k -> first.missingCounts().containsKey(k) && first.totals().get(k) == null
                    ? "미확인" : first.totals().get(k)).toList());
            if (keys.stream().anyMatch(k -> first.missingCounts().getOrDefault(k, 0L) > 0)) {
                line(writer, keys.stream().map(k -> first.missingCounts().getOrDefault(k, 0L) > 0
                        ? "미확인 " + first.missingCounts().get(k) + "건" : "").toList());
            }
        }
        writer.flush();
    }

    private void requireLedgerExport(EduUserPrincipal actor, String resource) {
        requireDownload(actor, resource);
        if (!actor.hasPermission(resource, "READ_FINANCE")) throw new AccessDeniedException("Missing ledger permission");
    }

    private static void requireDownload(EduUserPrincipal actor, String resource) {
        if (!actor.hasPermission(resource, "READ") || !actor.hasPermission(resource, "DOWNLOAD")) {
            throw new AccessDeniedException("Missing export permission");
        }
    }

    private static void line(BufferedWriter writer, List<?> cells) throws IOException {
        writer.write(cells.stream().map(value -> CsvSafeUtil.escapeCsvCell(
                value instanceof BigDecimal amount ? amount.toPlainString() : value == null ? "" : value.toString()))
                .collect(Collectors.joining(",")));
        writer.write("\r\n");
    }
}
