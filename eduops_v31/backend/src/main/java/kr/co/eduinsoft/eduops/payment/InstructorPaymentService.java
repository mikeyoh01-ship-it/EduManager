package kr.co.eduinsoft.eduops.payment;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate;
import kr.co.eduinsoft.eduops.payment.InstructorPayment.*;
import kr.co.eduinsoft.eduops.payment.mapper.InstructorPaymentMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class InstructorPaymentService {
    private static final Set<String> STATUSES = Set.of("DRAFT", "SUBMITTED", "REVIEWED", "APPROVED",
            "PARTIAL", "PAID", "REVERSED", "REVIEW_REQUIRED");
    private static final Set<String> TAX_MODES = Set.of("PERSON_33", "PERSON_88", "VAT_EXTRA",
            "VAT_INCLUDED", "EXEMPT", "REVIEW");
    private static final Set<String> AMOUNT_FIELDS = Set.of("baseFee", "materialFee", "otherAmount",
            "reimbursedAmount", "withholdingBase", "vatAmount", "withholdingTax", "netExpected", "sourceNet", "actualPaid");
    private final InstructorPaymentMapper mapper;
    private final AuditService audit;
    private final ObjectMapper json;

    public InstructorPaymentService(InstructorPaymentMapper mapper, AuditService audit, ObjectMapper json) {
        this.mapper = mapper;
        this.audit = audit;
        this.json = json;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ApiPageResponse<Row> list(EduUserPrincipal actor, Integer year, String season, String keyword,
                                    int page, int size, UUID organizationId, String sort, String status,
                                    String taxMode, boolean mismatchOnly, String missingAmount, Integer batchNo) {
        if (organizationId != null && !actor.hasPermission("ORGANIZATION_HISTORY", "READ")) {
            throw new AccessDeniedException("Missing permission ORGANIZATION_HISTORY:READ");
        }
        boolean finance = canReadFinance(actor);
        if (status != null && !STATUSES.contains(status)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INSTRUCTOR_PAYMENT_INVALID_STATUS", "지원하지 않는 지급 상태입니다.");
        }
        if (taxMode != null && !TAX_MODES.contains(taxMode)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INSTRUCTOR_PAYMENT_INVALID_TAX_MODE",
                    "지원하지 않는 세무구분입니다.");
        }
        if (missingAmount != null && !AMOUNT_FIELDS.contains(missingAmount)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INSTRUCTOR_PAYMENT_INVALID_AMOUNT_FIELD",
                    "지원하지 않는 지급 금액 항목입니다.");
        }
        var filter = new InstructorPaymentMapper.Filter(scope(actor), year, season, keyword.strip(), organizationId,
                status, taxMode, mismatchOnly, missingAmount, batchNo);
        if (batchNo != null && !finance) throw new AccessDeniedException("Missing permission INSTRUCTOR_PAYMENT:READ_FINANCE");
        int effectivePage = size == 0 ? 1 : page;
        String[] order = sort.split(",", -1);
        if (order.length != 2 || !("asc".equals(order[1]) || "desc".equals(order[1]))) throw invalidSort();
        boolean financialSort = switch (order[0]) {
            case "businessYear", "seasonCode", "organizationName", "paymentKind", "purpose", "payeeName",
                    "courseName", "taxMode", "status" -> false;
            case "paidDate" -> true;
            default -> {
                if (!AMOUNT_FIELDS.contains(order[0])) throw invalidSort();
                yield true;
            }
        };
        if ((financialSort || mismatchOnly || missingAmount != null) && !finance) {
            throw new AccessDeniedException("Missing permission INSTRUCTOR_PAYMENT:READ_FINANCE");
        }
        var rows = mapper.findPage(filter, finance, order[0], "asc".equals(order[1]),
                size == 0 ? 1000 : size, (effectivePage - 1L) * size);
        long count = mapper.count(filter);
        Map<String, Object> totals = new HashMap<>();
        Map<String, Long> missing = new HashMap<>();
        if (finance) {
            for (var sum : mapper.totals(filter)) {
                addAmount(totals, sum.field(), sum.amount());
                missing.put(sum.field(), sum.missing());
            }
        }
        return new ApiPageResponse<>(rows, count, totals, missing, effectivePage, size,
                OffsetDateTime.now(KoreanBusinessDate.SEOUL_ZONE));
    }

    private static BusinessException invalidSort() {
        return new BusinessException(HttpStatus.BAD_REQUEST, "INSTRUCTOR_PAYMENT_INVALID_SORT", "지원하지 않는 지급 정렬 조건입니다.");
    }

    public List<RunOption> runs(EduUserPrincipal actor) {
        return mapper.runs(scope(actor));
    }

    public List<PayeeOption> payees(EduUserPrincipal actor, UUID runId) {
        return mapper.payees(scope(actor), runId);
    }

    public boolean hasMatchingDraft(EduUserPrincipal actor, Draft draft) {
        return canReadFinance(actor) && mapper.hasMatchingDraft(scope(actor), draft);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public UUID create(EduUserPrincipal actor, UUID key, Draft request) {
        if (request.amounts() != null && !canReadFinance(actor)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "INSTRUCTOR_PAYMENT_FINANCE_REQUIRED", "금액을 입력하려면 지급 재무 조회 권한이 필요합니다.");
        }
        var draft = new Draft(request.runId(), request.payeeId(), request.purpose().strip(),
                clean(request.paymentKind()), clean(request.note()), request.amounts());
        String fingerprint = fingerprint(draft);
        var scope = scope(actor);
        var prior = mapper.findCreation(scope, key);
        if (prior != null) return replay(prior, fingerprint);

        mapper.lockRun(draft.runId());
        UUID id = UUID.randomUUID();
        if (mapper.insert(scope, id, key, fingerprint, draft) == 0) {
            prior = mapper.findCreation(scope, key);
            if (prior != null) return replay(prior, fingerprint);
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "INSTRUCTOR_PAYMENT_INVALID_OPTIONS",
                    "접근 가능한 교육과 해당 교육에 배정된 활성 지급대상을 선택하세요.");
        }
        audit.record(actor.getId(), actor.getLoginId(), "INSTRUCTOR_PAYMENT_DRAFT_CREATE", "INSTRUCTOR_PAYMENT",
                id.toString(), "SUCCESS", Map.of("runId", draft.runId().toString()));
        return id;
    }

    private static void addAmount(Map<String, Object> totals, String key, BigDecimal value) {
        if (value != null) totals.put(key, value.toPlainString());
    }

    static boolean canReadFinance(EduUserPrincipal actor) {
        return actor.hasPermission("INSTRUCTOR_PAYMENT", "READ_FINANCE");
    }

    static InstructorPaymentMapper.Scope scope(EduUserPrincipal actor) {
        return new InstructorPaymentMapper.Scope(actor.getId(), actor.hasRole("SUPER_ADMIN") || actor.hasRole("ADMIN"));
    }

    static String clean(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private String fingerprint(Draft draft) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(draft)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static UUID replay(Creation prior, String fingerprint) {
        if (prior.fingerprint().equals(fingerprint)) return prior.id();
        throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "이미 다른 지급 초안에 사용한 등록 요청입니다.");
    }
}
