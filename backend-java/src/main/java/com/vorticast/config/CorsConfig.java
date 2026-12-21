package com.vorticast.config;

import java.util.List;
import java.util.Objects;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.lang.NonNull;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class CorsConfig implements WebMvcConfigurer {

    @Value("${vorticast.cors.allowed-origins}")
    private List<String> allowedOrigins;

    @Override
    public void addCorsMappings(@NonNull CorsRegistry registry) {
        List<String> patterns = new java.util.ArrayList<>(Objects.requireNonNull(allowedOrigins));
        patterns.addAll(List.of(
                "http://localhost:*",
                "http://127.0.0.1:*",
                "http://10.*:*",
                "http://172.*:*",
                "http://192.168.*:*"
        ));
        registry.addMapping("/api/**")
                .allowedOriginPatterns(Objects.requireNonNull(patterns.toArray(String[]::new)))
                .allowedMethods("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true);
    }
}
