package com.vorticast.config;

import com.vorticast.service.AuthService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class AuthBootstrapRunner implements ApplicationRunner {

    private final AuthService authService;
    private final String adminUsername;
    private final String adminPassword;

    public AuthBootstrapRunner(
        AuthService authService,
        @Value("${vorticast.auth.admin-username:}") String adminUsername,
        @Value("${vorticast.auth.admin-password:}") String adminPassword
    ) {
        this.authService = authService;
        this.adminUsername = adminUsername;
        this.adminPassword = adminPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (adminUsername != null && !adminUsername.isBlank()
            && adminPassword != null && !adminPassword.isBlank()) {
            authService.provisionAccount(adminUsername, adminPassword, "ADMIN", "VortiCast Administrator");
        }
    }
}
