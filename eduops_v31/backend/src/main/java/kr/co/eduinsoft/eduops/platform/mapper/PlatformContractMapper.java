package kr.co.eduinsoft.eduops.platform.mapper;

import kr.co.eduinsoft.eduops.platform.PlatformContractSummary;
import kr.co.eduinsoft.eduops.platform.PlatformRevenueSummary;
import kr.co.eduinsoft.eduops.platform.PlatformContractWrite.*;
import kr.co.eduinsoft.eduops.security.auth.EduUserPrincipal;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Mapper
public interface PlatformContractMapper {
    Detail findDetail(@Param("filter") Filter filter, @Param("id") UUID id, @Param("finance") boolean finance);
    List<Option> organizations(@Param("filter") Filter filter);
    List<Option> products();
    Boolean lockActiveProduct(@Param("id") UUID id);
    List<Integer> years();
    List<Option> owners(@Param("filter") Filter filter, @Param("organizationId") UUID organizationId);
    Creation findCreation(@Param("filter") Filter filter, @Param("key") UUID key);
    int insert(@Param("filter") Filter filter, @Param("id") UUID id, @Param("key") UUID key,
            @Param("fingerprint") String fingerprint, @Param("fields") Fields fields);
    int update(@Param("filter") Filter filter, @Param("id") UUID id, @Param("version") long version,
            @Param("fields") Fields fields);

    long count(@Param("filter") Filter filter);
    PlatformRevenueSummary summarizeRevenue(@Param("filter") Filter filter, @Param("season") String season);

    List<PlatformContractSummary> findPage(@Param("filter") Filter filter,
            @Param("readFinance") boolean readFinance, @Param("readRenewals") boolean readRenewals,
            @Param("businessDate") LocalDate businessDate, @Param("limit") int limit, @Param("offset") long offset);

    record Filter(UUID userId, boolean globalAccess, Integer year, String keyword, UUID organizationId) {
        public static Filter forActor(EduUserPrincipal actor, Integer year, String keyword, UUID organizationId) {
            return new Filter(actor.getId(), actor.hasRole("SUPER_ADMIN") || actor.hasRole("ADMIN"), year, keyword, organizationId);
        }
    }
}
