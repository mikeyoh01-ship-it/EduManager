package kr.co.eduinsoft.eduops.platform.mapper;

import kr.co.eduinsoft.eduops.platform.PlatformProduct;
import org.apache.ibatis.annotations.Param;
import java.util.List;
import java.util.UUID;

public interface PlatformProductMapper {
    long count(@Param("keyword") String keyword);
    List<PlatformProduct> list(@Param("keyword") String keyword, @Param("limit") int limit, @Param("offset") long offset);
    PlatformProduct.Creation findCreation(@Param("actor") UUID actor, @Param("key") UUID key);
    int insert(@Param("id") UUID id, @Param("name") String name, @Param("actor") UUID actor, @Param("key") UUID key);
    int update(@Param("id") UUID id, @Param("name") String name, @Param("active") boolean active,
            @Param("version") long version, @Param("actor") UUID actor);
    boolean exists(@Param("id") UUID id);
}
