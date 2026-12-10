package kr.co.eduinsoft.eduops.education.service;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.education.domain.CourseRunSummary;
import kr.co.eduinsoft.eduops.education.domain.CourseSession;
import kr.co.eduinsoft.eduops.education.mapper.CourseRunMapper;
import kr.co.eduinsoft.eduops.education.mapper.InstructorAssignmentMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class CourseSessionService {
    private final CourseRunMapper mapper;
    private final InstructorAssignmentMapper assignments;
    private final AuditService audit;
    public CourseSessionService(CourseRunMapper mapper, InstructorAssignmentMapper assignments, AuditService audit) {
        this.mapper = mapper; this.assignments = assignments; this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<CourseSession> list(EduUserPrincipal actor, UUID runId) {
        requireRun(actor, runId);
        return mapper.findSessions(runId);
    }

    @Transactional
    public CourseSession create(EduUserPrincipal actor, UUID runId, OffsetDateTime startAt, OffsetDateTime endAt, String title) {
        validateInterval(startAt, endAt);
        mapper.lockSessions(runId);
        requireEditableRun(actor, runId);
        rejectOverlap(runId, null, startAt, endAt);
        UUID id = UUID.randomUUID();
        mapper.insertSession(id, runId, startAt, endAt, normalizeTitle(title), actor.getId());
        audit.record(actor.getId(), actor.getLoginId(), "COURSE_SESSION_CREATE", "COURSE_RUN", runId.toString(), "SUCCESS",
                Map.of("sessionId", id.toString()));
        return new CourseSession(id, runId, startAt, endAt, normalizeTitle(title), 0);
    }

    @Transactional
    public CourseSession update(EduUserPrincipal actor, UUID runId, UUID sessionId, long version,
            OffsetDateTime startAt, OffsetDateTime endAt, String title) {
        validateInterval(startAt, endAt);
        mapper.lockSessions(runId);
        requireEditableRun(actor, runId);
        if (!mapper.belongsToRun(runId, sessionId)) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "COURSE_SESSION_NOT_FOUND", "교육의 회차를 찾을 수 없습니다.");
        }
        lockAssignedInstructors(sessionId);
        if (assignments.hasSessionOverlap(sessionId, startAt, endAt)) {
            throw new BusinessException(HttpStatus.CONFLICT, "INSTRUCTOR_SCHEDULE_OVERLAP", "변경할 회차와 겹치는 강사 배정이 있습니다.");
        }
        rejectOverlap(runId, sessionId, startAt, endAt);
        if (mapper.updateSession(sessionId, runId, version, startAt, endAt, normalizeTitle(title), actor.getId()) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "COURSE_SESSION_UPDATE_CONFLICT", "회차가 변경되었거나 존재하지 않습니다.");
        }
        audit.record(actor.getId(), actor.getLoginId(), "COURSE_SESSION_UPDATE", "COURSE_RUN", runId.toString(), "SUCCESS",
                Map.of("sessionId", sessionId.toString(), "version", version + 1));
        return new CourseSession(sessionId, runId, startAt, endAt, normalizeTitle(title), version + 1);
    }

    @Transactional
    public void delete(EduUserPrincipal actor, UUID runId, UUID sessionId, long version) {
        mapper.lockSessions(runId);
        requireEditableRun(actor, runId);
        if (mapper.deleteSession(sessionId, runId, version, actor.getId()) == 0) {
            throw new BusinessException(HttpStatus.CONFLICT, "COURSE_SESSION_UPDATE_CONFLICT", "회차가 변경되었거나 존재하지 않습니다.");
        }
        audit.record(actor.getId(), actor.getLoginId(), "COURSE_SESSION_DELETE", "COURSE_RUN", runId.toString(), "SUCCESS",
                Map.of("sessionId", sessionId.toString(), "version", version + 1));
    }

    private CourseRunSummary requireRun(EduUserPrincipal actor, UUID runId) {
        boolean global = actor.hasRole("SUPER_ADMIN") || actor.hasRole("ADMIN");
        CourseRunSummary run = mapper.findById(runId, actor.getId(), global, actor.hasPermission("COURSE_RUN", "READ_FINANCE"));
        if (run == null) throw new BusinessException(HttpStatus.NOT_FOUND, "COURSE_RUN_NOT_FOUND", "접근 가능한 교육 개설을 찾을 수 없습니다.");
        return run;
    }
    private CourseRunSummary requireEditableRun(EduUserPrincipal actor, UUID runId) {
        CourseRunSummary run = requireRun(actor, runId);
        if ("CLOSED".equals(run.status()) || "CANCELLED".equals(run.status())) {
            throw new BusinessException(HttpStatus.CONFLICT, "COURSE_RUN_NOT_EDITABLE", "마감 또는 취소된 교육의 회차는 변경할 수 없습니다.");
        }
        return run;
    }
    private void rejectOverlap(UUID runId, UUID sessionId, OffsetDateTime startAt, OffsetDateTime endAt) {
        if (mapper.hasSessionOverlap(runId, sessionId, startAt, endAt)) {
            throw new BusinessException(HttpStatus.CONFLICT, "COURSE_SESSION_OVERLAP", "같은 교육의 다른 회차와 시간이 겹칩니다.");
        }
    }
    private void lockAssignedInstructors(UUID sessionId) {
        assignments.findInstructorIdsBySession(sessionId).forEach(assignments::lockInstructor);
    }
    private static void validateInterval(OffsetDateTime startAt, OffsetDateTime endAt) {
        if (startAt == null || endAt == null || !startAt.isBefore(endAt)) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_COURSE_SESSION_TIME", "회차 종료 시각은 시작 시각 이후여야 합니다.");
        }
    }
    private static String normalizeTitle(String title) {
        if (title == null || title.isBlank()) return null;
        return title.strip();
    }
}
