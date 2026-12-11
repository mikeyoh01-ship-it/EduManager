package kr.co.eduinsoft.eduops.education.service;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.common.config.EduOpsProperties;
import kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate;
import kr.co.eduinsoft.eduops.education.domain.CourseRunSummary;
import kr.co.eduinsoft.eduops.education.domain.CourseRunOptions;
import kr.co.eduinsoft.eduops.education.domain.EducationFinanceSummary;
import kr.co.eduinsoft.eduops.education.mapper.CourseRunMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.Set;

@Service
public class CourseRunService {
    private static final Map<String, Set<String>> STATUS_TRANSITIONS = Map.of(
            "PROPOSED", Set.of("NEGOTIATING", "CANCELLED"),
            "NEGOTIATING", Set.of("CONFIRMED", "CANCELLED"),
            "CONFIRMED", Set.of("PREPARING", "CANCELLED"),
            "PREPARING", Set.of("RUNNING", "CANCELLED"),
            "RUNNING", Set.of("ENDED", "CANCELLED"),
            "ENDED", Set.of("CLOSED"),
            "CANCELLED", Set.of("CLOSED"),
            "CLOSED", Set.of());
    private final CourseRunMapper mapper;
    private final AuditService audit;
    private final int maxRows;
    public CourseRunService(CourseRunMapper mapper, AuditService audit, EduOpsProperties properties) {
        this.mapper = mapper; this.audit = audit; this.maxRows = properties.getGrid().getMaxFullRows();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CourseRunSummary create(EduUserPrincipal actor, UUID key, CreateRunInput input) {
        return createRun(actor, key, input, new ImportDetails(null, null, null, null, null));
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CourseRunSummary createImported(EduUserPrincipal actor, UUID key, CreateRunInput input, ImportDetails details) {
        if (details.hasFinance() && !actor.hasPermission("COURSE_RUN", "READ_FINANCE")) {
            throw new AccessDeniedException("Missing course finance permission");
        }
        return createRun(actor, key, input, details);
    }

    private CourseRunSummary createRun(EduUserPrincipal actor, UUID key, CreateRunInput input, ImportDetails details) {
        if ((input.startDate() == null) != (input.endDate() == null)
                || (input.startDate() != null && input.endDate().isBefore(input.startDate()))) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_COURSE_RUN_DATES", "교육 시작일과 종료일을 함께 확인하세요.");
        }
        boolean global = hasGlobalAccess(actor);
        boolean finance = actor.hasPermission("COURSE_RUN", "READ_FINANCE");
        CourseRunSummary prior = mapper.findCreation(key, actor.getId(), actor.getId(), global, finance);
        if (prior != null) {
            if (sameRequest(prior, input)) return prior;
            throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "다른 등록 요청에 사용한 키입니다.");
        }
        if (!mapper.hasOrganizationAccess(input.organizationId(), actor.getId(), global)) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "ORGANIZATION_NOT_FOUND", "접근 가능한 기관을 찾을 수 없습니다.");
        }
        if (!mapper.hasSeason(input.businessYear(), input.seasonCode())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "EDUCATION_SEASON_NOT_CONFIGURED", "해당 연도의 교육 분기가 설정되지 않았습니다.");
        }
        if (!mapper.isCurrentCourseRevision(input.courseId(), input.revisionId())) {
            throw new BusinessException(HttpStatus.CONFLICT, "COURSE_REVISION_STALE", "활성 과정의 최신 개정 정보를 선택하세요.");
        }
        UUID id = UUID.randomUUID();
        int inserted = mapper.insert(id, key, actor.getId(), global, input.organizationId(), input.courseId(), input.revisionId(),
                input.businessYear(), input.seasonCode(), input.startDate(), input.endDate(), "UNCONFIRMED",
                input.timeSlot() == null ? null : input.timeSlot().strip(), input.lectureHours(), input.headcount(), actor.getId(), details);
        CourseRunSummary created = inserted == 1 ? mapper.findById(id, actor.getId(), global, finance)
                : mapper.findCreation(key, actor.getId(), actor.getId(), global, finance);
        if (created == null) throw new BusinessException(HttpStatus.CONFLICT, "COURSE_RUN_CREATE_CONFLICT", "교육 개설을 등록하지 못했습니다. 조건을 확인하세요.");
        if (inserted == 0) {
            if (sameRequest(created, input)) return created;
            throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "다른 등록 요청에 사용한 키입니다.");
        }
        audit.record(actor.getId(), actor.getLoginId(), "COURSE_RUN_CREATE", "COURSE_RUN", id.toString(), "SUCCESS",
                Map.of("organizationId", input.organizationId().toString(), "courseId", input.courseId().toString(),
                        "businessYear", input.businessYear(), "seasonCode", input.seasonCode()));
        return created;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ApiPageResponse<CourseRunSummary> search(EduUserPrincipal actor, Integer year, String season,
            String keyword, int page, int size, boolean settlementDelayedOnly, UUID organizationId, String sort) {
        boolean global = hasGlobalAccess(actor);
        boolean finance = actor.hasPermission("COURSE_RUN", "READ_FINANCE");
        if (settlementDelayedOnly && !finance) {
            throw new AccessDeniedException("Missing permission COURSE_RUN:READ_FINANCE");
        }
        if (organizationId != null && !actor.hasPermission("ORGANIZATION_HISTORY", "READ")) {
            throw new AccessDeniedException("Missing permission ORGANIZATION_HISTORY:READ");
        }
        String term = keyword == null ? "" : keyword.strip();
        int limit = switch (size) { case 0 -> maxRows; case 20, 30, 50, 100 -> size; default -> 20; };
        long count = mapper.count(actor.getId(), global, year, season, term, settlementDelayedOnly, organizationId);
        if (size == 0 && count > maxRows) throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,
                "FULL_QUERY_LIMIT_EXCEEDED", "전체 조회 한도를 초과했습니다. 검색어 또는 페이지를 사용하세요.");
        int effectivePage = size == 0 ? 1 : Math.max(1, page);
        String order = switch (sort) {
            case "businessYear,asc", "organizationName,asc", "organizationName,desc", "courseName,asc", "courseName,desc",
                    "startDate,asc", "startDate,desc" -> sort;
            default -> "businessYear,desc";
        };
        List<CourseRunSummary> rows = mapper.findPage(actor.getId(), global, finance, year, season, term,
                settlementDelayedOnly, organizationId, order, limit, (long) (effectivePage - 1) * limit);
        Map<String, Object> totals = new LinkedHashMap<>();
        Map<String, Long> missingCounts = Map.of();
        if (finance) {
            var summary = mapper.summarizeFinance(actor.getId(), global, year, season, term, settlementDelayedOnly, organizationId);
            totals.put("revenue", summary.revenue());
            totals.put("contractedInstructorFee", summary.contractedInstructorFee());
            missingCounts = Map.of("revenue", summary.missingRevenueCount(),
                    "contractedInstructorFee", summary.missingContractedInstructorFeeCount());
        }
        return new ApiPageResponse<>(rows, count, totals, missingCounts, effectivePage, size == 0 ? 0 : limit,
                OffsetDateTime.now(KoreanBusinessDate.SEOUL_ZONE));
    }

    @Transactional(readOnly = true)
    public long countSettlementDelays(EduUserPrincipal actor, Integer year, String season) {
        requireDashboardFinance(actor);
        return mapper.count(actor.getId(), hasGlobalAccess(actor), year, season, "", true, null);
    }

    @Transactional(readOnly = true)
    public EducationFinanceSummary dashboardFinance(EduUserPrincipal actor, Integer year, String season) {
        requireDashboardFinance(actor);
        return mapper.summarizeFinance(actor.getId(), hasGlobalAccess(actor), year, season, "", false, null);
    }

    @Transactional(readOnly = true)
    public List<EducationFinanceSummary.Period> dashboardFinanceComparison(EduUserPrincipal actor, int year) {
        requireDashboardFinance(actor);
        return mapper.compareFinanceSeasons(actor.getId(), hasGlobalAccess(actor), year);
    }

    @Transactional(readOnly = true)
    public List<EducationFinanceSummary.Year> dashboardFinanceYears(EduUserPrincipal actor, int year) {
        requireDashboardFinance(actor);
        return mapper.compareFinanceYears(actor.getId(), hasGlobalAccess(actor), Math.max(2000, year - 4), year);
    }

    private static void requireDashboardFinance(EduUserPrincipal actor) {
        if (!actor.hasPermission("DASHBOARD", "READ_FINANCE") || !actor.hasPermission("COURSE_RUN", "READ")
                || !actor.hasPermission("COURSE_RUN", "READ_FINANCE")) {
            throw new AccessDeniedException("Missing dashboard or course finance permission");
        }
    }

    @Transactional(readOnly = true)
    public CourseRunOptions options(EduUserPrincipal actor) {
        return new CourseRunOptions(mapper.findOrganizations(actor.getId(), hasGlobalAccess(actor)),
                mapper.findCourses(), mapper.findSeasons());
    }

    @Transactional
    public CourseRunSummary update(EduUserPrincipal actor, UUID id, UpdateRunInput input) {
        validateDates(input.startDate(), input.endDate(), input.scheduleStatus());
        boolean global = hasGlobalAccess(actor);
        boolean finance = actor.hasPermission("COURSE_RUN", "READ_FINANCE");
        CourseRunSummary current = mapper.findById(id, actor.getId(), global, finance);
        if (current == null) throw notFound();
        if (!mapper.hasOrganizationAccess(input.organizationId(), actor.getId(), global)) throw notFound();
        if (!mapper.hasSeason(input.businessYear(), input.seasonCode())) {
            throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY, "EDUCATION_SEASON_NOT_CONFIGURED", "해당 연도의 교육 분기가 설정되지 않았습니다.");
        }
        if (mapper.updateDetails(id, actor.getId(), global, input.version(), input.organizationId(), input.businessYear(),
                input.seasonCode(), input.startDate(), input.endDate(), input.scheduleStatus(),
                input.timeSlot() == null ? null : input.timeSlot().strip(), input.lectureHours(), input.headcount(), actor.getId()) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "COURSE_RUN_UPDATE_CONFLICT", "교육 개설이 변경되었습니다. 목록을 새로고침하세요.");
        }
        CourseRunSummary updated = mapper.findById(id, actor.getId(), global, finance);
        audit.record(actor.getId(), actor.getLoginId(), "COURSE_RUN_UPDATE", "COURSE_RUN", id.toString(), "SUCCESS",
                Map.of("previousVersion", input.version(), "version", input.version() + 1,
                        "previousOrganizationId", current.organizationId().toString(), "organizationId", input.organizationId().toString()));
        return updated;
    }

    @Transactional
    public CourseRunSummary changeStatus(EduUserPrincipal actor, UUID id, long version, String nextStatus) {
        boolean global = hasGlobalAccess(actor);
        boolean finance = actor.hasPermission("COURSE_RUN", "READ_FINANCE");
        mapper.lockSessions(id);
        CourseRunSummary current = mapper.findById(id, actor.getId(), global, finance);
        if (current == null) throw notFound();
        if (!STATUS_TRANSITIONS.getOrDefault(current.status(), Set.of()).contains(nextStatus)) {
            throw new BusinessException(HttpStatus.CONFLICT, "INVALID_COURSE_RUN_TRANSITION", "현재 상태에서 선택한 상태로 변경할 수 없습니다.");
        }
        if (mapper.updateStatus(id, actor.getId(), global, version, nextStatus, actor.getId()) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "COURSE_RUN_UPDATE_CONFLICT", "교육 개설이 변경되었습니다. 목록을 새로고침하세요.");
        }
        CourseRunSummary updated = mapper.findById(id, actor.getId(), global, finance);
        audit.record(actor.getId(), actor.getLoginId(), "COURSE_RUN_STATUS_UPDATE", "COURSE_RUN", id.toString(), "SUCCESS",
                Map.of("previousStatus", current.status(), "status", nextStatus, "previousVersion", version, "version", version + 1));
        return updated;
    }

    private static void validateDates(LocalDate start, LocalDate end, String scheduleStatus) {
        if ((start == null) != (end == null) || (start != null && end.isBefore(start))) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_COURSE_RUN_DATES", "교육 시작일과 종료일을 함께 확인하세요.");
        }
        if ("CONFIRMED".equals(scheduleStatus) && start == null) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "CONFIRMED_SCHEDULE_REQUIRES_DATES", "일정 확정에는 시작일과 종료일이 필요합니다.");
        }
    }
    private BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "COURSE_RUN_NOT_FOUND", "접근 가능한 교육 개설을 찾을 수 없습니다.");
    }

    private static boolean sameRequest(CourseRunSummary prior, CreateRunInput input) {
        return prior.organizationId().equals(input.organizationId()) && prior.courseId().equals(input.courseId())
                && prior.revisionId().equals(input.revisionId()) && prior.businessYear() == input.businessYear()
                && prior.seasonCode().equals(input.seasonCode()) && java.util.Objects.equals(prior.startDate(), input.startDate())
                && java.util.Objects.equals(prior.endDate(), input.endDate()) && java.util.Objects.equals(prior.headcount(), input.headcount())
                && java.util.Objects.equals(prior.timeSlot(), input.timeSlot() == null ? null : input.timeSlot().strip())
                && (input.lectureHours() == null || prior.lectureHours() != null
                    && input.lectureHours().compareTo(prior.lectureHours()) == 0);
    }
    private static boolean hasGlobalAccess(EduUserPrincipal actor) {
        return actor.hasRole("SUPER_ADMIN") || actor.hasRole("ADMIN");
    }
    public record CreateRunInput(UUID organizationId, UUID courseId, UUID revisionId, int businessYear,
            String seasonCode, LocalDate startDate, LocalDate endDate, String timeSlot,
            BigDecimal lectureHours, Integer headcount) { }
    public record ImportDetails(String deliveryMode, String textbookNote, BigDecimal revenue,
                                BigDecimal contractedInstructorFee, BigDecimal plannedBookCost) {
        public boolean hasFinance() {
            return revenue != null || contractedInstructorFee != null || plannedBookCost != null;
        }
    }
    public record UpdateRunInput(long version, UUID organizationId, int businessYear, String seasonCode,
            LocalDate startDate, LocalDate endDate, String scheduleStatus, String timeSlot,
            BigDecimal lectureHours, Integer headcount) { }
}
