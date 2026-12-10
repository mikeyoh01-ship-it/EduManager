package kr.co.eduinsoft.eduops.task;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.security.rbac.RequirePermission;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/tasks")
public class TaskController {
    private final TaskService service;

    public TaskController(TaskService service) {
        this.service = service;
    }

    @GetMapping
    @RequirePermission(resource = "TASK", action = "READ")
    public ApiPageResponse<TaskRow> list(@AuthenticationPrincipal EduUserPrincipal actor,
                                        @RequestParam(defaultValue = "") String keyword,
                                        @RequestParam(required = false) String status,
                                        @RequestParam(defaultValue = "false") boolean overdue,
                                        @RequestParam(defaultValue = "1") int page,
                                        @RequestParam(defaultValue = "20") int size,
                                        @RequestParam(defaultValue = "dueDate,asc") String sort,
                                        @RequestParam(required = false) UUID runId) {
        return service.list(actor, keyword, status, overdue, page, size, sort, runId);
    }

    @PatchMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @RequirePermission(resource = "TASK", action = "UPDATE")
    public void changeStatus(@AuthenticationPrincipal EduUserPrincipal actor, @PathVariable UUID id,
                             @Valid @RequestBody StatusChange request) {
        service.changeStatus(actor, id, request.version(), request.status());
    }

    public record StatusChange(@NotNull @PositiveOrZero Long version, @NotBlank String status) {}
}
