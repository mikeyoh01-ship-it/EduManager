package kr.co.eduinsoft.eduops.course.mapper;

import kr.co.eduinsoft.eduops.course.domain.CourseSummary;
import org.apache.ibatis.annotations.Param;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public interface CourseMapper {
    int insert(@Param("id") UUID id, @Param("key") UUID key, @Param("actorId") UUID actorId);
    CourseSummary findCreation(@Param("key") UUID key, @Param("actorId") UUID actorId);
    int insertRevision(@Param("id") UUID id, @Param("courseId") UUID courseId, @Param("revisionNo") int revisionNo,
            @Param("name") String name, @Param("category") String category, @Param("defaultHours") BigDecimal defaultHours,
            @Param("deliveryMode") String deliveryMode, @Param("textbookNote") String textbookNote,
            @Param("objective") String objective, @Param("curriculum") String curriculum, @Param("actorId") UUID actorId);
    int advanceVersion(@Param("id") UUID id, @Param("version") long version);
    int setActive(@Param("id") UUID id, @Param("version") long version, @Param("active") boolean active);
    Integer nextRevision(@Param("courseId") UUID courseId);
    CourseSummary findById(@Param("id") UUID id);
    long count(@Param("keyword") String keyword, @Param("active") Boolean active);
    List<CourseSummary> findPage(@Param("keyword") String keyword, @Param("active") Boolean active,
                                 @Param("limit") int limit, @Param("offset") long offset,
                                 @Param("descending") boolean descending);
    List<String> findAliases(@Param("courseId") UUID courseId);
    void deleteAliases(@Param("courseId") UUID courseId);
    int insertAliases(@Param("courseId") UUID courseId, @Param("aliases") List<String> aliases);
}
