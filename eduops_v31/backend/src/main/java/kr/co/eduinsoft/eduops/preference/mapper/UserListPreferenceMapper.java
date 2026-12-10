package kr.co.eduinsoft.eduops.preference.mapper;

import kr.co.eduinsoft.eduops.preference.domain.UserListPreferenceRecord;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.UUID;

@Mapper
public interface UserListPreferenceMapper {

    UserListPreferenceRecord find(
            @Param("userId") UUID userId,
            @Param("menuKey") String menuKey,
            @Param("historyType") String historyType
    );

    void upsert(
            @Param("userId") UUID userId,
            @Param("menuKey") String menuKey,
            @Param("historyType") String historyType,
            @Param("visibleColumnsJson") String visibleColumnsJson,
            @Param("pageSize") int pageSize
    );
}
