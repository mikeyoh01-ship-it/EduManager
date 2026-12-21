package kr.co.eduinsoft.eduops.education.mapper;

import kr.co.eduinsoft.eduops.education.domain.CourseRunSummary;
import kr.co.eduinsoft.eduops.education.domain.EducationFinanceSummary;
import kr.co.eduinsoft.eduops.education.service.CourseRunService.ImportDetails;
import org.apache.ibatis.annotations.Param;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import kr.co.eduinsoft.eduops.education.domain.CourseRunOptions;
import kr.co.eduinsoft.eduops.education.domain.CourseSession;
import java.time.OffsetDateTime;

public interface CourseRunMapper {
    int insert(@Param("id") UUID id, @Param("key") UUID key, @Param("actorId") UUID actorId,
            @Param("globalAccess") boolean globalAccess, @Param("organizationId") UUID organizationId,
            @Param("courseId") UUID courseId, @Param("revisionId") UUID revisionId,
            @Param("businessYear") int businessYear, @Param("seasonCode") String seasonCode,
            @Param("startDate") LocalDate startDate, @Param("endDate") LocalDate endDate,
            @Param("scheduleStatus") String scheduleStatus, @Param("timeSlot") String timeSlot,
            @Param("lectureHours") BigDecimal lectureHours, @Param("headcount") Integer headcount,
            @Param("ownerId") UUID ownerId, @Param("details") ImportDetails details);
    CourseRunSummary findCreation(@Param("key") UUID key, @Param("actorId") UUID actorId,
            @Param("userId") UUID userId, @Param("globalAccess") boolean globalAccess,
            @Param("readFinance") boolean readFinance);
    CourseRunSummary findById(@Param("id") UUID id, @Param("userId") UUID userId,
            @Param("globalAccess") boolean globalAccess, @Param("readFinance") boolean readFinance);
    long count(@Param("userId") UUID userId, @Param("globalAccess") boolean globalAccess,
            @Param("businessYear") Integer businessYear, @Param("seasonCode") String seasonCode,
            @Param("keyword") String keyword, @Param("settlementDelayedOnly") boolean settlementDelayedOnly,
            @Param("mine") boolean mine, @Param("issue") String issue,
            @Param("organizationId") UUID organizationId);
    EducationFinanceSummary summarizeFinance(@Param("userId") UUID userId, @Param("globalAccess") boolean globalAccess,
            @Param("countBooks") boolean countBooks, @Param("countPayments") boolean countPayments,
            @Param("businessYear") Integer businessYear, @Param("seasonCode") String seasonCode,
            @Param("keyword") String keyword, @Param("settlementDelayedOnly") boolean settlementDelayedOnly,
            @Param("mine") boolean mine, @Param("issue") String issue,
            @Param("organizationId") UUID organizationId);
    List<EducationFinanceSummary.Period> compareFinanceSeasons(@Param("userId") UUID userId,
            @Param("globalAccess") boolean globalAccess, @Param("businessYear") int businessYear);
    List<EducationFinanceSummary.Year> compareFinanceYears(@Param("userId") UUID userId,
            @Param("globalAccess") boolean globalAccess, @Param("firstYear") int firstYear, @Param("lastYear") int lastYear);
    List<CourseRunSummary> findPage(@Param("userId") UUID userId, @Param("globalAccess") boolean globalAccess,
            @Param("readInstructor") boolean readInstructor, @Param("readTasks") boolean readTasks,
            @Param("readBooks") boolean readBooks, @Param("readPayments") boolean readPayments,
            @Param("readFinance") boolean readFinance, @Param("businessYear") Integer businessYear,
            @Param("seasonCode") String seasonCode, @Param("keyword") String keyword,
            @Param("settlementDelayedOnly") boolean settlementDelayedOnly, @Param("mine") boolean mine, @Param("issue") String issue,
            @Param("organizationId") UUID organizationId,
            @Param("sort") String sort, @Param("limit") int limit, @Param("offset") long offset);
    boolean hasOrganizationAccess(@Param("organizationId") UUID organizationId, @Param("userId") UUID userId,
            @Param("globalAccess") boolean globalAccess);
    boolean isCurrentCourseRevision(@Param("courseId") UUID courseId, @Param("revisionId") UUID revisionId);
    boolean hasSeason(@Param("businessYear") int businessYear, @Param("seasonCode") String seasonCode);
    List<CourseRunOptions.OrganizationOption> findOrganizations(@Param("userId") UUID userId, @Param("globalAccess") boolean globalAccess);
    List<CourseRunOptions.CourseOption> findCourses();
    List<CourseRunOptions.SeasonOption> findSeasons();
    int updateDetails(@Param("id") UUID id, @Param("userId") UUID userId, @Param("globalAccess") boolean globalAccess,
            @Param("version") long version, @Param("organizationId") UUID organizationId,
            @Param("businessYear") int businessYear, @Param("seasonCode") String seasonCode,
            @Param("startDate") LocalDate startDate, @Param("endDate") LocalDate endDate,
            @Param("scheduleStatus") String scheduleStatus, @Param("timeSlot") String timeSlot,
            @Param("lectureHours") BigDecimal lectureHours, @Param("headcount") Integer headcount,
            @Param("actorId") UUID actorId);
    int updateStatus(@Param("id") UUID id, @Param("userId") UUID userId, @Param("globalAccess") boolean globalAccess,
            @Param("version") long version, @Param("status") String status, @Param("actorId") UUID actorId);
    int updateSettlement(@Param("id") UUID id, @Param("userId") UUID userId, @Param("globalAccess") boolean globalAccess,
            @Param("version") long version, @Param("settlement") String settlement);
    int lockSessions(@Param("runId") UUID runId);
    int lockPayments(@Param("runId") UUID runId);
    String closeBlocker(@Param("runId") UUID runId);
    List<CourseSession> findSessions(@Param("runId") UUID runId);
    boolean hasSessionOverlap(@Param("runId") UUID runId, @Param("sessionId") UUID sessionId,
            @Param("startAt") OffsetDateTime startAt, @Param("endAt") OffsetDateTime endAt);
    boolean belongsToRun(@Param("runId") UUID runId, @Param("sessionId") UUID sessionId);
    int insertSession(@Param("id") UUID id, @Param("runId") UUID runId, @Param("startAt") OffsetDateTime startAt,
            @Param("endAt") OffsetDateTime endAt, @Param("title") String title, @Param("actorId") UUID actorId);
    int updateSession(@Param("id") UUID id, @Param("runId") UUID runId, @Param("version") long version,
            @Param("startAt") OffsetDateTime startAt, @Param("endAt") OffsetDateTime endAt,
            @Param("title") String title, @Param("actorId") UUID actorId);
    int deleteSession(@Param("id") UUID id, @Param("runId") UUID runId, @Param("version") long version,
            @Param("actorId") UUID actorId);
}
