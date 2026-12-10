package com.ocr.project.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ApiVersionConfigurer;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Resolves API versions only for {@code /api/**} requests. Without the path
 * predicate the path-segment resolver rejects unversioned infrastructure
 * endpoints such as {@code /} with a 400 before they reach a controller.
 */
@Configuration(proxyBeanMethods = false)
public class ApiVersioningConfig implements WebMvcConfigurer {

    @Override
    public void configureApiVersioning(ApiVersionConfigurer configurer) {
        configurer.usePathSegment(1, path -> path.pathWithinApplication().value().startsWith("/api/"));
    }
}
