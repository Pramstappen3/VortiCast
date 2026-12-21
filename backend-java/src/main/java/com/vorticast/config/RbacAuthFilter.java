package com.vorticast.config;

import com.vorticast.entity.UserAccount;
import com.vorticast.service.AuthService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class RbacAuthFilter extends OncePerRequestFilter {

    public static final String AUTH_USER_ATTR = "vorticast.auth.user";
    public static final String AUTH_TOKEN_ATTR = "vorticast.auth.token";

    private final AuthService authService;

    public RbacAuthFilter(AuthService authService) {
        this.authService = authService;
    }

    @Override
    protected void doFilterInternal(
        @NonNull HttpServletRequest request,
        @NonNull HttpServletResponse response,
        @NonNull FilterChain filterChain
    ) throws ServletException, IOException {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }

        String rawToken = extractToken(request);
        Optional<UserAccount> userOpt = authService.resolveSession(rawToken);
        userOpt.ifPresent(user -> {
            request.setAttribute(AUTH_USER_ATTR, user);
            request.setAttribute(AUTH_TOKEN_ATTR, rawToken);
        });

        String uri = request.getRequestURI();
        if (uri != null && uri.startsWith("/api/v1/admin")) {
            if (userOpt.isEmpty()) {
                writeJsonError(response, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Authentication required.");
                return;
            }
            if (!"ADMIN".equalsIgnoreCase(userOpt.get().getRole())) {
                writeJsonError(response, HttpStatus.FORBIDDEN, "FORBIDDEN", "Administrator privileges required.");
                return;
            }
        } else if (uri != null && ("/api/v1/auth/me".equals(uri) || "/api/v1/auth/logout".equals(uri))) {
            if (userOpt.isEmpty()) {
                writeJsonError(response, HttpStatus.UNAUTHORIZED, "UNAUTHORIZED", "Valid session required.");
                return;
            }
        }

        filterChain.doFilter(request, response);
    }

    private static String extractToken(HttpServletRequest request) {
        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")) {
            return authHeader.substring(7).trim();
        }
        String custom = request.getHeader("X-Auth-Token");
        return custom != null ? custom.trim() : null;
    }

    private static void writeJsonError(
        HttpServletResponse response,
        HttpStatus status,
        String error,
        String message
    ) throws IOException {
        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(
            "{\"error\":\"" + error + "\",\"message\":\"" + message.replace("\"", "\\\"") + "\"}"
        );
    }
}
