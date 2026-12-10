package kr.co.eduinsoft.eduops.education.mapper;

import kr.co.eduinsoft.eduops.education.domain.InstructorAssignmentRow;
import kr.co.eduinsoft.eduops.education.domain.InstructorAssignmentOptions;
import org.apache.ibatis.annotations.Param;
import java.util.List;
import java.util.UUID;

public interface InstructorAssignmentMapper {
    int lockInstructor(@Param("instructorId") UUID instructorId);
    boolean isActiveInstructor(@Param("instructorId") UUID instructorId);
    boolean hasActiveAssignment(@Param("runId") UUID runId, @Param("instructorId") UUID instructorId);
    int countSessions(@Param("runId") UUID runId, @Param("sessionIds") List<UUID> sessionIds);
    boolean hasScheduleOverlap(@Param("instructorId") UUID instructorId, @Param("assignmentId") UUID assignmentId,
            @Param("sessionIds") List<UUID> sessionIds);
    InstructorAssignmentRow findCreation(@Param("key") UUID key, @Param("actorId") UUID actorId);
    int insert(@Param("id") UUID id, @Param("runId") UUID runId,
            @Param("key") UUID key,
            @Param("instructorId") UUID instructorId, @Param("actorId") UUID actorId);
    int insertSessionLinks(@Param("assignmentId") UUID assignmentId, @Param("actorId") UUID actorId,
            @Param("sessionIds") List<UUID> sessionIds);
    List<InstructorAssignmentRow> findByRun(@Param("runId") UUID runId);
    InstructorAssignmentRow findById(@Param("runId") UUID runId, @Param("assignmentId") UUID assignmentId);
    List<UUID> findSessionIds(@Param("assignmentId") UUID assignmentId);
    List<UUID> findInstructorIdsBySession(@Param("sessionId") UUID sessionId);
    boolean hasSessionOverlap(@Param("sessionId") UUID sessionId,
            @Param("startAt") java.time.OffsetDateTime startAt, @Param("endAt") java.time.OffsetDateTime endAt);
    int updateVersion(@Param("assignmentId") UUID assignmentId, @Param("runId") UUID runId,
            @Param("version") long version, @Param("actorId") UUID actorId);
    int deactivate(@Param("assignmentId") UUID assignmentId, @Param("runId") UUID runId,
            @Param("version") long version, @Param("actorId") UUID actorId);
    int softDeleteMissingSessionLinks(@Param("assignmentId") UUID assignmentId, @Param("sessionIds") List<UUID> sessionIds);
    int reactivateSessionLinks(@Param("assignmentId") UUID assignmentId, @Param("actorId") UUID actorId,
            @Param("sessionIds") List<UUID> sessionIds);
    List<InstructorAssignmentOptions.InstructorOption> findActiveInstructors();
    List<InstructorAssignmentOptions.SessionOption> findSessions(@Param("runId") UUID runId);
}
