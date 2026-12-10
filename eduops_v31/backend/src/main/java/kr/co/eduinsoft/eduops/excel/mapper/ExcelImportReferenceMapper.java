package kr.co.eduinsoft.eduops.excel.mapper;

import org.apache.ibatis.annotations.Param;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public interface ExcelImportReferenceMapper {
    List<OrganizationMatch> findUnambiguousActiveOrganizations(@Param("names") Set<String> names);

    List<CourseRevisionMatch> findActiveCourseRevisions(@Param("codes") Set<String> codes);

    Set<String> findExistingCourseNames(@Param("names") Set<String> names);

    Set<InstructorIdentity> findExistingInstructors(@Param("identities") Set<InstructorIdentity> identities);

    Set<Integer> findExistingYears(@Param("years") Set<Integer> years);

    Set<PlatformIdentity> findExistingPlatforms(@Param("identities") Set<PlatformIdentity> identities);

    Set<SeasonKey> findExistingSeasons(@Param("seasons") Set<SeasonKey> seasons);

    Set<EducationIdentity> findExistingEducation(@Param("identities") Set<EducationIdentity> identities);

    List<OrganizationMatch> findBookTitles(@Param("names") Set<String> names);
    List<OrganizationMatch> findBookSuppliers(@Param("names") Set<String> names);
    List<BookRunMatch> findBookRuns(@Param("keys") Set<BookRunKey> keys);
    Set<Integer> findExistingBookRows(@Param("candidates") List<BookCandidate> candidates);

    record OrganizationMatch(String name, UUID id) {}
    record InstructorIdentity(String name, String primarySkill) {}
    record PlatformIdentity(UUID organizationId, Integer businessYear, String serviceName, LocalDate startDate,
                            LocalDate endDate) {}
    record CourseRevisionMatch(String code, UUID courseId, UUID revisionId, String name) {}
    record SeasonKey(Integer year, String season) {}
    record EducationIdentity(UUID organizationId, UUID courseId, Integer businessYear, String seasonCode,
                             LocalDate startDate, LocalDate endDate, String timeSlot) {}
    record BookRunKey(UUID organizationId, Integer businessYear, String name) {}
    record BookRunMatch(UUID organizationId, Integer businessYear, String name, UUID id) {}
    record BookLineKey(UUID organizationId, UUID supplierId, UUID runId, Integer businessYear, LocalDate orderDate,
                       UUID bookId, int quantity, BigDecimal unitPrice) {}
    record BookCandidate(int row, BookLineKey key) {}
}
