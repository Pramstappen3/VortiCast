package com.vorticast.client;

import com.fasterxml.jackson.databind.JsonNode;
import com.vorticast.config.ChatProperties;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/** Calls Groq's OpenAI-compatible chat endpoint. The next model is tried when one is over its limit. */
@Component
public class GroqChatClient implements ChatModelClient {

    private static final Logger log = LoggerFactory.getLogger(GroqChatClient.class);

    private final RestClient restClient;
    private final ChatProperties properties;

    public GroqChatClient(RestClient.Builder builder, ChatProperties properties) {
        this.properties = properties;
        this.restClient = builder
            .baseUrl(properties.baseUrl())
            .requestFactory(ClientHttpRequestFactoryBuilder.jdk().build(ClientHttpRequestFactorySettings.defaults()
                .withConnectTimeout(Duration.ofSeconds(4))
                .withReadTimeout(Duration.ofMillis(properties.readTimeoutMs()))))
            .build();
    }

    @Override
    public Optional<String> answer(List<Message> messages) {
        if (properties.apiKey() == null || properties.apiKey().isBlank()) {
            return Optional.empty();
        }
        for (String model : properties.models()) {
            try {
                JsonNode body = restClient.post()
                    .uri("/chat/completions")
                    .header("Authorization", "Bearer " + properties.apiKey().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                        "model", model,
                        "messages", messages,
                        "temperature", 0.2,
                        "reasoning_effort", "low",
                        "max_completion_tokens", 900))
                    .retrieve()
                    .body(JsonNode.class);
                String text = body == null ? "" : body.path("choices").path(0).path("message").path("content").asText("").trim();
                if (!text.isEmpty()) {
                    return Optional.of(text);
                }
                log.warn("Chat model {} returned an empty answer", model);
            } catch (RestClientResponseException ex) {
                // The status only: the response can repeat parts of the request
                log.warn("Chat model {} answered with HTTP {}", model, ex.getStatusCode().value());
            } catch (RestClientException ex) {
                log.warn("Chat service could not be reached: {}", ex.getClass().getSimpleName());
                return Optional.empty();
            }
        }
        return Optional.empty();
    }
}
