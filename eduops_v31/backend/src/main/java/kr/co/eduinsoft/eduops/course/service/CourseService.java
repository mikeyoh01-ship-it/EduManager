package kr.co.eduinsoft.eduops.course.service;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.ApiPageResponse;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.common.config.EduOpsProperties;
import kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate;
import kr.co.eduinsoft.eduops.course.domain.CourseSummary;
import kr.co.eduinsoft.eduops.course.mapper.CourseMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class CourseService {
    private final CourseMapper mapper;
    private final AuditService audit;
    private final int maxRows;
    public CourseService(CourseMapper mapper, AuditService audit, EduOpsProperties properties) {
        this.mapper = mapper; this.audit = audit; this.maxRows = properties.getGrid().getMaxFullRows();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public CourseSummary create(EduUserPrincipal actor, UUID key, CourseInput input) {
        UUID id = UUID.randomUUID();
        mapper.insert(id, key, actor.getId());
        CourseSummary replay = mapper.findCreation(key, actor.getId());
        if (replay != null) return replay;
        int revision = 1;
        mapper.insertRevision(UUID.randomUUID(), id, revision, input.name().strip(), optional(input.category()),
                input.defaultHours(), optional(input.deliveryMode()), optional(input.textbookNote()),
                optional(input.objective()), optional(input.curriculum()), actor.getId());
        CourseSummary created = mapper.findById(id);
        audit.record(actor.getId(), actor.getLoginId(), "COURSE_CREATE", "COURSE", id.toString(), "SUCCESS",
                Map.of("code", created.code(), "revision", revision));
        return created;
    }

    @Transactional
    public CourseSummary revise(EduUserPrincipal actor, UUID id, long version, CourseInput input) {
        if (mapper.advanceVersion(id, version) == 0) conflictOrNotFound(id);
        Integer revision = mapper.nextRevision(id);
        mapper.insertRevision(UUID.randomUUID(), id, revision, input.name().strip(), optional(input.category()),
                input.defaultHours(), optional(input.deliveryMode()), optional(input.textbookNote()),
                optional(input.objective()), optional(input.curriculum()), actor.getId());
        CourseSummary updated = mapper.findById(id);
        audit.record(actor.getId(), actor.getLoginId(), "COURSE_REVISION_CREATE", "COURSE", id.toString(), "SUCCESS",
                Map.of("previousVersion", version, "version", version + 1, "revision", revision));
        return updated;
    }

    @Transactional
    public CourseSummary setActive(EduUserPrincipal actor, UUID id, long version, boolean active) {
        if (mapper.setActive(id, version, active) == 0) {
            CourseSummary current = mapper.findById(id);
            if (current == null) throw notFound();
            if (current.version() == version && current.active() == active) return current;
            throw new BusinessException(HttpStatus.CONFLICT, "COURSE_UPDATE_CONFLICT", "과정이 변경되었습니다. 목록을 새로고침하세요.");
        }
        CourseSummary updated = mapper.findById(id);
        audit.record(actor.getId(), actor.getLoginId(), active ? "COURSE_ACTIVATE" : "COURSE_DEACTIVATE",
                "COURSE", id.toString(), "SUCCESS", Map.of("previousVersion", version, "version", version + 1));
        return updated;
    }

    @Transactional(readOnly = true)
    public CourseAliases aliases(UUID id) {
        get(id);
        return new CourseAliases(mapper.findById(id).version(), mapper.findAliases(id));
    }

    @Transactional
    public CourseAliases replaceAliases(EduUserPrincipal actor, UUID id, long version, List<String> aliases) {
        List<String> normalized = aliases.stream().map(String::strip).distinct().sorted().toList();
        if (normalized.size() != aliases.size() || normalized.stream().anyMatch(String::isBlank)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_COURSE_ALIASES", "별칭은 비어 있거나 중복될 수 없습니다.");
        }
        if (mapper.advanceVersion(id, version) == 0) conflictOrNotFound(id);
        List<String> previous = mapper.findAliases(id);
        mapper.deleteAliases(id);
        if (!normalized.isEmpty() && mapper.insertAliases(id, normalized) != normalized.size()) {
            throw new BusinessException(HttpStatus.CONFLICT, "COURSE_ALIAS_CONFLICT", "다른 과정에서 이미 사용하는 별칭이 있습니다.");
        }
        audit.record(actor.getId(), actor.getLoginId(), "COURSE_ALIAS_UPDATE", "COURSE", id.toString(), "SUCCESS",
                Map.of("previousCount", previous.size(), "currentCount", normalized.size(), "version", version + 1));
        return new CourseAliases(version + 1, normalized);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public ApiPageResponse<CourseSummary> search(String keyword, Boolean active, int page, int size, String sort) {
        String term = keyword == null ? "" : keyword.strip();
        int limit = switch (size) { case 0 -> maxRows; case 20, 30, 50, 100 -> size; default -> 20; };
        long count = mapper.count(term, active);
        if (size == 0 && count > maxRows) throw new BusinessException(HttpStatus.UNPROCESSABLE_ENTITY,
                "FULL_QUERY_LIMIT_EXCEEDED", "전체 조회 한도를 초과했습니다. 검색어 또는 페이지를 사용하세요.");
        int effectivePage = size == 0 ? 1 : Math.max(1, page);
        List<CourseSummary> rows = mapper.findPage(term, active, limit, (long) (effectivePage - 1) * limit,
                "name,desc".equals(sort));
        return new ApiPageResponse<>(rows, count, Map.of(), Map.of(), effectivePage, size == 0 ? 0 : limit,
                OffsetDateTime.now(KoreanBusinessDate.SEOUL_ZONE));
    }

    @Transactional(readOnly = true)
    public CourseSummary get(UUID id) {
        CourseSummary row = mapper.findById(id);
        if (row == null) throw notFound();
        return row;
    }

    private void conflictOrNotFound(UUID id) {
        if (mapper.findById(id) == null) throw notFound();
        throw new BusinessException(HttpStatus.CONFLICT, "COURSE_UPDATE_CONFLICT", "과정이 변경되었습니다. 목록을 새로고침하세요.");
    }
    private BusinessException notFound() {
        return new BusinessException(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "과정을 찾을 수 없습니다.");
    }
    private static String optional(String value) { return value == null || value.isBlank() ? null : value.strip(); }

    public record CourseInput(String name, String category, BigDecimal defaultHours, String deliveryMode,
                              String textbookNote, String objective, String curriculum) { }
    public record CourseAliases(long version, List<String> aliases) { }
}
