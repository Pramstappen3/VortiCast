package com.vorticast.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "vorticast.ml-service")
public record MlServiceProperties(
        String baseUrl,
        int connectTimeoutMs,
        int readTimeoutMs) {
}
