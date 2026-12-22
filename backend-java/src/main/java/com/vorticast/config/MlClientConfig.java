package com.vorticast.config;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Objects;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.boot.http.client.JdkClientHttpRequestFactoryBuilder;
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

        // The JDK client offers an HTTP/2 upgrade by default, and Uvicorn then drops the request body.
        JdkClientHttpRequestFactoryBuilder requestFactory = ClientHttpRequestFactoryBuilder.jdk()
            .withHttpClientCustomizer(client -> client.version(HttpClient.Version.HTTP_1_1));

        return builder
            .baseUrl(Objects.requireNonNull(properties.baseUrl()))
            .requestFactory(Objects.requireNonNull(requestFactory.build(settings)))
            .build();
    }
}

