package com.vorticast.config;

import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration
public class MlClientConfig {

    @Bean
    public RestClient mlRestClient(RestClient.Builder builder, MlServiceProperties properties) {
        ClientHttpRequestFactorySettings settings = ClientHttpRequestFactorySettings.defaults()
            .withConnectTimeout(Duration.ofMillis(properties.connectTimeoutMs()))
            .withReadTimeout(Duration.ofMillis(properties.readTimeoutMs()));

        return builder
            .baseUrl(Objects.requireNonNull(properties.baseUrl()))
            .requestFactory(Objects.requireNonNull(ClientHttpRequestFactoryBuilder.detect().build(settings)))
            .build();
    }
}

