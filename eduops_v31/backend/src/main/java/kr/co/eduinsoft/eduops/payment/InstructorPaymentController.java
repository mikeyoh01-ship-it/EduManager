package kr.co.eduinsoft.eduops.payment;

import jakarta.servlet.http.HttpServletResponse;
import kr.co.eduinsoft.eduops.common.csv.GridCsvService;
import kr.co.eduinsoft.eduops.common.csv.GridReport;
import java.io.IOException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/instructor-payments")
public class InstructorPaymentController {
    private final InstructorPaymentService service;

    private final InstructorPaymentWorkflowService workflow;

    private final GridCsvService csv;

    public InstructorPaymentController(InstructorPaymentService service, InstructorPaymentWorkflowService workflow, GridCsvService csv) {
        this.csv = csv;
        this.service = service;
        this.workflow = workflow;
    }

    @GetMapping("/export")
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "DOWNLOAD")
    public void exportCsv(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam(required = false) @Min(2000) @Max(2200) Integer year,
            @RequestParam(required = false) Season season,
            @RequestParam(defaultValue = "") @Size(max = 200) String keyword,
            @RequestParam(required = false) UUID organizationId,
            @RequestParam(defaultValue = "businessYear,desc") String sort,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String taxMode,
            @RequestParam(defaultValue = "false") boolean mismatchOnly,
            @RequestParam(required = false) String missingAmount,
            @RequestParam(required = false) @Min(1) Integer batchNo,
            @RequestParam List<String> columns, HttpServletResponse response) throws IOException {
        csv.export(actor, GridReport.INSTRUCTOR_PAYMENT, organizationId == null ? null : "ORGANIZATION_HISTORY",
                columns, response, (page, size) -> list(actor, year, season, keyword, page, size, organizationId, sort, status, taxMode, mismatchOnly, missingAmount, batchNo));
    }

    @GetMapping
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "READ")
    public ApiPageResponse<InstructorPayment.Row> list(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam(required = false) @Min(2000) @Max(2200) Integer year,
            @RequestParam(required = false) Season season,
            @RequestParam(defaultValue = "") @Size(max = 200) String keyword,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") @Min(0) @Max(100) int size,
            @RequestParam(required = false) UUID organizationId,
            @RequestParam(defaultValue = "businessYear,desc") String sort,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String taxMode,
            @RequestParam(defaultValue = "false") boolean mismatchOnly,
            @RequestParam(required = false) String missingAmount,
            @RequestParam(required = false) @Min(1) Integer batchNo) {
        return service.list(actor, year, season == null ? null : season.name(), keyword, page, size,
                organizationId, sort, status, taxMode, mismatchOnly, missingAmount, batchNo);
    }

    @GetMapping("/options/runs")
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "CREATE")
    public List<InstructorPayment.RunOption> runs(@AuthenticationPrincipal EduUserPrincipal actor) {
        return service.runs(actor);
    }

    @GetMapping("/options/payees")
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "CREATE")
    public List<InstructorPayment.PayeeOption> payees(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam UUID runId) {
        return service.payees(actor, runId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "CREATE")
    public Map<String, UUID> create(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody InstructorPayment.Draft draft) {
        return Map.of("id", service.create(actor, key, draft));
    }

    @PatchMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "UPDATE")
    public void edit(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
            @Valid @RequestBody InstructorPaymentWorkflow.Edit request) {
        workflow.edit(actor, id, request);
    }

    @PostMapping("/{id}/submit")
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "SUBMIT")
    public InstructorPaymentWorkflow.Result submit(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody InstructorPaymentWorkflow.Advance request) {
        return workflow.advance(actor, id, key, InstructorPaymentWorkflow.Step.SUBMIT, request);
    }

    @PostMapping("/{id}/review")
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "REVIEW")
    public InstructorPaymentWorkflow.Result review(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody InstructorPaymentWorkflow.Advance request) {
        return workflow.advance(actor, id, key, InstructorPaymentWorkflow.Step.REVIEW, request);
    }

    @PostMapping("/batches/approve")
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "APPROVE")
    public InstructorPaymentWorkflow.BatchResult approveBatch(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody InstructorPaymentWorkflow.BatchRequest request) {
        return workflow.approveBatch(actor, key, request);
    }

    @PostMapping("/{id}/approve")
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "APPROVE")
    public InstructorPaymentWorkflow.Result approve(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
            @RequestHeader("Idempotency-Key") UUID key, @Valid @RequestBody InstructorPaymentWorkflow.Advance request) {
        return workflow.advance(actor, id, key, InstructorPaymentWorkflow.Step.APPROVE, request);
    }

    @PostMapping("/{id}/confirm-transfer")
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "CONFIRM_TRANSFER")
    public InstructorPaymentWorkflow.Result confirmTransfer(@AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody InstructorPaymentWorkflow.Transfer request) {
        return workflow.confirmTransfer(actor, id, key, request);
    }

    @GetMapping("/{id}/transfers")
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "READ")
    public List<InstructorPaymentWorkflow.TransferEntry> transfers(@AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable UUID id) {
        return workflow.transfers(actor, id);
    }

    @PostMapping("/{id}/reverse-transfer")
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "REVERSE")
    public InstructorPaymentWorkflow.Result reverseTransfer(@AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody InstructorPaymentWorkflow.Reversal request) {
        return workflow.reverseTransfer(actor, id, key, request);
    }

    @GetMapping("/{id}/tax-remittance")
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "READ")
    public InstructorPaymentWorkflow.Remittance remittance(@AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable UUID id) {
        return workflow.remittance(actor, id);
    }

    @PostMapping("/{id}/tax-remittance")
    @RequirePermission(resource = "INSTRUCTOR_PAYMENT", action = "RECORD_TAX")
    public InstructorPaymentWorkflow.Result recordRemittance(@AuthenticationPrincipal EduUserPrincipal actor,
            @PathVariable UUID id, @RequestHeader("Idempotency-Key") UUID key,
            @Valid @RequestBody InstructorPaymentWorkflow.RemittanceRequest request) {
        return workflow.recordRemittance(actor, id, key, request);
    }

    public enum Season { WINTER, FIRST_HALF, SUMMER, SECOND_HALF, UNCLASSIFIED }
}
