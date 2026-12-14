package kr.co.eduinsoft.eduops.course.web;

import jakarta.servlet.http.HttpServletResponse;
import kr.co.eduinsoft.eduops.common.csv.GridCsvService;
import kr.co.eduinsoft.eduops.common.csv.GridReport;
import java.io.IOException;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.course.domain.CourseSummary;
import kr.co.eduinsoft.eduops.course.service.CourseService;
import kr.co.eduinsoft.eduops.course.service.CourseService.CourseInput;
import kr.co.eduinsoft.eduops.course.service.CourseService.CourseAliases;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/courses")
public class CourseController {
    private final CourseService service;
    private final GridCsvService csv;

    public CourseController(CourseService service, GridCsvService csv) {
        this.csv = csv;
        this.service = service;
    }

    @GetMapping("/export")
    @RequirePermission(resource = "COURSE_MASTER", action = "DOWNLOAD")
    public void exportCsv(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) Boolean active,
            @RequestParam(defaultValue = "name,asc") String sort,
            @RequestParam List<String> columns, HttpServletResponse response) throws IOException {
        csv.export(actor, GridReport.COURSE_MASTER, null,
                columns, response, (page, size) -> list(keyword, active, page, size, sort));
    }

    @GetMapping
    @RequirePermission(resource = "COURSE_MASTER", action = "READ")
    public ApiPageResponse<CourseSummary> list(@RequestParam(defaultValue = "") String keyword,
            @RequestParam(required = false) Boolean active, @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size, @RequestParam(defaultValue = "name,asc") String sort) {
        return service.search(keyword, active, page, size, sort);
    }

    @GetMapping("/{id}")
    @RequirePermission(resource = "COURSE_MASTER", action = "READ")
    public CourseSummary get(@PathVariable UUID id) { return service.get(id); }

    @GetMapping("/{id}/aliases")
    @RequirePermission(resource = "COURSE_MASTER", action = "READ")
    public CourseAliases aliases(@PathVariable UUID id) { return service.aliases(id); }

    @PutMapping("/{id}/aliases")
    @RequirePermission(resource = "COURSE_MASTER", action = "UPDATE")
    public CourseAliases replaceAliases(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
            @Valid @RequestBody AliasRequest request) {
        return service.replaceAliases(actor, id, request.version(), request.aliases());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @RequirePermission(resource = "COURSE_MASTER", action = "CREATE")
    public CourseSummary create(@AuthenticationPrincipal EduUserPrincipal actor,
            @RequestHeader(value = "Idempotency-Key", defaultValue = "") String idempotencyKey,
            @Valid @RequestBody CourseRequest request) {
        return service.create(actor, parseKey(idempotencyKey), request.toInput());
    }

    @PutMapping("/{id}/revision")
    @RequirePermission(resource = "COURSE_MASTER", action = "UPDATE")
    public CourseSummary revise(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
            @Valid @RequestBody RevisionRequest request) {
        return service.revise(actor, id, request.version(), request.toInput());
    }

    @PostMapping("/{id}/deactivate")
    @RequirePermission(resource = "COURSE_MASTER", action = "DEACTIVATE")
    public CourseSummary deactivate(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
            @Valid @RequestBody VersionRequest request) {
        return service.setActive(actor, id, request.version(), false);
    }

    private static UUID parseKey(String key) {
        try {
            UUID parsed = UUID.fromString(key);
            if (key.equalsIgnoreCase(parsed.toString())) return parsed;
        } catch (RuntimeException ignored) { }
        throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY", "Idempotency-Key에 UUID를 입력하세요.");
    }

    public record CourseRequest(@NotBlank @Size(max = 200) String name,
            @Size(max = 100) String category, @DecimalMax("999999.99") @Digits(integer = 6, fraction = 2) BigDecimal defaultHours,
            @Size(max = 80) String deliveryMode, @Size(max = 1000) String textbookNote,
            @Size(max = 4000) String objective, @Size(max = 12000) String curriculum) {
        CourseInput toInput() { return new CourseInput(name, category, defaultHours, deliveryMode, textbookNote, objective, curriculum); }
    }
    public record RevisionRequest(@NotNull @PositiveOrZero Long version, @NotBlank @Size(max = 200) String name,
            @Size(max = 100) String category, @DecimalMax("999999.99") @Digits(integer = 6, fraction = 2) BigDecimal defaultHours,
            @Size(max = 80) String deliveryMode, @Size(max = 1000) String textbookNote,
            @Size(max = 4000) String objective, @Size(max = 12000) String curriculum) {
        CourseInput toInput() { return new CourseInput(name, category, defaultHours, deliveryMode, textbookNote, objective, curriculum); }
    }
    public record VersionRequest(@NotNull @PositiveOrZero Long version) { }
    public record AliasRequest(@NotNull @PositiveOrZero Long version,
            @NotNull @Size(max = 100) List<@NotBlank @Size(max = 200) String> aliases) { }
}
