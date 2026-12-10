package kr.co.eduinsoft.eduops.task;

import jakarta.validation.Valid;
import jakarta.validation.constraints.PositiveOrZero;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/course-runs/{runId}/contract-deadlines")
public class ContractDeadlineController {
    private final TaskService service;

    public ContractDeadlineController(TaskService service) {
        this.service = service;
    }

    @GetMapping
    @RequirePermission(resource = "TASK", action = "READ")
    public TaskService.DeadlineDetails list(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID runId) {
        return service.deadlines(actor, runId);
    }

    @PutMapping("/{type}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(resource = "TASK", action = "UPDATE")
    public void save(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID runId,
                     @PathVariable String type, @Valid @RequestBody Change request) {
        ContractDeadline.Type deadlineType;
        try {
            deadlineType = ContractDeadline.Type.valueOf(type);
        } catch (IllegalArgumentException ex) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_DEADLINE_TYPE", "계약 기한 유형을 확인해 주세요.");
        }
        service.saveDeadline(actor, runId, deadlineType, request.dueDate(), request.version());
    }

    public record Change(LocalDate dueDate, @PositiveOrZero Long version) {}
}
