package com.vorticast.config;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Settings of the chat assistant. Without an API key it answers with the stored facts only. */
@ConfigurationProperties(prefix = "vorticast.chat")
public record ChatProperties(String apiKey, String baseUrl, List<String> models, int readTimeoutMs, int questionsPerMinute) {
}
