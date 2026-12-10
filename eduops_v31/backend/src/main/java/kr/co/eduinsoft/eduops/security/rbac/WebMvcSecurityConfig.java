package kr.co.eduinsoft.eduops.security.rbac;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class WebMvcSecurityConfig implements WebMvcConfigurer {

    private final PermissionGuardInterceptor permissionGuardInterceptor;

    public WebMvcSecurityConfig(PermissionGuardInterceptor permissionGuardInterceptor) {
        this.permissionGuardInterceptor = permissionGuardInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(permissionGuardInterceptor).addPathPatterns("/api/**");
    }
}
