package kr.co.eduinsoft.eduops.instructor.mapper;

import kr.co.eduinsoft.eduops.instructor.Instructor;
import kr.co.eduinsoft.eduops.instructor.Instructor.Contact;
import kr.co.eduinsoft.eduops.instructor.Instructor.Profile;
import kr.co.eduinsoft.eduops.instructor.Instructor.ScheduleRow;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

public interface InstructorMapper {
    record Filter(String keyword, Boolean active) {}

    long count(@Param("filter") Filter filter);

    List<Instructor> findPage(@Param("filter") Filter filter, @Param("descending") boolean descending,
                              @Param("limit") int limit, @Param("offset") long offset);

    long countSchedule(@Param("instructorId") UUID instructorId, @Param("userId") UUID userId,
                       @Param("globalAccess") boolean globalAccess);

    List<ScheduleRow> findSchedule(@Param("instructorId") UUID instructorId, @Param("userId") UUID userId,
                                   @Param("globalAccess") boolean globalAccess, @Param("limit") int limit,
                                   @Param("offset") long offset);

    Contact findContact(@Param("id") UUID id);

    Long findVersion(@Param("id") UUID id);

    List<Instructor.Payee> linkedPayees(@Param("id") UUID id);

    List<Instructor.Payee> searchUnlinkedPayees(@Param("keyword") String keyword);

    int advanceVersion(@Param("id") UUID id, @Param("version") long version, @Param("actor") UUID actor);

    int setPayeeLink(@Param("id") UUID id, @Param("payeeId") UUID payeeId, @Param("linked") boolean linked);

    int updateContact(@Param("id") UUID id, @Param("version") long version, @Param("actor") UUID actor,
                      @Param("phone") String phone, @Param("email") String email);

    int insert(@Param("id") UUID id, @Param("actor") UUID actor, @Param("key") UUID key,
               @Param("hash") String hash, @Param("profile") Profile profile);

    UUID findCreation(@Param("actor") UUID actor, @Param("key") UUID key, @Param("hash") String hash);

    int update(@Param("id") UUID id, @Param("version") long version, @Param("actor") UUID actor,
               @Param("profile") Profile profile, @Param("active") boolean active);

    void deleteSkills(@Param("id") UUID id);

    void insertSkills(@Param("id") UUID id, @Param("skills") List<String> skills);
}
