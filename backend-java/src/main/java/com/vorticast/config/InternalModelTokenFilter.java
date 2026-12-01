package com.vorticast.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Enforces X-Internal-Token authentication on /api/v1/internal/models/** routes
 * before Spring MVC deserializes or validates request bodies.
 */
@Component
public class InternalModelTokenFilter extends OncePerRequestFilter {

    private static final String INTERNAL_MODELS_PREFIX = "/api/v1/internal/models";

    private final String internalImportToken;

    public InternalModelTokenFilter(
            @Value("${vorticast.internal-import-token:}") String internalImportToken) {
        this.internalImportToken = internalImportToken;
    }

    @Override
    protected boolean shouldNotFilter(@NonNull HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri == null || !uri.startsWith(INTERNAL_MODELS_PREFIX);
    }

    @Override
    protected void doFilterInternal(
            @NonNull HttpServletRequest request,
            @NonNull HttpServletResponse response,
            @NonNull FilterChain filterChain) throws ServletException, IOException {
        if (internalImportToken == null || internalImportToken.isBlank()) {
            writeJsonError(
                    response,
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "REGISTRY_DISABLED",
                    "Model training registry is disabled until VORTICAST_INTERNAL_IMPORT_TOKEN is configured.");
            return;
        }

        String token = request.getHeader("X-Internal-Token");
        if (token == null || token.isBlank()) {
            writeJsonError(
                    response,
                    HttpStatus.UNAUTHORIZED,
                    "UNAUTHORIZED",
                    "Missing X-Internal-Token header.");
            return;
        }

        boolean valid = MessageDigest.isEqual(
                token.getBytes(StandardCharsets.UTF_8),
                internalImportToken.getBytes(StandardCharsets.UTF_8));
        if (!valid) {
            writeJsonError(
                    response,
                    HttpStatus.FORBIDDEN,
                    "FORBIDDEN",
                    "Invalid X-Internal-Token header.");
            return;
        }

        filterChain.doFilter(request, response);
    }

    private static void writeJsonError(
            HttpServletResponse response,
            HttpStatus status,
            String error,
            String message) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(
                "{\"error\":\"" + error + "\",\"message\":\"" + message.replace("\"", "\\\"") + "\"}");
    }
}
