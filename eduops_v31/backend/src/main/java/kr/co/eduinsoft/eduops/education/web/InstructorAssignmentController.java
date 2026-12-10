package kr.co.eduinsoft.eduops.education.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import kr.co.eduinsoft.eduops.education.domain.InstructorAssignment;
import kr.co.eduinsoft.eduops.education.domain.InstructorAssignmentOptions;
import kr.co.eduinsoft.eduops.education.service.InstructorAssignmentService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/course-runs/{runId}/assignments")
public class InstructorAssignmentController {
    private final InstructorAssignmentService service;
    public InstructorAssignmentController(InstructorAssignmentService service) { this.service = service; }

    @GetMapping
    @RequirePermission(resource = "COURSE_RUN", action = "READ")
    public List<InstructorAssignment> list(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID runId) {
        return service.list(actor, runId);
    }

    @GetMapping("/options")
    @RequirePermission(resource = "COURSE_RUN", action = "READ")
    public InstructorAssignmentOptions options(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID runId) {
        return service.options(actor, runId);
    }

    @PostMapping
    @RequirePermission(resource = "COURSE_RUN", action = "UPDATE")
    public InstructorAssignment create(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID runId,
            @RequestHeader(value = "Idempotency-Key", defaultValue = "") String key,
            @Valid @RequestBody CreateRequest request) {
        return service.create(actor, runId, parseKey(key), request.instructorId(), request.sessionIds());
    }

    @PutMapping("/{assignmentId}/sessions")
    @RequirePermission(resource = "COURSE_RUN", action = "UPDATE")
    public InstructorAssignment replaceSessions(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID runId,
            @PathVariable UUID assignmentId, @Valid @RequestBody ReplaceSessionsRequest request) {
        return service.replaceSessions(actor, runId, assignmentId, request.version(), request.sessionIds());
    }

    @DeleteMapping("/{assignmentId}")
    @RequirePermission(resource = "COURSE_RUN", action = "UPDATE")
    public void delete(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID runId,
            @PathVariable UUID assignmentId, @RequestParam @PositiveOrZero long version) {
        service.delete(actor, runId, assignmentId, version);
    }

    public record CreateRequest(@NotNull UUID instructorId,
            @NotNull @Size(max = 500) List<@NotNull UUID> sessionIds) { }
    public record ReplaceSessionsRequest(@NotNull @PositiveOrZero Long version,
            @NotNull @Size(max = 500) List<@NotNull UUID> sessionIds) { }

    private static UUID parseKey(String value) {
        try {
            UUID key = UUID.fromString(value);
            if (key.toString().equalsIgnoreCase(value)) return key;
        } catch (RuntimeException ignored) { }
        throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_IDEMPOTENCY_KEY", "Idempotency-Key에 UUID를 입력하세요.");
    }
}
