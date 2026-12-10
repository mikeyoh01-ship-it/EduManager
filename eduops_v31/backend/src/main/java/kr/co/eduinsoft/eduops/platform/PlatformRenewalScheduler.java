package kr.co.eduinsoft.eduops.platform;

import kr.co.eduinsoft.eduops.common.util.KoreanBusinessDate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@Profile("!test")
@ConditionalOnProperty(prefix = "eduops.platform.renewal", name = "enabled", matchIfMissing = true)
public class PlatformRenewalScheduler {
    private final PlatformRenewalService service;
    private final Environment environment;

    public PlatformRenewalScheduler(PlatformRenewalService service, Environment environment) {
        this.service = service;
        this.environment = environment;
    }

    @Scheduled(cron = "${eduops.platform.renewal.cron:0 0 8 * * *}", zone = "Asia/Seoul")
    public void generateDueNotices() {
        if (environment.getProperty("eduops.cli.migrate-only", boolean.class, false)
                || environment.getProperty("eduops.cli.bootstrap-superadmin", boolean.class, false)) {
            return;
        }
        service.generate(KoreanBusinessDate.today());
    }
}
