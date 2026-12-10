package kr.co.eduinsoft.eduops;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.context.ConfigurableApplicationContext;

@SpringBootApplication
@ConfigurationPropertiesScan
@MapperScan("kr.co.eduinsoft.eduops.**.mapper")
public class EduOpsApplication {

    public static void main(String[] args) {
        ConfigurableApplicationContext context = SpringApplication.run(EduOpsApplication.class, args);
        boolean migrateOnly = Boolean.parseBoolean(context.getEnvironment().getProperty("eduops.cli.migrate-only", "false"));
        boolean bootstrapSuperAdmin = Boolean.parseBoolean(context.getEnvironment().getProperty("eduops.cli.bootstrap-superadmin", "false"));
        if (migrateOnly || bootstrapSuperAdmin) {
            int exitCode = SpringApplication.exit(context, () -> 0);
            System.exit(exitCode);
        }
    }
}
