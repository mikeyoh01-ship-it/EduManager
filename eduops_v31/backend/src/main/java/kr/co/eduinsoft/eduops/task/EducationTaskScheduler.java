package kr.co.eduinsoft.eduops.task;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@Profile("!test")
@ConditionalOnProperty(prefix = "eduops.tasks.education", name = "enabled", matchIfMissing = true)
public class EducationTaskScheduler {
    private final EducationTaskService service;
    private final Environment environment;

    public EducationTaskScheduler(EducationTaskService service, Environment environment) {
        this.service = service;
        this.environment = environment;
    }

    @Scheduled(cron = "${eduops.tasks.education.cron:0 10 8 * * *}", zone = "Asia/Seoul")
    public void synchronizeTasks() {
        if (environment.getProperty("eduops.cli.migrate-only", boolean.class, false)
                || environment.getProperty("eduops.cli.bootstrap-superadmin", boolean.class, false)) {
            return;
        }
        service.synchronize();
    }
}
