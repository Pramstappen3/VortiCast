package com.vorticast.controller;

import com.vorticast.config.RbacAuthFilter;
import com.vorticast.entity.AuthSession;
import com.vorticast.entity.UserAccount;
import com.vorticast.exception.ResourceNotFoundException;
import com.vorticast.repository.AuthSessionRepository;
import com.vorticast.repository.UserAccountRepository;
import com.vorticast.service.AdminAuditService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/users")
public class AdminUserController {

    private final UserAccountRepository userRepository;
    private final AuthSessionRepository sessionRepository;
    private final AdminAuditService auditService;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public AdminUserController(
            UserAccountRepository userRepository,
            AuthSessionRepository sessionRepository,
            AdminAuditService auditService) {
        this.userRepository = userRepository;
        this.sessionRepository = sessionRepository;
        this.auditService = auditService;
    }

    @GetMapping
    public Map<String, Object> listUsers(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String role,
            @RequestParam(required = false) Boolean active) {
        String cleanSearch = (search != null && !search.isBlank()) ? search.trim().toLowerCase(Locale.ROOT) : null;
        String cleanRole = (role != null && !role.isBlank()) ? role.trim().toUpperCase(Locale.ROOT) : null;

        List<Map<String, Object>> items = userRepository.findAll().stream()
                .filter(u -> cleanRole == null || cleanRole.equalsIgnoreCase(u.getRole()))
                .filter(u -> active == null || u.isActive() == active)
                .filter(u -> cleanSearch == null
                        || u.getUsername().toLowerCase(Locale.ROOT).contains(cleanSearch)
                        || (u.getDisplayName() != null
                                && u.getDisplayName().toLowerCase(Locale.ROOT).contains(cleanSearch)))
                .map(AdminUserController::toDto)
                .toList();

        return Map.of("total", items.size(), "items", items);
    }

    @PostMapping
    @Transactional
    public ResponseEntity<Map<String, Object>> createUser(
            @RequestBody Map<String, Object> body,
            HttpServletRequest request) {
        String username = body.get("username") instanceof String s ? s.trim() : "";
        String password = body.get("password") instanceof String s ? s : "";
        String displayName = body.get("display_name") instanceof String s && !s.isBlank() ? s.trim() : username;

        if (username.isBlank() || password.length() < 8) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "INVALID_USER_INPUT",
                    "message", "Username is required and password must be at least 8 characters."));
        }
        if (userRepository.findByUsername(username).isPresent()) {
            return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of(
                    "error", "USERNAME_EXISTS",
                    "message", "Username already exists."));
        }

        UserAccount user = new UserAccount();
        user.setUsername(username);
        user.setDisplayName(displayName);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setRole("USER");
        user.setActive(true);
        UserAccount saved = userRepository.save(user);

        UserAccount actor = (UserAccount) request.getAttribute(RbacAuthFilter.AUTH_USER_ATTR);
        auditService.record(actor, "CREATE_USER", "USER_ACCOUNT", String.valueOf(saved.getId()),
                Map.of("username", saved.getUsername(), "role", saved.getRole()));

        return ResponseEntity.status(HttpStatus.CREATED).body(toDto(saved));
    }

    @PatchMapping("/{userId}/status")
    @Transactional
    public ResponseEntity<Map<String, Object>> updateStatus(
            @PathVariable Integer userId,
            @RequestBody Map<String, Object> body,
            HttpServletRequest request) {
        UserAccount target = userRepository.findById(Objects.requireNonNull(userId))
                .orElseThrow(() -> new ResourceNotFoundException("UserAccount", userId));
        UserAccount actor = (UserAccount) request.getAttribute(RbacAuthFilter.AUTH_USER_ATTR);

        if (!(body.get("active") instanceof Boolean active)) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "INVALID_STATUS",
                    "message", "Boolean 'active' field is required."));
        }
        if (!active && actor != null && Objects.equals(target.getId(), actor.getId())) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "CANNOT_DEACTIVATE_SELF",
                    "message", "Administrators cannot deactivate their own account."));
        }
        if ("ADMIN".equalsIgnoreCase(target.getRole()) && !active) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "CANNOT_DEACTIVATE_ADMIN",
                    "message", "Administrator accounts cannot be deactivated here."));
        }

        target.setActive(active);
        UserAccount saved = userRepository.save(target);

        if (!active) {
            revokeUserSessions(saved.getId());
        }

        auditService.record(actor, active ? "ACTIVATE_USER" : "DEACTIVATE_USER",
                "USER_ACCOUNT", String.valueOf(saved.getId()),
                Map.of("username", saved.getUsername(), "active", active));

        return ResponseEntity.ok(toDto(saved));
    }

    @PostMapping("/{userId}/reset-password")
    @Transactional
    public ResponseEntity<Map<String, Object>> resetPassword(
            @PathVariable Integer userId,
            @RequestBody Map<String, Object> body,
            HttpServletRequest request) {
        UserAccount target = userRepository.findById(Objects.requireNonNull(userId))
                .orElseThrow(() -> new ResourceNotFoundException("UserAccount", userId));
        String newPassword = body.get("password") instanceof String s ? s : "";
        if (newPassword.length() < 8) {
            return ResponseEntity.badRequest().body(Map.of(
                    "error", "INVALID_PASSWORD",
                    "message", "Password must be at least 8 characters."));
        }

        target.setPasswordHash(passwordEncoder.encode(newPassword));
        userRepository.save(target);
        revokeUserSessions(target.getId());

        UserAccount actor = (UserAccount) request.getAttribute(RbacAuthFilter.AUTH_USER_ATTR);
        auditService.record(actor, "RESET_USER_PASSWORD", "USER_ACCOUNT", String.valueOf(target.getId()),
                Map.of("username", target.getUsername()));

        return ResponseEntity.ok(Map.of("status", "password_reset", "user_id", target.getId()));
    }

    private void revokeUserSessions(Integer userId) {
        List<AuthSession> sessions = sessionRepository.findByUserIdAndRevokedFalse(userId);
        for (AuthSession s : sessions) {
            s.setRevoked(true);
        }
        sessionRepository.saveAll(Objects.requireNonNull(sessions));
    }

    private static Map<String, Object> toDto(UserAccount u) {
        return Map.of(
            "id", u.getId(),
            "username", u.getUsername(),
            "display_name", u.getDisplayName() != null ? u.getDisplayName() : u.getUsername(),
            "role", u.getRole(),
            "active", u.isActive()
        );
    }
}
                