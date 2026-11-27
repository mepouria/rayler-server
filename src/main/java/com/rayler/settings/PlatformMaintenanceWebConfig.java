package com.rayler.settings;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class PlatformMaintenanceWebConfig implements WebMvcConfigurer {
    private final PlatformMaintenanceInterceptor maintenance;
    public PlatformMaintenanceWebConfig(PlatformMaintenanceInterceptor maintenance) { this.maintenance = maintenance; }
    @Override public void addInterceptors(InterceptorRegistry registry) { registry.addInterceptor(maintenance).addPathPatterns("/v1/**"); }
}
