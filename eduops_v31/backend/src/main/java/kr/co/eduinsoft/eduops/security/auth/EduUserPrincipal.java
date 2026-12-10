package kr.co.eduinsoft.eduops.security.auth;

import kr.co.eduinsoft.eduops.security.domain.EmployeeUser;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

import java.io.Serial;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

public class EduUserPrincipal implements UserDetails {

    @Serial
    private static final long serialVersionUID = 1L;

    private final UUID id;
    private final String loginId;
    private final String displayName;
    private final String passwordHash;
    private final boolean active;
    private final boolean mustChangePassword;
    private final long authVersion;
    private final Set<String> roles;
    private final Set<String> permissions;

    public EduUserPrincipal(EmployeeUser user, Collection<String> roles, Collection<String> permissions) {
        this.id = user.id();
        this.loginId = user.loginId();
        this.displayName = user.displayName();
        this.passwordHash = user.passwordHash();
        this.active = user.active();
        this.mustChangePassword = user.mustChangePassword();
        this.authVersion = user.authVersion();
        this.roles = Set.copyOf(roles);
        this.permissions = Set.copyOf(permissions);
    }

    public UUID getId() { return id; }
    public String getLoginId() { return loginId; }
    public String getDisplayName() { return displayName; }
    public boolean isActive() { return active; }
    public boolean isMustChangePassword() { return mustChangePassword; }
    public long getAuthVersion() { return authVersion; }
    public Set<String> getRoles() { return roles; }
    public Set<String> getPermissions() { return permissions; }

    public boolean hasPermission(String resource, String action) {
        return permissions.contains(resource + ":" + action);
    }

    public boolean hasRole(String roleCode) {
        return roles.contains(roleCode);
    }

    @Override
    public Collection<? extends GrantedAuthority> getAuthorities() {
        Set<GrantedAuthority> authorities = new LinkedHashSet<>();
        for (String role : roles) {
            authorities.add(new SimpleGrantedAuthority("ROLE_" + role));
        }
        for (String perm : permissions) {
            authorities.add(new SimpleGrantedAuthority(perm));
        }
        return authorities;
    }

    @Override
    public String getPassword() {
        return passwordHash;
    }

    @Override
    public String getUsername() {
        return loginId;
    }

    @Override
    public boolean isAccountNonExpired() {
        return true;
    }

    @Override
    public boolean isAccountNonLocked() {
        return true;
    }

    @Override
    public boolean isCredentialsNonExpired() {
        return true;
    }

    @Override
    public boolean isEnabled() {
        return active;
    }
}
