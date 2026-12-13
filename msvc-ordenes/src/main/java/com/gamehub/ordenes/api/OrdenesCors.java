package com.gamehub.ordenes.api;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration(proxyBeanMethods = false)
public class OrdenesCors implements WebMvcConfigurer {

    private final String[] origenes;

    public OrdenesCors(@Value("${ORDENES_CORS_ORIGINS:http://localhost:5173,http://127.0.0.1:5173}") String[] origenes) {
        this.origenes = origenes;
    }

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/v1/**").allowedOrigins(origenes).allowedMethods("GET", "POST", "PUT");
    }
}
