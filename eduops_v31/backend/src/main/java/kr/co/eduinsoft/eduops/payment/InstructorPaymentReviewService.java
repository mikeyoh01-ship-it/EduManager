package kr.co.eduinsoft.eduops.payment;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.payment.InstructorPaymentReview.*;
import kr.co.eduinsoft.eduops.payment.InstructorPaymentWorkflow.State;
import kr.co.eduinsoft.eduops.payment.mapper.InstructorPaymentMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

import static kr.co.eduinsoft.eduops.payment.InstructorPaymentService.scope;

@Service
public class InstructorPaymentReviewService {
    private final InstructorPaymentMapper mapper;
    private final InstructorPaymentWorkflowService workflow;
    private final AuditService audit;

    public InstructorPaymentReviewService(InstructorPaymentMapper mapper, InstructorPaymentWorkflowService workflow, AuditService audit) {
        this.mapper = mapper;
        this.workflow = workflow;
        this.audit = audit;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Editor editor(EduUserPrincipal actor, UUID id) {
        var state = editableState(actor, id);
        return new Editor(state.version(), workflow.approvedTaxVersions(), mapper.latestTaxReview(id));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void save(EduUserPrincipal actor, UUID id, Request request) {
        var state = editableState(actor, id);
        if (state.version() != request.version()) throw InstructorPaymentWorkflowService.stale();
        String rule = request.taxRuleVersion().strip();
        if (!workflow.approvedTaxVersions().contains(rule)) {
            throw invalid("INSTRUCTOR_PAYMENT_TAX_RULE_NOT_APPROVED", "승인된 세무 규칙 버전을 선택하세요.");
        }
        if (request.grossAmount().subtract(request.incomeTax()).subtract(request.localTax()).compareTo(request.netExpected()) != 0) {
            throw invalid("INSTRUCTOR_PAYMENT_TAX_TOTAL_MISMATCH", "총지급액에서 소득세와 지방소득세를 뺀 금액이 실지급 예정액과 일치해야 합니다.");
        }
        if ((request.taxMode() == TaxMode.VAT_EXTRA || request.taxMode() == TaxMode.VAT_INCLUDED)
                && (request.supplyAmount() == null || request.vatAmount() == null)) {
            throw invalid("INSTRUCTOR_PAYMENT_VAT_INCOMPLETE", "VAT 유형에는 공급가액과 VAT 금액이 모두 필요합니다.");
        }
        if (!state.matchesGross(request.taxMode().name(), request.supplyAmount(), request.vatAmount(), request.grossAmount())) {
            throw invalid("INSTRUCTOR_PAYMENT_GROSS_MISMATCH", "기본 강사료·교안비·기타 금액과 공급가액, VAT, 별도 실비를 확인하세요. VAT 포함 계약은 VAT를 다시 더하지 않습니다.");
        }
        var fields = new Saved(request.taxMode().name(), rule, request.evidenceRef().strip(), request.withholdingBase(),
                request.incomeTax(), request.localTax(), request.supplyAmount(), request.vatAmount(),
                request.grossAmount(), request.netExpected());
        if (mapper.updateTaxReview(scope(actor), id, request.version(), fields) == 0) throw InstructorPaymentWorkflowService.stale();
        mapper.insertTaxReview(id, request.version() + 1, actor.getId(), fields);
        audit.record(actor.getId(), actor.getLoginId(), "INSTRUCTOR_PAYMENT_TAX_REVIEW_ATTACH", "INSTRUCTOR_PAYMENT",
                id.toString(), "SUCCESS", Map.of("version", request.version() + 1));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Accounts accounts(EduUserPrincipal actor, UUID id) {
        var state = editableState(actor, id);
        requireLinkScope(actor, state.payeeId());
        return new Accounts(state.version(), state.accountVersionId(), mapper.accountOptions(state.payeeId(), actor.getId()));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void link(EduUserPrincipal actor, UUID id, AccountRequest request) {
        var state = editableState(actor, id);
        requireLinkScope(actor, state.payeeId());
        if (state.version() != request.version()) throw InstructorPaymentWorkflowService.stale();
        if (mapper.linkAccount(scope(actor), id, request.version(), request.accountVersionId()) == 0) {
            if (editableState(actor, id).version() != request.version()) throw InstructorPaymentWorkflowService.stale();
            requireLinkScope(actor, state.payeeId());
            throw invalid("INSTRUCTOR_PAYMENT_ACCOUNT_VERSION_INVALID", "해당 지급대상에 연결할 수 있는 계좌 버전을 선택하세요.");
        }
        audit.record(actor.getId(), actor.getLoginId(), "INSTRUCTOR_PAYMENT_ACCOUNT_LINK", "INSTRUCTOR_PAYMENT",
                id.toString(), "SUCCESS", Map.of("version", request.version() + 1));
    }

    private State editableState(EduUserPrincipal actor, UUID id) {
        if (!actor.hasPermission("INSTRUCTOR_PAYMENT", "REVIEW") || !InstructorPaymentService.canReadFinance(actor)) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "INSTRUCTOR_PAYMENT_REVIEW_REQUIRED", "지급 검토와 재무 조회 권한이 필요합니다.");
        }
        var state = workflow.requireState(actor, id, false);
        if (!"SUBMITTED".equals(state.status()) && !"REVIEWED".equals(state.status())) throw InstructorPaymentWorkflowService.stale();
        return state;
    }

    private void requireLinkScope(EduUserPrincipal actor, UUID payeeId) {
        if (!actor.hasPermission("PAYEE_SECURE", "LINK") || !mapper.hasAccountLinkScope(payeeId, actor.getId())) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "INSTRUCTOR_PAYMENT_ACCOUNT_SCOPE_REQUIRED", "이 지급대상의 계좌 버전 연결 권한이 필요합니다.");
        }
    }

    private static BusinessException invalid(String code, String message) {
        return new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, code, message);
    }
}
