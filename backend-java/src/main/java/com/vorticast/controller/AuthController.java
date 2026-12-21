package com.vorticast.controller;

import com.vorticast.config.RbacAuthFilter;
import com.vorticast.entity.UserAccount;
import com.vorticast.service.AuthService;
import com.vorticast.service.AuthService.InvalidCredentialsException;
import com.vorticast.service.AuthService.LoginResult;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/login")
    public ResponseEntity<Object> login(@RequestBody Map<String, String> body) {
        try {
            LoginResult res = authService.login(body.get("username"), body.get("password"));
            if (!"ADMIN".equalsIgnoreCase(res.user().getRole())) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "ADMIN_ONLY", "message", "Administrator access required."));
            }
            return ResponseEntity.ok(Map.of(
                "token", res.token(),
                "expires_at_utc", res.expiresAtUtc().toString(),
                "user", toUserMap(res.user())
            ));
        } catch (InvalidCredentialsException ex) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(Map.of("error", "INVALID_CREDENTIALS", "message", ex.getMessage()));
        }
    }

    @GetMapping("/me")
    public ResponseEntity<Object> me(HttpServletRequest request) {
        UserAccount user = (UserAccount) request.getAttribute(RbacAuthFilter.AUTH_USER_ATTR);
        return ResponseEntity.ok(toUserMap(user));
    }

    @PostMapping("/logout")
    public ResponseEntity<Object> logout(HttpServletRequest request) {
        String token = (String) request.getAttribute(RbacAuthFilter.AUTH_TOKEN_ATTR);
        authService.logout(token);
        return ResponseEntity.ok(Map.of("status", "logged_out"));
    }

    private static Map<String, Object> toUserMap(UserAccount u) {
        return Map.of(
            "id", u.getId(),
            "username", u.getUsername(),
            "role", u.getRole(),
            "display_name", u.getDisplayName() != null ? u.getDisplayName() : u.getUsername()
        );
    }
}
