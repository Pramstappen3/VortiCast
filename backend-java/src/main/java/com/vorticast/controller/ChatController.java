package com.vorticast.controller;

import com.vorticast.config.ChatProperties;
import com.vorticast.dto.request.ChatRequest;
import com.vorticast.service.ChatService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public chat endpoint. Questions are limited per visitor, because the language model's free plan is small. */
@RestController
@RequestMapping("/api/v1/chat")
public class ChatController {

    static final int MAX_QUESTION_LENGTH = 500;
    private static final long WINDOW_MS = 60_000;

    private final ChatService chatService;
    private final int questionsPerMinute;
    private final Map<String, Deque<Long>> recent = new ConcurrentHashMap<>();

    public ChatController(ChatService chatService, ChatProperties properties) {
        this.chatService = chatService;
        this.questionsPerMinute = properties.questionsPerMinute();
    }

    @PostMapping
    public ResponseEntity<?> ask(@RequestBody ChatRequest request, HttpServletRequest http) {
        if (request.question() == null || request.question().isBlank() || request.question().length() > MAX_QUESTION_LENGTH) {
            return error(HttpStatus.BAD_REQUEST, "INVALID_QUESTION", "Ask a question of up to " + MAX_QUESTION_LENGTH + " characters.");
        }
        if (!allowed(http.getRemoteAddr())) {
            return error(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_QUESTIONS", "That's a lot of questions at once. Try again in a minute.");
        }
        return ResponseEntity.ok(chatService.answer(request));
    }

    private boolean allowed(String visitor) {
        long now = System.currentTimeMillis();
        recent.values().removeIf(times -> {
            synchronized (times) {
                return times.isEmpty() || now - times.peekLast() > WINDOW_MS;
            }
        });
        Deque<Long> times = recent.computeIfAbsent(visitor, v -> new ArrayDeque<>());
        synchronized (times) {
            while (!times.isEmpty() && now - times.peekFirst() > WINDOW_MS) {
                times.pollFirst();
            }
            if (times.size() >= questionsPerMinute) {
                return false;
            }
            times.addLast(now);
            return true;
        }
    }

    private static ResponseEntity<Map<String, Object>> error(HttpStatus status, String code, String message) {
        return ResponseEntity.status(status).body(Map.of("error", code, "message", message));
    }
}
