package kr.co.eduinsoft.eduops.common.integration;

import kr.co.eduinsoft.eduops.common.config.EduOpsProperties;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component("bao")
@ConditionalOnProperty(prefix = "eduops.bao", name = "enabled", havingValue = "true")
public class OpenBaoHealthIndicator implements HealthIndicator {

    private final OpenBaoTransitClient transit;
    private final boolean appRoleCredentialsConfigured;

    public OpenBaoHealthIndicator(EduOpsProperties properties, OpenBaoTransitClient transit) {
        this.transit = transit;
        EduOpsProperties.Bao bao = properties.getBao();
        this.appRoleCredentialsConfigured = present(bao.getEncryptionRoleId())
                && present(bao.getEncryptionSecretId())
                && present(bao.getDecryptionRoleId())
                && present(bao.getDecryptionSecretId())
                && present(bao.getAccountKey())
                && present(bao.getHolderKey());
    }

    @Override
    public Health health() {
        return appRoleCredentialsConfigured && transit.isAvailable() ? Health.up().build() : Health.down().build();
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }
}
