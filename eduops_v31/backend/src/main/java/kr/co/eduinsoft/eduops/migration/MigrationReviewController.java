package kr.co.eduinsoft.eduops.migration;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.*;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/migration-review")
public class MigrationReviewController {
    public record Mapping(@NotBlank @Size(max=100) String organization,
                          @NotEmpty @Size(max=100) List<@NotBlank @Size(max=100) String> instructors,
                          @Size(min=2, max=2) List<@NotBlank @Size(max=100) String> course) {}
    public record Decision(@NotNull @Pattern(regexp="[a-f0-9]{64}") String batch,
                           @NotNull @Pattern(regexp="[0-9]{1,4}:[1-9][0-9]{0,3}:[1-9][0-9]{0,6}") String locator,
                           @Positive int revision, @NotNull @Pattern(regexp="APPROVE|REJECT") String decision,
                           @NotNull UUID evidenceId, @Valid Mapping mapping) {}
    public record Event(String batch, String locator, int revision, String decision,
                        UUID reviewerId, UUID evidenceId, Mapping mapping) {}

    private final MigrationReviewRunner runner;
    private final AuditService audit;

    public MigrationReviewController(MigrationReviewRunner runner, AuditService audit) {
        this.runner = runner;
        this.audit = audit;
    }

    private void check(EduUserPrincipal actor) {
        if (!actor.hasRole("SUPER_ADMIN") || !actor.hasPermission("EXCEL_IMPORT", "READ")) {
            throw new AccessDeniedException("Missing migration review permission");
        }
    }

    @GetMapping
    @RequirePermission(resource="EXCEL_IMPORT", action="READ")
    public ResponseEntity<JsonNode> current(@AuthenticationPrincipal EduUserPrincipal actor) {
        check(actor);
        var report = runner.execute(null);
        audit.record(actor.getId(), actor.getLoginId(), "MIGRATION_READ", "MIGRATION",
                report.get("batch").asString(), "SUCCESS", Map.of());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(report);
    }

    @PostMapping
    @RequirePermission(resource="EXCEL_IMPORT", action="EXECUTE")
    public ResponseEntity<JsonNode> decide(@AuthenticationPrincipal EduUserPrincipal actor,
                                           @Valid @RequestBody Decision request) {
        check(actor);
        if ("APPROVE".equals(request.decision()) != (request.mapping() != null)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "MIGRATION_MAPPING", "승인할 때만 매핑을 지정하세요.");
        }
        var event = new Event(request.batch(), request.locator(), request.revision(), request.decision(),
                actor.getId(), request.evidenceId(), request.mapping());
        var details = Map.<String, Object>of("locator", event.locator(), "revision", event.revision());
        String action = "MIGRATION_" + event.decision();
        JsonNode report;
        try {
            report = runner.execute(event);
        } catch (BusinessException e) {
            audit.recordIndependent(actor.getId(), actor.getLoginId(), action, "MIGRATION", event.batch(), "FAILURE", details);
            throw e;
        }
        audit.record(actor.getId(), actor.getLoginId(), action, "MIGRATION", event.batch(), "SUCCESS", details);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(report);
    }
}
