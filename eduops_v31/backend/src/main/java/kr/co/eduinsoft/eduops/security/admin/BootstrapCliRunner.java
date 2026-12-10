package kr.co.eduinsoft.eduops.security.admin;

import kr.co.eduinsoft.eduops.audit.service.AuditService;
import kr.co.eduinsoft.eduops.common.config.EduOpsProperties;
import kr.co.eduinsoft.eduops.security.auth.PasswordPolicyValidator;
import kr.co.eduinsoft.eduops.security.mapper.SecurityUserMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;
import java.util.UUID;

@Component
public class BootstrapCliRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(BootstrapCliRunner.class);

    private final EduOpsProperties properties;
    private final SecurityUserMapper userMapper;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;

    public BootstrapCliRunner(
            EduOpsProperties properties,
            SecurityUserMapper userMapper,
            PasswordEncoder passwordEncoder,
            AuditService auditService
    ) {
        this.properties = properties;
        this.userMapper = userMapper;
        this.passwordEncoder = passwordEncoder;
        this.auditService = auditService;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (!properties.getCli().isBootstrapSuperadmin()) {
            return;
        }
        long existingCount = userMapper.countActiveUsersWithRole("SUPER_ADMIN");
        if (existingCount > 0) {
            log.info("Active SUPER_ADMIN already exists; skipping initial bootstrap.");
            return;
        }
        String loginId = firstNonBlank(properties.getCli().getLoginId(), System.getenv("EDUOPS_BOOTSTRAP_LOGIN_ID"));
        String displayName = firstNonBlank(properties.getCli().getDisplayName(), System.getenv("EDUOPS_BOOTSTRAP_DISPLAY_NAME"));
        String password = firstNonBlank(properties.getCli().getPassword(), System.getenv("EDUOPS_BOOTSTRAP_PASSWORD"));

        if (loginId.isBlank() || displayName.isBlank() || password.isBlank()) {
            throw new IllegalStateException("Bootstrap requires login-id, display-name, and password.");
        }
        PasswordPolicyValidator.validate(password, properties.getSecurity().getPasswordMinLength(), "password");

        if (userMapper.findByLoginId(loginId) != null) {
            throw new IllegalStateException("Login ID already exists: " + loginId);
        }

        UUID userId = UUID.randomUUID();
        userMapper.insertUser(userId, loginId, displayName, passwordEncoder.encode(password), true, true);
        userMapper.insertUserRole(userId, "SUPER_ADMIN");
        auditService.record(null, "SYSTEM_BOOTSTRAP", "BOOTSTRAP_SUPER_ADMIN", "USER", userId.toString(), "SUCCESS", Map.of("loginId", loginId));
        log.info("Initial SUPER_ADMIN account created for loginId={}", loginId);
    }

    private static String firstNonBlank(String a, String b) {
        if (a != null && !a.isBlank()) {
            return a.trim();
        }
        if (b != null && !b.isBlank()) {
            return b.trim();
        }
        return "";
    }
}
