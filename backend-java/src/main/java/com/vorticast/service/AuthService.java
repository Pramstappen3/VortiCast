package com.vorticast.service;

import com.vorticast.entity.AuthSession;
import com.vorticast.entity.UserAccount;
import com.vorticast.repository.AuthSessionRepository;
import com.vorticast.repository.UserAccountRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private static final Duration SESSION_TTL = Duration.ofHours(24);

    private final UserAccountRepository userRepository;
    private final AuthSessionRepository sessionRepository;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();
    private final SecureRandom secureRandom = new SecureRandom();

    public AuthService(UserAccountRepository userRepository, AuthSessionRepository sessionRepository) {
        this.userRepository = userRepository;
        this.sessionRepository = sessionRepository;
    }

    @Transactional
    public UserAccount registerUser(String username, String rawPassword, String displayName) {
        String cleanUsername = username != null ? username.trim().toLowerCase() : "";
        if (cleanUsername.length() < 3 || cleanUsername.length() > 64) {
            throw new IllegalArgumentException("Username must be between 3 and 64 characters.");
        }
        if (rawPassword == null || rawPassword.length() < 8) {
            throw new IllegalArgumentException("Password must be at least 8 characters.");
        }
        if (userRepository.existsByUsername(cleanUsername)) {
            throw new IllegalArgumentException("Username '" + cleanUsername + "' is already taken.");
        }
        UserAccount user = new UserAccount();
        user.setUsername(cleanUsername);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        // Public registration always assigns USER role; never trust client-supplied roles.
        user.setRole("USER");
        user.setDisplayName(displayName != null && !displayName.isBlank() ? displayName.trim() : cleanUsername);
        user.setActive(true);
        return userRepository.save(user);
    }

    @Transactional
    public UserAccount provisionAccount(String username, String rawPassword, String role, String displayName) {
        String cleanUsername = username.trim().toLowerCase();
        Optional<UserAccount> existing = userRepository.findByUsername(cleanUsername);
        if (existing.isPresent()) {
            return existing.get();
        }
        UserAccount user = new UserAccount();
        user.setUsername(cleanUsername);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setRole("ADMIN".equalsIgnoreCase(role) ? "ADMIN" : "USER");
        user.setDisplayName(displayName != null ? displayName : cleanUsername);
        user.setActive(true);
        return userRepository.save(user);
    }

    @Transactional
    public LoginResult login(String username, String rawPassword) {
        String cleanUsername = username != null ? username.trim().toLowerCase() : "";
        UserAccount user = userRepository.findByUsername(cleanUsername)
            .orElseThrow(() -> new InvalidCredentialsException("Invalid username or password."));
        if (!user.isActive() || rawPassword == null || !passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            throw new InvalidCredentialsException("Invalid username or password.");
        }

        byte[] tokenBytes = new byte[32];
        secureRandom.nextBytes(tokenBytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(tokenBytes);

        AuthSession session = new AuthSession();
        session.setTokenHash(sha256Hex(rawToken));
        session.setUser(user);
        session.setExpiresAtUtc(Instant.now().plus(SESSION_TTL));
        session.setRevoked(false);
        sessionRepository.save(session);

        return new LoginResult(rawToken, user, session.getExpiresAtUtc());
    }

    @Transactional(readOnly = true)
    public Optional<UserAccount> resolveSession(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return Optional.empty();
        }
        return sessionRepository.findByTokenHash(sha256Hex(rawToken.trim()))
            .filter(s -> !s.isRevoked())
            .filter(s -> s.getExpiresAtUtc().isAfter(Instant.now()))
            .map(s -> s.getUser())
            .filter(u -> u != null && u.isActive());
    }

    @Transactional
    public void logout(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            return;
        }
        sessionRepository.findByTokenHash(sha256Hex(rawToken.trim())).ifPresent(session -> {
            session.setRevoked(true);
            sessionRepository.save(session);
        });
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public record LoginResult(String token, UserAccount user, Instant expiresAtUtc) {}

    public static class InvalidCredentialsException extends RuntimeException {
        public InvalidCredentialsException(String message) {
            super(message);
        }
    }
}
