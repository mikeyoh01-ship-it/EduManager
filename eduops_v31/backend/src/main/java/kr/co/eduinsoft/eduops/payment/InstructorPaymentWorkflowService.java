package kr.co.eduinsoft.eduops.payment;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.payment.InstructorPaymentWorkflow.*;
import kr.co.eduinsoft.eduops.payment.mapper.InstructorPaymentMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static kr.co.eduinsoft.eduops.payment.InstructorPaymentService.canReadFinance;
import static kr.co.eduinsoft.eduops.payment.InstructorPaymentService.clean;
import static kr.co.eduinsoft.eduops.payment.InstructorPaymentService.scope;

@Service
public class InstructorPaymentWorkflowService {
    private final InstructorPaymentMapper mapper;
    private final AuditService audit;
    private final Set<String> approvedTaxVersions;

    public InstructorPaymentWorkflowService(InstructorPaymentMapper mapper, AuditService audit,
            @Value("${eduops.payment.tax.approved.versions:}") String approvedTaxVersions) {
        this.mapper = mapper;
        this.audit = audit;
        this.approvedTaxVersions = Arrays.stream(approvedTaxVersions.split(","))
                .map(String::strip).filter(value -> !value.isEmpty()).collect(Collectors.toUnmodifiableSet());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void edit(EduUserPrincipal actor, UUID id, Edit request) {
        var current = requireState(actor, id, false);
        if (!"DRAFT".equals(current.status()) || current.version() != request.version()) throw stale();

        var amounts = request.amounts();
        if (amounts != null) requireFinance(actor);
        boolean monetaryChanged = amounts != null && (
                !sameAmount(current.baseFee(), amounts.baseFee()) || !sameAmount(current.materialFee(), amounts.materialFee())
                || !sameAmount(current.otherAmount(), amounts.otherAmount())
                || !sameAmount(current.reimbursedAmount(), amounts.reimbursedAmount()));
        var edit = new Edit(request.version(), request.purpose().strip(), clean(request.paymentKind()), clean(request.note()), amounts);
        if (mapper.editDraft(scope(actor), id, edit, monetaryChanged) == 0) throw stale();
        audit.record(actor.getId(), actor.getLoginId(), "INSTRUCTOR_PAYMENT_DRAFT_UPDATE", "INSTRUCTOR_PAYMENT",
                id.toString(), "SUCCESS", Map.of("version", request.version() + 1));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result advance(EduUserPrincipal actor, UUID id, UUID key, Step step, Advance request) {
        if (step != Step.SUBMIT) requireFinance(actor);
        requireState(actor, id, false);
        mapper.lockTransitionKey("instructor-payment-transition:" + actor.getId() + ":" + key);
        var prior = mapper.findTransition(actor.getId(), key);
        if (prior != null) {
            if (prior.paymentId().equals(id) && prior.action() == step && prior.priorVersion() == request.version()) {
                return new Result(step.getStatus(), prior.priorVersion() + 1);
            }
            throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "이미 다른 지급 처리에 사용한 요청입니다.");
        }

        var current = requireState(actor, id, true);
        if (!step.getPriorStatus().equals(current.status()) || current.version() != request.version()) throw stale();
        if (step == Step.SUBMIT && !actor.getId().equals(current.requestedBy())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "INSTRUCTOR_PAYMENT_REQUESTER_REQUIRED", "초안을 등록한 요청자만 제출할 수 있습니다.");
        }
        if (step != Step.REVIEW && !current.payeeActive()) {
            throw conflict("INSTRUCTOR_PAYMENT_PAYEE_INACTIVE", "지급대상이 비활성 상태입니다.");
        }
        if (step == Step.APPROVE) validateApproval(actor, current);
        if (mapper.advance(scope(actor), id, request.version(), step) == 0) throw stale();
        mapper.recordTransition(id, actor.getId(), key, step, request.version());
        audit.record(actor.getId(), actor.getLoginId(), "INSTRUCTOR_PAYMENT_" + step.name(), "INSTRUCTOR_PAYMENT",
                id.toString(), "SUCCESS", Map.of("version", request.version() + 1));
        return new Result(step.getStatus(), request.version() + 1);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public BatchResult approveBatch(EduUserPrincipal actor, UUID key, BatchRequest request) {
        requireFinance(actor);
        if (!actor.hasPermission("INSTRUCTOR_PAYMENT", "READ")) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "PAYMENT_READ_REQUIRED", "지급 조회 권한이 필요합니다.");
        }
        var items = request.items().stream().sorted(Comparator.comparing(BatchItem::id)).toList();
        if (items.stream().map(BatchItem::id).distinct().count() != items.size()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "DUPLICATE_PAYMENT", "같은 지급 건을 두 번 선택할 수 없습니다.");
        }
        String period = request.businessYear() + ":" + request.seasonCode();
        String fingerprint = batchFingerprint(period, items);
        mapper.lockTransitionKey("payment-batch-request:" + key);
        Integer existing = mapper.replayBatch(key, actor.getId(), fingerprint);
        if (existing != null) {
            if (existing == 0) throw conflict("IDEMPOTENCY_KEY_REUSED", "다른 지급 차수에 사용한 요청입니다.");
            for (var item : items) requireState(actor, item.id(), false);
            return new BatchResult(existing, items.size());
        }

        // Serialize numbering within a period and lock overlapping payments in a stable order.
        mapper.lockTransitionKey("payment-batch-period:" + period);
        boolean first = true;
        for (var item : items) {
            advance(actor, item.id(), UUID.randomUUID(), Step.APPROVE, new Advance(item.version()));
            if (first) {
                if (mapper.insertBatch(key, actor.getId(), fingerprint, request) != 1) throw invalidBatch();
                first = false;
            }
            if (mapper.assignBatch(key, item) != 1) throw invalidBatch();
        }
        int number = mapper.replayBatch(key, actor.getId(), fingerprint);
        audit.record(actor.getId(), actor.getLoginId(), "INSTRUCTOR_PAYMENT_BATCH_APPROVE", "PAYMENT_BATCH",
                key.toString(), "SUCCESS", Map.of("period", period, "batchNo", number, "count", items.size()));
        return new BatchResult(number, items.size());
    }

    private static BusinessException invalidBatch() {
        return conflict("INVALID_PAYMENT_BATCH", "같은 연도·분기의 차수 미배정 건만 선택하세요.");
    }

    private static String batchFingerprint(String period, List<BatchItem> items) {
        String value = period + items.stream().map(item -> "|" + item.id() + ":" + item.version())
                .collect(Collectors.joining());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result confirmTransfer(EduUserPrincipal actor, UUID id, UUID key, Transfer transfer) {
        requireFinance(actor);
        requireState(actor, id, false);
        mapper.lockTransitionKey("instructor-transfer:" + actor.getId() + ":" + key);
        Boolean replay = mapper.matchingTransfer(actor.getId(), key, id, transfer);
        if (Boolean.FALSE.equals(replay)) {
            throw conflict("IDEMPOTENCY_KEY_REUSED", "다른 이체 확인에 사용한 요청입니다.");
        }
        if (Boolean.TRUE.equals(replay)) return new Result(transfer.partial() ? "PARTIAL" : "PAID", transfer.version() + 1);
        return recordTransfer(actor, id, key, transfer, UUID.randomUUID());
    }

    private Result recordTransfer(EduUserPrincipal actor, UUID id, UUID key, Transfer transfer, UUID paymentId) {
        String nextStatus = transfer.partial() ? "PARTIAL" : "PAID";
        var current = requireState(actor, id, true);
        boolean continuing = "PARTIAL".equals(current.status());
        if ((!continuing && !"APPROVED".equals(current.status())) || current.version() != transfer.version()) throw stale();
        if (!current.payeeActive()) throw conflict("INSTRUCTOR_PAYMENT_PAYEE_INACTIVE", "지급대상이 비활성 상태입니다.");
        validatePaymentDetails(current);
        BigDecimal paid = current.actualPaid();
        if (continuing ? paid == null || paid.signum() <= 0 : paid != null) throw stale();
        BigDecimal remaining = continuing ? current.netExpected().subtract(paid) : current.netExpected();
        int comparison = transfer.amount().compareTo(remaining);
        if (transfer.partial() ? comparison >= 0 : comparison != 0) {
            throw conflict("INSTRUCTOR_PAYMENT_ACTUAL_PAID_MISMATCH",
                    "부분 지급액은 잔액보다 작아야 하며, 지급 완료 시에는 잔액과 일치해야 합니다.");
        }
        if (mapper.confirmTransfer(scope(actor), key, id, transfer, paymentId, UUID.randomUUID()) != 1) {
            throw conflict("INSTRUCTOR_TRANSFER_CONFLICT",
                    "승인일과 오늘 사이의 이체일인지, 이미 등록한 참조번호나 지급 내역이 있는지 확인하세요.");
        }
        audit.record(actor.getId(), actor.getLoginId(), "INSTRUCTOR_PAYMENT_CONFIRM_TRANSFER", "INSTRUCTOR_PAYMENT",
                id.toString(), "SUCCESS", Map.of("version", current.version() + 1, "status", nextStatus));
        return new Result(nextStatus, current.version() + 1);
    }

    @Transactional(readOnly = true)
    public List<TransferEntry> transfers(EduUserPrincipal actor, UUID id) {
        requireFinance(actor);
        requireState(actor, id, false);
        return mapper.transfers(scope(actor), id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result reverseTransfer(EduUserPrincipal actor, UUID id, UUID key, Reversal request) {
        requireFinance(actor);
        Replacement replacement = request.replacement();
        if (replacement != null && !actor.hasPermission("INSTRUCTOR_PAYMENT", "CONFIRM_TRANSFER")) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "INSTRUCTOR_TRANSFER_REQUIRED", "정정에는 이체 확인 권한이 필요합니다.");
        }
        requireState(actor, id, false);
        mapper.lockTransitionKey("instructor-reversal:" + actor.getId() + ":" + key);
        String replay = mapper.replayReversal(actor.getId(), key, id, request);
        if ("CONFLICT".equals(replay)) throw conflict("IDEMPOTENCY_KEY_REUSED", "다른 취소·정정에 사용한 요청입니다.");
        if (replay != null) return new Result(replay, request.version() + (replacement == null ? 1 : 2));

        State current = requireState(actor, id, true);
        if (current.version() != request.version() || !Set.of("PARTIAL", "PAID").contains(current.status())
                || current.actualPaid() == null || current.netExpected() == null) throw stale();
        TransferEntry original = mapper.transfers(scope(actor), id).stream()
                .filter(row -> row.paymentId().equals(request.paymentId()) && row.reversedDate() == null)
                .findFirst().orElseThrow(InstructorPaymentWorkflowService::stale);
        BigDecimal retained = current.actualPaid().subtract(new BigDecimal(original.amount()));
        BigDecimal total = replacement == null ? retained : retained.add(replacement.amount());
        if (total.compareTo(current.netExpected()) > 0) {
            throw conflict("INSTRUCTOR_TRANSFER_LIMIT", "정정 후 지급액이 실지급 예정액을 초과합니다.");
        }
        boolean partial = total.compareTo(current.netExpected()) < 0;
        String status = total.signum() == 0 ? "APPROVED" : partial ? "PARTIAL" : "PAID";
        UUID replacementId = replacement == null ? null : UUID.randomUUID();
        if (mapper.reverseTransfer(scope(actor), id, key, request, replacementId, status) != 1) throw stale();
        Result result = replacement == null ? new Result(status, current.version() + 1)
                : recordTransfer(actor, id, UUID.randomUUID(), new Transfer(current.version() + 1,
                        replacement.amount(), replacement.paidDate(), replacement.transferRef(), true, partial), replacementId);
        audit.record(actor.getId(), actor.getLoginId(), "INSTRUCTOR_PAYMENT_REVERSE_TRANSFER", "INSTRUCTOR_PAYMENT",
                id.toString(), "SUCCESS", Map.of("version", result.version(), "reason", request.reason().name(),
                        "paymentId", request.paymentId().toString(), "corrected", replacement != null));
        return result;
    }

    @Transactional(readOnly = true)
    public Remittance remittance(EduUserPrincipal actor, UUID id) {
        requireFinance(actor);
        requireState(actor, id, false);
        return mapper.remittance(scope(actor), id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result recordRemittance(EduUserPrincipal actor, UUID id, UUID key, RemittanceRequest request) {
        requireFinance(actor);
        requireState(actor, id, false);
        mapper.lockTransitionKey("instructor-remittance:" + actor.getId() + ":" + key);
        Boolean replay = mapper.matchingRemittance(actor.getId(), key, id, request);
        if (Boolean.FALSE.equals(replay)) throw conflict("IDEMPOTENCY_KEY_REUSED", "다른 신고·납부에 사용한 요청입니다.");
        String status = request.step() == TaxStep.FILE ? "FILED" : "PAID";
        if (Boolean.TRUE.equals(replay)) return new Result(status, request.version());
        State current = requireState(actor, id, true);
        if (current.version() != request.version() || !"PAID".equals(current.status())) throw stale();
        if (!current.hasTaxReview() || !hasVerifiedAmounts(current) || !sameAmount(current.actualPaid(), current.netExpected())
                || current.incomeTax().add(current.localTax()).signum() <= 0) {
            throw conflict("INSTRUCTOR_TAX_UNVERIFIED", "원천징수액이 확정된 지급 완료 건만 기록할 수 있습니다.");
        }
        if (mapper.recordRemittance(scope(actor), id, key, request) != 1) {
            throw conflict("INSTRUCTOR_TAX_CONFLICT", "신고·납부 상태와 귀속월, 처리일을 확인하세요.");
        }
        audit.record(actor.getId(), actor.getLoginId(), "INSTRUCTOR_PAYMENT_TAX_" + request.step().name(),
                "INSTRUCTOR_PAYMENT", id.toString(), "SUCCESS", Map.of("version", current.version()));
        return new Result(status, current.version());
    }

    private void validateApproval(EduUserPrincipal actor, State current) {
        if (current.requestedBy() == null || actor.getId().equals(current.requestedBy())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "INSTRUCTOR_PAYMENT_SELF_APPROVAL",
                    "지급 요청자와 승인자가 달라야 합니다.");
        }
        validatePaymentDetails(current);
    }

    private void validatePaymentDetails(State current) {
        if ("REVIEW".equals(current.taxMode()) || current.taxRuleVersion() == null
                || !approvedTaxVersions.contains(current.taxRuleVersion()) || !current.hasTaxReview() || !hasVerifiedAmounts(current)) {
            throw conflict("INSTRUCTOR_PAYMENT_TAX_NOT_VERIFIED", "승인된 세무 규칙과 일치하는 확정 금액이 필요합니다.");
        }
        if (current.sourceNet() != null && !sameAmount(current.sourceNet(), current.netExpected())) {
            throw conflict("INSTRUCTOR_PAYMENT_SOURCE_NET_MISMATCH",
                    "원본 실지급액과 실지급 예정액이 다릅니다. 원본 자료와 세무 검토 결과를 확인하세요.");
        }
        if (!"PARTIAL".equals(current.status()) && current.actualPaid() != null && !sameAmount(current.actualPaid(), current.netExpected())) {
            throw conflict("INSTRUCTOR_PAYMENT_ACTUAL_PAID_MISMATCH",
                    "실제 지급액과 실지급 예정액이 달라 승인할 수 없습니다. 이체 증빙과 세무 검토 결과를 확인하세요.");
        }
        if (!current.hasAccountVersion()) {
            throw conflict("INSTRUCTOR_PAYMENT_ACCOUNT_REQUIRED", "지급대상과 연결된 계좌 버전이 필요합니다.");
        }
    }

    private static boolean hasVerifiedAmounts(State current) {
        return current.netExpected() != null && current.netExpected().signum() > 0
                && current.grossAmount() != null && current.incomeTax() != null && current.localTax() != null
                && current.matchesGross(current.taxMode(), current.supplyAmount(), current.vatAmount(), current.grossAmount())
                && current.incomeTax().signum() >= 0 && current.localTax().signum() >= 0
                && current.grossAmount().subtract(current.incomeTax()).subtract(current.localTax())
                        .compareTo(current.netExpected()) == 0;
    }

    private static boolean sameAmount(BigDecimal a, BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }

    List<String> approvedTaxVersions() {
        return approvedTaxVersions.stream().sorted().toList();
    }

    State requireState(EduUserPrincipal actor, UUID id, boolean lock) {
        var state = mapper.workflowState(scope(actor), id, lock);
        if (state != null) return state;
        throw new BusinessException(HttpStatus.NOT_FOUND, "INSTRUCTOR_PAYMENT_NOT_FOUND", "접근 가능한 지급 건을 찾을 수 없습니다.");
    }

    private static void requireFinance(EduUserPrincipal actor) {
        if (!canReadFinance(actor)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "INSTRUCTOR_PAYMENT_FINANCE_REQUIRED", "지급 재무 조회 권한이 필요합니다.");
        }
    }

    static BusinessException stale() {
        return conflict("INSTRUCTOR_PAYMENT_STALE", "지급 상태나 버전이 변경되었습니다. 목록을 새로 불러오세요.");
    }

    private static BusinessException conflict(String code, String message) {
        return new BusinessException(HttpStatus.CONFLICT, code, message);
    }
}
