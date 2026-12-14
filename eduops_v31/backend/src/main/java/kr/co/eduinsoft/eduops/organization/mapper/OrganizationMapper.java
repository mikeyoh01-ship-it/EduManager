package kr.co.eduinsoft.eduops.organization.mapper;

import kr.co.eduinsoft.eduops.organization.domain.OrganizationSummary;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.UUID;

public interface OrganizationMapper {
    Boolean directoryAccess(@Param("id") UUID id, @Param("userId") UUID userId,
                            @Param("globalAccess") boolean globalAccess, @Param("lock") boolean lock);

    int insert(@Param("id") UUID id, @Param("name") String name,
               @Param("actorId") UUID actorId, @Param("key") UUID key);

    OrganizationSummary findCreation(@Param("actorId") UUID actorId, @Param("key") UUID key);

    void assignScope(@Param("actorId") UUID actorId, @Param("id") UUID id);

    int update(@Param("id") UUID id, @Param("name") String name, @Param("active") boolean active,
               @Param("version") long version, @Param("actorId") UUID actorId,
               @Param("globalAccess") boolean globalAccess);

    Long findVersion(@Param("id") UUID id, @Param("userId") UUID userId,
                     @Param("globalAccess") boolean globalAccess);

    int advanceVersion(@Param("id") UUID id, @Param("version") long version,
                       @Param("userId") UUID userId, @Param("globalAccess") boolean globalAccess);

    List<String> findAliases(@Param("id") UUID id);

    void deleteAliases(@Param("id") UUID id, @Param("aliases") List<String> aliases);

    int insertAliases(@Param("id") UUID id, @Param("aliases") List<String> aliases);

    long count(@Param("userId") UUID userId, @Param("globalAccess") boolean globalAccess,
               @Param("keyword") String keyword, @Param("active") Boolean active);

    List<OrganizationSummary> findPage(
            @Param("userId") UUID userId, @Param("globalAccess") boolean globalAccess,
            @Param("keyword") String keyword, @Param("active") Boolean active,
            @Param("descending") boolean descending, @Param("limit") int limit, @Param("offset") long offset);
}
