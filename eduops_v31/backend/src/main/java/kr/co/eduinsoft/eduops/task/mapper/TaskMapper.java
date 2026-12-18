package kr.co.eduinsoft.eduops.task.mapper;

import kr.co.eduinsoft.eduops.task.TaskRow;
import kr.co.eduinsoft.eduops.task.ContractDeadline;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface TaskMapper {

    record Scope(UUID userId, boolean globalAccess, boolean readEducation, boolean readPlatform) {}
    record Filter(String keyword, String status, boolean overdueOnly, boolean mine, LocalDate today, UUID runId,
                  boolean readFinance, boolean settlementDelayedOnly) {}

    long count(@Param("scope") Scope scope, @Param("filter") Filter filter);

    List<TaskRow> findPage(@Param("scope") Scope scope, @Param("filter") Filter filter,
                           @Param("descending") boolean descending, @Param("limit") int limit,
                           @Param("offset") long offset);

    int updateStatus(@Param("scope") Scope scope, @Param("id") UUID id,
                     @Param("version") long version, @Param("status") String status);

    String deadlineCourseStatus(@Param("scope") Scope scope, @Param("runId") UUID runId, @Param("lock") boolean lock);

    List<ContractDeadline> findDeadlines(@Param("runId") UUID runId);

    int insertDeadline(@Param("runId") UUID runId, @Param("type") ContractDeadline.Type type,
                       @Param("dueDate") LocalDate dueDate);

    int updateDeadline(@Param("scope") Scope scope, @Param("runId") UUID runId, @Param("type") ContractDeadline.Type type,
                       @Param("dueDate") LocalDate dueDate, @Param("version") long version);
}
