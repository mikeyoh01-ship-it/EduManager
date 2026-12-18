package kr.co.eduinsoft.eduops.task;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.common.config.EduOpsProperties;
import kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import kr.co.eduinsoft.eduops.task.mapper.TaskMapper;
import kr.co.eduinsoft.eduops.task.mapper.TaskMapper.Filter;
import kr.co.eduinsoft.eduops.task.mapper.TaskMapper.Scope;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class TaskService {
    private static final Set<String> STATUSES = Set.of("UNKNOWN", "PLANNED", "IN_PROGRESS", "COMPLETED", "NOT_APPLICABLE");

    private final TaskMapper mapper;
    private final AuditService audit;
    private final int maxRows;

    public TaskService(TaskMapper mapper, AuditService audit, EduOpsProperties properties) {
        this.mapper = mapper;
        this.audit = audit;
        this.maxRows = properties.getGrid().getMaxFullRows();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ApiPageResponse<TaskRow> list(EduUserPrincipal actor, String keyword, String status, boolean overdue, boolean mine,
                                         int page, int size, String sort, UUID runId, boolean settlementDelayedOnly) {
        if (keyword.length() > 200) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "TASK_KEYWORD_TOO_LONG", "검색어는 200자까지 입력해 주세요.");
        }
        if (status != null) validateStatus(status);
        var now = OffsetDateTime.now(KoreanBusinessDate.SEOUL_ZONE);
        var scope = scope(actor);
        boolean readFinance = scope.readEducation() && actor.hasPermission("COURSE_RUN", "READ_FINANCE");
        if (settlementDelayedOnly && !readFinance) {
            throw new AccessDeniedException("Missing permission COURSE_RUN:READ_FINANCE");
        }
        var filter = new Filter(keyword.strip(), status, overdue, mine, now.toLocalDate(), runId,
                readFinance, settlementDelayedOnly);
        int limit = switch (size) {
            case 0 -> maxRows;
            case 20, 30, 50, 100 -> size;
            default -> 20;
        };
        int effectivePage = size == 0 ? 1 : Math.max(1, page);
        long count = mapper.count(scope, filter);
        if (size == 0 && count > maxRows) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "FULL_QUERY_LIMIT_EXCEEDED",
                    "전체 조회 한도를 초과했습니다. 조건을 좁히거나 페이지로 조회해 주세요.");
        }
        var rows = mapper.findPage(scope, filter, "dueDate,desc".equals(sort), limit, (long) (effectivePage - 1) * limit);
        return new ApiPageResponse<>(rows, count, Map.of(), Map.of(), effectivePage, size == 0 ? 0 : limit, now);
    }

    @Transactional
    public void changeStatus(EduUserPrincipal actor, UUID id, long version, String status) {
        validateStatus(status);
        if (!actor.hasPermission("TASK", "READ")) {
            throw new AccessDeniedException("Missing permission TASK:READ");
        }
        if (mapper.updateStatus(scope(actor), id, version, status) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "TASK_UPDATE_CONFLICT",
                    "업무가 변경되었거나 접근할 수 없습니다. 목록을 새로고침해 주세요.");
        }
        audit.record(actor.getId(), actor.getLoginId(), "TASK_STATUS_UPDATE", "TASK", id.toString(), "SUCCESS",
                Map.of("status", status, "version", version + 1));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public DeadlineDetails deadlines(EduUserPrincipal actor, UUID runId) {
        Scope scope = deadlineScope(actor);
        String status = requireDeadlineCourse(scope, runId, false);
        return new DeadlineDetails(isDeadlineEditable(status), mapper.findDeadlines(runId));
    }

    @Transactional
    public void saveDeadline(EduUserPrincipal actor, UUID runId, ContractDeadline.Type type, LocalDate dueDate, Long version) {
        if (!actor.hasPermission("TASK", "UPDATE")) {
            throw new AccessDeniedException("Missing permission TASK:UPDATE");
        }
        Scope scope = deadlineScope(actor);
        if (!isDeadlineEditable(requireDeadlineCourse(scope, runId, true))) {
            throw new BusinessException(HttpStatus.CONFLICT, "DEADLINE_COURSE_CLOSED",
                    "취소되거나 마감된 교육의 계약 기한은 변경할 수 없습니다.");
        }
        if (version == null && dueDate == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "DEADLINE_DATE_REQUIRED", "등록할 계약 기한을 입력해 주세요.");
        }
        int changed = version == null ? mapper.insertDeadline(runId, type, dueDate)
                : mapper.updateDeadline(scope, runId, type, dueDate, version);
        if (changed == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "DEADLINE_UPDATE_CONFLICT",
                    "기한이 변경되었거나 업무가 종료되었습니다. 다시 조회해 주세요.");
        }
        audit.record(actor.getId(), actor.getLoginId(), "COURSE_CONTRACT_DEADLINE_UPDATE", "COURSE_RUN",
                runId.toString(), "SUCCESS", Map.of("type", type.name(), "hasDueDate", dueDate != null,
                        "version", version == null ? 0 : version + 1));
    }

    public record DeadlineDetails(boolean editable, List<ContractDeadline> deadlines) {}

    private String requireDeadlineCourse(Scope scope, UUID runId, boolean lock) {
        String status = mapper.deadlineCourseStatus(scope, runId, lock);
        if (status == null) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "DEADLINE_COURSE_NOT_FOUND", "접근 가능한 교육을 찾을 수 없습니다.");
        }
        return status;
    }

    private static boolean isDeadlineEditable(String status) {
        return !"CANCELLED".equals(status) && !"CLOSED".equals(status);
    }

    private static Scope deadlineScope(EduUserPrincipal actor) {
        Scope scope = scope(actor);
        if (!scope.readEducation() || !actor.hasPermission("TASK", "READ")) {
            throw new AccessDeniedException("Missing education or task read permission");
        }
        return scope;
    }

    private static void validateStatus(String status) {
        if (!STATUSES.contains(status)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_TASK_STATUS", "업무 상태를 확인해 주세요.");
        }
    }

    private static Scope scope(EduUserPrincipal actor) {
        boolean global = actor.hasRole("ADMIN") || actor.hasRole("SUPER_ADMIN");
        return new Scope(actor.getId(), global, actor.hasPermission("COURSE_RUN", "READ"),
                actor.hasPermission("PLATFORM_CONTRACT", "READ"));
    }
}
