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

    private void validateApproval(EduUserPrincipal actor, State current) {
        if (current.requestedBy() == null || actor.getId().equals(current.requestedBy())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "INSTRUCTOR_PAYMENT_SELF_APPROVAL",
                    "지급 요청자와 승인자가 달라야 합니다.");
        }
        if ("REVIEW".equals(current.taxMode()) || current.taxRuleVersion() == null
                || !approvedTaxVersions.contains(current.taxRuleVersion()) || !current.hasTaxReview() || !hasVerifiedAmounts(current)) {
            throw conflict("INSTRUCTOR_PAYMENT_TAX_NOT_VERIFIED", "승인된 세무 규칙과 일치하는 확정 금액이 필요합니다.");
        }
        if (current.sourceNet() != null && !sameAmount(current.sourceNet(), current.netExpected())) {
            throw conflict("INSTRUCTOR_PAYMENT_SOURCE_NET_MISMATCH",
                    "원본 실지급액과 실지급 예정액이 달라 승인할 수 없습니다. 원본 자료와 세무 검토 결과를 확인하세요.");
        }
        if (current.actualPaid() != null && !sameAmount(current.actualPaid(), current.netExpected())) {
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
