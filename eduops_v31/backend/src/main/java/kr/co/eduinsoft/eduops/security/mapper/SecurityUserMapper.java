package kr.co.eduinsoft.eduops.security.mapper;

import kr.co.eduinsoft.eduops.security.domain.EmployeeUser;
import kr.co.eduinsoft.eduops.security.domain.RoleDto;
import kr.co.eduinsoft.eduops.security.domain.RolePermissionEntry;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Mapper
public interface SecurityUserMapper {

    EmployeeUser findByLoginId(@Param("loginId") String loginId);

    EmployeeUser findById(@Param("id") UUID id);

    List<String> findRoleCodesByUserId(@Param("userId") UUID userId);

    List<String> findPermissionsByUserId(@Param("userId") UUID userId);

    void recordFailedLogin(
            @Param("id") UUID id,
            @Param("maxAttempts") int maxAttempts,
            @Param("lockedUntil") OffsetDateTime lockedUntil
    );

    void recordLoginSuccess(@Param("id") UUID id);

    void updatePassword(
            @Param("id") UUID id,
            @Param("passwordHash") String passwordHash,
            @Param("mustChangePassword") boolean mustChangePassword
    );

    void insertUser(
            @Param("id") UUID id,
            @Param("loginId") String loginId,
            @Param("displayName") String displayName,
            @Param("passwordHash") String passwordHash,
            @Param("active") boolean active,
            @Param("mustChangePassword") boolean mustChangePassword
    );

    int updateUser(
            @Param("id") UUID id,
            @Param("displayName") String displayName,
            @Param("active") boolean active,
            @Param("incrementAuthVersion") boolean incrementAuthVersion
    );

    void deleteUserRoles(@Param("userId") UUID userId);

    void insertUserRole(@Param("userId") UUID userId, @Param("roleCode") String roleCode);

    long countActiveUsersWithRole(@Param("roleCode") String roleCode);

    List<EmployeeUser> findUsersPage(
            @Param("keyword") String keyword,
            @Param("active") Boolean active,
            @Param("roleCode") String roleCode,
            @Param("orderBy") String orderBy,
            @Param("offset") int offset,
            @Param("limit") int limit
    );

    long countUsers(
            @Param("keyword") String keyword,
            @Param("active") Boolean active,
            @Param("roleCode") String roleCode
    );

    List<RoleDto> findAllRoles();

    RoleDto findRoleByCode(@Param("code") String code);

    List<RolePermissionEntry> findAllRolePermissions();

    void deleteRolePermissions(@Param("roleCode") String roleCode);

    void insertRolePermission(
            @Param("roleCode") String roleCode,
            @Param("resource") String resource,
            @Param("action") String action
    );

    void incrementAuthVersionForRole(@Param("roleCode") String roleCode);
}
