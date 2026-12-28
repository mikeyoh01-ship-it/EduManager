package kr.co.eduinsoft.eduops.education.web;

import jakarta.servlet.http.HttpServletResponse;
import kr.co.eduinsoft.eduops.common.csv.GridCsvService;
import kr.co.eduinsoft.eduops.common.csv.GridReport;
import java.io.IOException;
import java.util.List;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.education.domain.CourseRunSummary;
import kr.co.eduinsoft.eduops.education.domain.CourseRunOptions;
import kr.co.eduinsoft.eduops.education.service.CourseRunService;
import kr.co.eduinsoft.eduops.education.service.CourseRunService.CreateRunInput;
import kr.co.eduinsoft.eduops.education.service.CourseRunService.UpdateRunInput;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/course-runs")
public class CourseRunController {
    private final CourseRunService service;
    private final GridCsvService csv;

    public CourseRunController(CourseRunService service, GridCsvService csv) {
        this.csv = csv;
        this.service = service;
    }

    @GetMapping("/export")
    @RequirePermission(resource = "COURSE_RUN", action = "DOWNLOAD")
    public void exportCsv(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam(required = false) @Min(2000) @Max(2200) Integer year,
            @RequestParam(required = false) @Pattern(regexp = "WINTER|FIRST_HALF|SUMMER|SECOND_HALF|UNCLASSIFIED") String season,
            @RequestParam(defaultValue = "") @Size(max = 200) String keyword,
            @RequestParam(defaultValue = "false") boolean settlementDelayedOnly,
            @RequestParam(defaultValue = "false") boolean mine,
            @RequestParam(defaultValue = "") @Pattern(regexp = "|UNSETTLED|UNPAID|PAYMENT_MISMATCH|BOOK_MISMATCH") String issue,
            @RequestParam(required = false) UUID organizationId,
            @RequestParam(defaultValue = "businessYear,desc") String sort,
            @RequestParam List<String> columns, HttpServletResponse response) throws IOException {
        if (!CourseRunService.canExportIssue(actor, issue)) {
            throw new org.springframework.security.access.AccessDeniedException("Missing ledger download permission");
        }
        csv.export(actor, GridReport.COURSE_RUN, organizationId == null ? null : "ORGANIZATION_HISTORY",
                columns, response, (page, size) -> service.search(actor, year, season, keyword, page, size, true, settlementDelayedOnly, mine, issue, organizationId, sort));
    }

    @GetMapping
    @RequirePermission(resource = "COURSE_RUN", action = "READ")
    public ApiPageResponse<CourseRunSummary> list(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam(required = false) @Min(2000) @Max(2200) Integer year,
            @RequestParam(required = false) @Pattern(regexp = "WINTER|FIRST_HALF|SUMMER|SECOND_HALF|UNCLASSIFIED") String season,
            @RequestParam(defaultValue = "") @Size(max = 200) String keyword,
            @RequestParam(defaultValue = "1") @Min(1) int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "false") boolean settlementDelayedOnly,
            @RequestParam(defaultValue = "false") boolean mine,
            @RequestParam(defaultValue = "") @Pattern(regexp = "|UNSETTLED|UNPAID|PAYMENT_MISMATCH|BOOK_MISMATCH") String issue,
            @RequestParam(required = false) UUID organizationId,
            @RequestParam(defaultValue = "businessYear,desc") String sort) {
        return service.search(actor, year, season, keyword, page, size, false, settlementDelayedOnly, mine, issue, organizationId, sort);
    }

    @GetMapping("/options")
    @RequirePermission(resource = "COURSE_RUN", action = "READ")
    public CourseRunOptions options(@AuthenticationPrincipal EduUserPrincipal actor) { return service.options(actor); }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "COURSE_RUN", action = "CREATE")
    public CourseRunSummary create(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestHeader(value = "Idempotency-Key", defaultValue = "") String key,
            @Valid @RequestBody CreateRequest request) {
        return service.create(actor, parseKey(key), request.toInput());
    }

    @PutMapping("/{id}")
    @RequirePermission(resource = "COURSE_RUN", action = "UPDATE")
    public CourseRunSummary update(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
            @Valid @RequestBody UpdateRequest request) {
        return service.update(actor, id, request.toInput());
    }

    @PatchMapping("/{id}/status")
    @RequirePermission(resource = "COURSE_RUN", action = "UPDATE")
    public CourseRunSummary updateStatus(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
            @Valid @RequestBody StatusRequest request) {
        return service.changeStatus(actor, id, request.version(), request.status(), request.operationsChecked(),
                request.billingChecked(), request.receiptChecked(), request.paymentChecked());
    }

    @PatchMapping("/{id}/settlement")
    @RequirePermission(resource = "COURSE_RUN", action = "SETTLE")
    public CourseRunSummary settle(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
            @Valid @RequestBody SettlementRequest request) {
        return service.settle(actor, id, request.version(), request.settlementStatus());
    }

    public record SettlementRequest(@NotNull @PositiveOrZero Long version,
            @NotBlank @Pattern(regexp = "UNKNOWN|UNBILLED|BILLED|PARTIAL|COMPLETE") String settlementStatus) { }

    private static UUID parseKey(String value) {
        try {
            UUID key = UUID.fromString(value);
            if (key.toString().equalsIgnoreCase(value)) return key;
        } catch (RuntimeException ignored) { }
        throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY", "Idempotency-Key에 UUID를 입력하세요.");
    }

    public record CreateRequest(@NotNull UUID organizationId, @NotNull UUID courseId, @NotNull UUID revisionId,
            @Min(2000) @Max(2200) int businessYear,
            @NotBlank @Pattern(regexp = "WINTER|FIRST_HALF|SUMMER|SECOND_HALF|UNCLASSIFIED") String seasonCode,
            LocalDate startDate, LocalDate endDate, @Size(max = 100) @Pattern(regexp = "[^\\p{Cntrl}]*") String timeSlot,
            @DecimalMax("999999.99") @Digits(integer = 6, fraction = 2) @PositiveOrZero BigDecimal lectureHours,
            @PositiveOrZero @Max(2147483647) Integer headcount) {
        CreateRunInput toInput() {
            return new CreateRunInput(organizationId, courseId, revisionId, businessYear, seasonCode,
                    startDate, endDate, timeSlot, lectureHours, headcount);
        }
    }
    public record UpdateRequest(@NotNull @PositiveOrZero Long version, @NotNull UUID organizationId,
            @Min(2000) @Max(2200) int businessYear,
            @NotBlank @Pattern(regexp = "WINTER|FIRST_HALF|SUMMER|SECOND_HALF|UNCLASSIFIED") String seasonCode,
            LocalDate startDate, LocalDate endDate,
            @NotBlank @Pattern(regexp = "UNCONFIRMED|CONFIRMED") String scheduleStatus,
            @Size(max = 100) @Pattern(regexp = "[^\\p{Cntrl}]*") String timeSlot,
            @DecimalMax("999999.99") @Digits(integer = 6, fraction = 2) @PositiveOrZero BigDecimal lectureHours,
            @PositiveOrZero @Max(2147483647) Integer headcount) {
        UpdateRunInput toInput() {
            return new UpdateRunInput(version, organizationId, businessYear, seasonCode, startDate, endDate,
                    scheduleStatus, timeSlot, lectureHours, headcount);
        }
    }
    public record StatusRequest(@NotNull @PositiveOrZero Long version,
            @NotBlank @Pattern(regexp = "NEGOTIATING|CONFIRMED|PREPARING|RUNNING|ENDED|CANCELLED|CLOSED") String status,
            boolean operationsChecked, boolean billingChecked, boolean receiptChecked, boolean paymentChecked) { }
}
