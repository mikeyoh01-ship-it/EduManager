package kr.co.eduinsoft.eduops.security.rbac;

import kr.co.eduinsoft.eduops.common.csv.CsvExportInterceptor;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcSecurityConfig implements WebMvcConfigurer {

    private final PermissionGuardInterceptor permissionGuardInterceptor;

    private final CsvExportInterceptor csvExportInterceptor;

    public WebMvcSecurityConfig(PermissionGuardInterceptor permissionGuardInterceptor, CsvExportInterceptor csvExportInterceptor) {
        this.permissionGuardInterceptor = permissionGuardInterceptor;
        this.csvExportInterceptor = csvExportInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(permissionGuardInterceptor).addPathPatterns("/api/**");
        registry.addInterceptor(csvExportInterceptor).addPathPatterns("/api/*/export", "/api/admin/*/export");
    }
}
