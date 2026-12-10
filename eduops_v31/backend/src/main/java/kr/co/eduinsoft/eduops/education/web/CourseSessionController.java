package kr.co.eduinsoft.eduops.education.web;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import kr.co.eduinsoft.eduops.education.domain.CourseSession;
import kr.co.eduinsoft.eduops.education.service.CourseSessionService;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/course-runs/{runId}/sessions")
public class CourseSessionController {
    private final CourseSessionService service;
    public CourseSessionController(CourseSessionService service) { this.service = service; }

    @GetMapping
    @RequirePermission(resource = "COURSE_RUN", action = "READ")
    public List<CourseSession> list(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID runId) {
        return service.list(actor, runId);
    }

    @PostMapping
    @RequirePermission(resource = "COURSE_RUN", action = "UPDATE")
    public CourseSession create(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID runId,
            @Valid @RequestBody SessionRequest request) {
        return service.create(actor, runId, request.startAt(), request.endAt(), request.title());
    }

    @PutMapping("/{sessionId}")
    @RequirePermission(resource = "COURSE_RUN", action = "UPDATE")
    public CourseSession update(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID runId,
            @PathVariable UUID sessionId, @Valid @RequestBody UpdateSessionRequest request) {
        return service.update(actor, runId, sessionId, request.version(), request.startAt(), request.endAt(), request.title());
    }

    @DeleteMapping("/{sessionId}")
    @RequirePermission(resource = "COURSE_RUN", action = "UPDATE")
    public void delete(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID runId,
            @PathVariable UUID sessionId, @RequestParam @PositiveOrZero long version) {
        service.delete(actor, runId, sessionId, version);
    }

    public record SessionRequest(@NotNull OffsetDateTime startAt, @NotNull OffsetDateTime endAt,
            @Size(max = 200) @Pattern(regexp = "[^\\p{Cntrl}]*") String title) { }
    public record UpdateSessionRequest(@NotNull @PositiveOrZero Long version, @NotNull OffsetDateTime startAt,
            @NotNull OffsetDateTime endAt, @Size(max = 200) @Pattern(regexp = "[^\\p{Cntrl}]*") String title) { }
}
