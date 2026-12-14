package kr.co.eduinsoft.eduops.audit.service;

import kr.co.eduinsoft.eduops.audit.domain.AuditEventRecord;
import kr.co.eduinsoft.eduops.audit.mapper.AuditMapper;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.common.config.EduOpsProperties;
import kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate;
import kr.co.eduinsoft.eduops.common.util.SortAllowlist;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

@Service
public class AuditService {

    private static final Map<String, String> SORT_ALLOWLIST = Map.of(
            "occurredAt,desc", "occurred_at DESC, id DESC",
            "occurredAt,asc", "occurred_at ASC, id ASC",
            "action,asc", "action ASC, id DESC",
            "action,desc", "action DESC, id DESC",
            "outcome,asc", "outcome ASC, id DESC",
            "outcome,desc", "outcome DESC, id DESC",
            "actorLoginId,asc", "actor_login_id ASC NULLS LAST, id DESC",
            "actorLoginId,desc", "actor_login_id DESC NULLS LAST, id DESC"
    );

    private final AuditMapper auditMapper;
    private final ObjectMapper objectMapper;
    private final EduOpsProperties properties;

    public AuditService(AuditMapper auditMapper, ObjectMapper objectMapper, EduOpsProperties properties) {
        this.auditMapper = auditMapper;
        this.objectMapper = objectMapper;
        this.properties = properties;
    }

    public void record(UUID actorId, String actorLoginId, String action, String targetType, String targetId, String outcome, Map<String, Object> safeDetails) {
        String requestId = MDC.get("requestId");
        if (requestId == null || requestId.isBlank()) {
            requestId = UUID.randomUUID().toString();
        }
        String jsonDetails = null;
        if (safeDetails != null && !safeDetails.isEmpty()) {
            jsonDetails = objectMapper.writeValueAsString(safeDetails);
        }
        AuditEventRecord record = new AuditEventRecord(
                null,
                actorId,
                actorLoginId,
                action,
                targetType,
                targetId,
                outcome,
                requestId,
                jsonDetails,
                null
        );
        auditMapper.insert(record);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordIndependent(UUID actorId, String actorLoginId, String action, String targetType, String targetId, String outcome, Map<String, Object> safeDetails) {
        record(actorId, actorLoginId, action, targetType, targetId, outcome, safeDetails);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ApiPageResponse<AuditEventRecord> search(
            String action,
            String outcome,
            String actorLoginId,
            String keyword,
            LocalDate fromDate,
            LocalDate toDate,
            int page,
            int size,
            String sort
    ) {
        int normalizedPage = Math.max(1, page);
        int maxFull = properties.getGrid().getMaxFullRows();
        int effectiveSize = resolvePageSize(size, maxFull);
        String orderBy = SortAllowlist.resolve(sort, SORT_ALLOWLIST, "occurred_at DESC, id DESC");

        OffsetDateTime fromAt = fromDate != null ? fromDate.atStartOfDay(KoreanBusinessDate.SEOUL_ZONE).toOffsetDateTime() : null;
        OffsetDateTime toAt = toDate != null ? toDate.plusDays(1).atStartOfDay(KoreanBusinessDate.SEOUL_ZONE).toOffsetDateTime() : null;

        long totalCount = auditMapper.countFiltered(action, outcome, actorLoginId, keyword, fromAt, toAt);
        if (size == 0 && totalCount > maxFull) {
            throw new BusinessException(
                    HttpStatus.UNPROCESSABLE_ENTITY,
                    "FULL_QUERY_LIMIT_EXCEEDED",
                    "전체 조회 상한(" + maxFull + "행)을 초과했습니다. 페이지를 나누거나 CSV 다운로드를 이용해 주세요."
            );
        }

        int offset = (normalizedPage - 1) * effectiveSize;
        List<AuditEventRecord> rows = auditMapper.findPage(action, outcome, actorLoginId, keyword, fromAt, toAt, orderBy, offset, effectiveSize);
        return new ApiPageResponse<>(
                rows,
                totalCount,
                Map.of("totalEvents", totalCount),
                Map.of(),
                normalizedPage,
                size == 0 ? 0 : effectiveSize,
                OffsetDateTime.now(KoreanBusinessDate.SEOUL_ZONE)
        );
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public void streamExport(
            String action,
            String outcome,
            String actorLoginId,
            String keyword,
            LocalDate fromDate,
            LocalDate toDate,
            String sort,
            LongConsumer beforeRows,
            Consumer<AuditEventRecord> writeRow
    ) {
        String orderBy = SortAllowlist.resolve(sort, SORT_ALLOWLIST, "occurred_at DESC, id DESC");
        OffsetDateTime fromAt = fromDate != null ? fromDate.atStartOfDay(KoreanBusinessDate.SEOUL_ZONE).toOffsetDateTime() : null;
        OffsetDateTime toAt = toDate != null ? toDate.plusDays(1).atStartOfDay(KoreanBusinessDate.SEOUL_ZONE).toOffsetDateTime() : null;
        beforeRows.accept(auditMapper.countFiltered(action, outcome, actorLoginId, keyword, fromAt, toAt));
        auditMapper.streamExport(action, outcome, actorLoginId, keyword, fromAt, toAt, orderBy,
                context -> writeRow.accept(context.getResultObject()));
    }

    private int resolvePageSize(int requestedSize, int maxFull) {
        if (requestedSize == 0) {
            return maxFull;
        }
        return switch (requestedSize) {
            case 20, 30, 50, 100 -> requestedSize;
            default -> 20;
        };
    }
}
