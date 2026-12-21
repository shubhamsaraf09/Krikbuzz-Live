package com.krikbuzz.config;

import com.krikbuzz.auth.AuthService;
import com.krikbuzz.user.Role;
import com.krikbuzz.user.User;
import com.krikbuzz.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Seeds the admin account from ADMIN_EMAIL and ADMIN_PASSWORD on startup.
 * Nothing happens when either value is missing. The password is never logged.
 */
@Component
public class AdminSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminSeeder.class);

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final String adminEmail;
    private final String adminPassword;

    public AdminSeeder(
            UserRepository users,
            PasswordEncoder passwordEncoder,
            @Value("${admin.email:}") String adminEmail,
            @Value("${admin.password:}") String adminPassword) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (adminEmail == null || adminEmail.isBlank()
                || adminPassword == null || adminPassword.isBlank()) {
            log.warn("Admin seeding skipped: ADMIN_EMAIL and ADMIN_PASSWORD must both be set");
            return;
        }
        if (adminPassword.length() < 8) {
            log.warn("Admin seeding skipped: ADMIN_PASSWORD must be at least 8 characters");
            return;
        }
        String email = AuthService.normalizeEmail(adminEmail);
        User existing = users.findByEmail(email).orElse(null);
        if (existing == null) {
            users.save(new User(email, passwordEncoder.encode(adminPassword), "Admin", Role.ADMIN));
            log.info("Seeded admin account for {}", email);
            return;
        }
        boolean changed = false;
        if (existing.getRole() != Role.ADMIN) {
            existing.setRole(Role.ADMIN);
            changed = true;
        }
        if (!passwordEncoder.matches(adminPassword, existing.getPasswordHash())) {
            existing.setPasswordHash(passwordEncoder.encode(adminPassword));
            changed = true;
        }
        if (changed) {
            users.save(existing);
            log.info("Updated admin account for {}", email);
        }
    }
}
