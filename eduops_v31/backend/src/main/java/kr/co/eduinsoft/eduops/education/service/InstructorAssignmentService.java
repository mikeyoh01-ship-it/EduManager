package kr.co.eduinsoft.eduops.education.service;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.api.BusinessException;
import kr.co.eduinsoft.eduops.education.domain.CourseRunSummary;
import kr.co.eduinsoft.eduops.education.domain.InstructorAssignment;
import kr.co.eduinsoft.eduops.education.domain.InstructorAssignmentOptions;
import kr.co.eduinsoft.eduops.education.domain.InstructorAssignmentRow;
import kr.co.eduinsoft.eduops.education.mapper.CourseRunMapper;
import kr.co.eduinsoft.eduops.education.mapper.InstructorAssignmentMapper;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class InstructorAssignmentService {
    private final CourseRunMapper runs;
    private final InstructorAssignmentMapper assignments;
    private final AuditService audit;
    public InstructorAssignmentService(CourseRunMapper runs, InstructorAssignmentMapper assignments, AuditService audit) {
        this.runs = runs; this.assignments = assignments; this.audit = audit;
    }

    @Transactional(readOnly = true)
    public List<InstructorAssignment> list(EduUserPrincipal actor, UUID runId) {
        requireInstructorRead(actor);
        requireRun(actor, runId);
        return assignments.findByRun(runId).stream().map(this::withSessions).toList();
    }

    @Transactional(readOnly = true)
    public InstructorAssignmentOptions options(EduUserPrincipal actor, UUID runId) {
        requireInstructorRead(actor);
        requireRun(actor, runId);
        return new InstructorAssignmentOptions(assignments.findActiveInstructors(), assignments.findSessions(runId));
    }

    @Transactional
    public InstructorAssignment create(EduUserPrincipal actor, UUID runId, UUID key, UUID instructorId, List<UUID> sessionIds) {
        requireInstructorRead(actor);
        runs.lockSessions(runId);
        requireEditableRun(actor, runId);
        List<UUID> desired = normalizeSessionIds(sessionIds);
        InstructorAssignmentRow prior = assignments.findCreation(key, actor.getId());
        if (prior != null) {
            if (prior.runId().equals(runId) && prior.instructorId().equals(instructorId)
                    && assignments.findSessionIds(prior.id()).equals(desired)) return withSessions(prior);
            throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "다른 강사 배정 요청에 사용한 키입니다.");
        }
        validateSessions(runId, desired);
        if (!assignments.isActiveInstructor(instructorId)) {
            throw new BusinessException(HttpStatus.NOT_FOUND, "ACTIVE_INSTRUCTOR_NOT_FOUND", "활성 강사를 찾을 수 없습니다.");
        }
        assignments.lockInstructor(instructorId);
        if (assignments.hasActiveAssignment(runId, instructorId)) {
            throw new BusinessException(HttpStatus.CONFLICT, "INSTRUCTOR_ALREADY_ASSIGNED", "강사가 이미 이 교육에 배정되어 있습니다.");
        }
        UUID id = UUID.randomUUID();
        if (hasOverlap(instructorId, id, desired)) throw overlapException();
        int inserted = assignments.insert(id, runId, key, instructorId, actor.getId());
        if (inserted == 0) {
            InstructorAssignmentRow existing = assignments.findCreation(key, actor.getId());
            if (existing != null && existing.runId().equals(runId) && existing.instructorId().equals(instructorId)
                    && assignments.findSessionIds(existing.id()).equals(desired)) return withSessions(existing);
            throw new BusinessException(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "다른 강사 배정 요청에 사용한 키입니다.");
        }
        if (!desired.isEmpty()) assignments.insertSessionLinks(id, actor.getId(), desired);
        audit.record(actor.getId(), actor.getLoginId(), "INSTRUCTOR_ASSIGNMENT_CREATE", "COURSE_RUN", runId.toString(), "SUCCESS",
                Map.of("assignmentId", id.toString(), "instructorId", instructorId.toString(), "sessionCount", desired.size()));
        return withSessions(assignments.findById(runId, id));
    }

    @Transactional
    public InstructorAssignment replaceSessions(EduUserPrincipal actor, UUID runId, UUID assignmentId,
            long version, List<UUID> sessionIds) {
        requireInstructorRead(actor);
        runs.lockSessions(runId);
        requireEditableRun(actor, runId);
        InstructorAssignmentRow current = requireAssignment(runId, assignmentId);
        List<UUID> desired = normalizeSessionIds(sessionIds);
        validateSessions(runId, desired);
        assignments.lockInstructor(current.instructorId());
        if (hasOverlap(current.instructorId(), assignmentId, desired)) throw overlapException();
        if (assignments.updateVersion(assignmentId, runId, version, actor.getId()) == 0) throw conflict();
        assignments.softDeleteMissingSessionLinks(assignmentId, desired);
        if (!desired.isEmpty()) assignments.insertSessionLinks(assignmentId, actor.getId(), desired);
        audit.record(actor.getId(), actor.getLoginId(), "INSTRUCTOR_ASSIGNMENT_SESSIONS_UPDATE", "COURSE_RUN", runId.toString(), "SUCCESS",
                Map.of("assignmentId", assignmentId.toString(), "sessionCount", desired.size(), "version", version + 1));
        return withSessions(assignments.findById(runId, assignmentId));
    }

    @Transactional
    public void delete(EduUserPrincipal actor, UUID runId, UUID assignmentId, long version) {
        requireInstructorRead(actor);
        runs.lockSessions(runId);
        requireEditableRun(actor, runId);
        InstructorAssignmentRow current = requireAssignment(runId, assignmentId);
        assignments.lockInstructor(current.instructorId());
        if (assignments.deactivate(assignmentId, runId, version, actor.getId()) == 0) throw conflict();
        assignments.softDeleteMissingSessionLinks(assignmentId, List.of());
        audit.record(actor.getId(), actor.getLoginId(), "INSTRUCTOR_ASSIGNMENT_DELETE", "COURSE_RUN", runId.toString(), "SUCCESS",
                Map.of("assignmentId", assignmentId.toString(), "version", version + 1));
    }

    private InstructorAssignment withSessions(InstructorAssignmentRow row) {
        return new InstructorAssignment(row.id(), row.runId(), row.instructorId(), row.instructorName(),
                row.primarySkill(), row.feeUnit(), row.status(), row.version(), assignments.findSessionIds(row.id()));
    }
    private InstructorAssignmentRow requireAssignment(UUID runId, UUID id) {
        InstructorAssignmentRow row = assignments.findById(runId, id);
        if (row == null) throw new BusinessException(HttpStatus.NOT_FOUND, "INSTRUCTOR_ASSIGNMENT_NOT_FOUND", "강사 배정을 찾을 수 없습니다.");
        return row;
    }
    private CourseRunSummary requireRun(EduUserPrincipal actor, UUID runId) {
        boolean global = actor.hasRole("SUPER_ADMIN") || actor.hasRole("ADMIN");
        CourseRunSummary row = runs.findById(runId, actor.getId(), global, actor.hasPermission("COURSE_RUN", "READ_FINANCE"));
        if (row == null) throw new BusinessException(HttpStatus.NOT_FOUND, "COURSE_RUN_NOT_FOUND", "접근 가능한 교육 개설을 찾을 수 없습니다.");
        return row;
    }
    private void requireEditableRun(EduUserPrincipal actor, UUID runId) {
        CourseRunSummary row = requireRun(actor, runId);
        if ("CANCELLED".equals(row.status()) || "CLOSED".equals(row.status())) {
            throw new BusinessException(HttpStatus.CONFLICT, "COURSE_RUN_NOT_EDITABLE", "마감 또는 취소된 교육에는 강사를 배정할 수 없습니다.");
        }
    }
    private void validateSessions(UUID runId, List<UUID> ids) {
        if (!ids.isEmpty() && assignments.countSessions(runId, ids) != ids.size()) {
            throw new BusinessException(HttpStatus.BAD_REQUEST, "INVALID_COURSE_SESSIONS", "현재 교육에 속한 회차만 선택할 수 있습니다.");
        }
    }
    private boolean hasOverlap(UUID instructorId, UUID assignmentId, List<UUID> ids) {
        return !ids.isEmpty() && assignments.hasScheduleOverlap(instructorId, assignmentId, ids);
    }
    private static List<UUID> normalizeSessionIds(List<UUID> values) {
        if (values == null) return List.of();
        List<UUID> unique = values.stream().distinct().sorted().toList();
        if (unique.size() != values.size()) throw new BusinessException(HttpStatus.BAD_REQUEST, "DUPLICATE_COURSE_SESSION", "회차를 중복 선택할 수 없습니다.");
        return unique;
    }
    private static BusinessException overlapException() {
        return new BusinessException(HttpStatus.CONFLICT, "INSTRUCTOR_SCHEDULE_OVERLAP", "강사의 다른 교육 회차와 시간이 겹칩니다.");
    }
    private static BusinessException conflict() {
        return new BusinessException(HttpStatus.CONFLICT, "INSTRUCTOR_ASSIGNMENT_UPDATE_CONFLICT", "강사 배정이 변경되었습니다. 목록을 새로고침하세요.");
    }

    private static void requireInstructorRead(EduUserPrincipal actor) {
        if (!actor.hasPermission("INSTRUCTOR", "READ")) {
            throw new BusinessException(HttpStatus.FORBIDDEN, "INSTRUCTOR_READ_REQUIRED", "강사 기본정보 조회 권한이 필요합니다.");
        }
    }
}
