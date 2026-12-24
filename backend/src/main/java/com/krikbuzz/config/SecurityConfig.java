package com.krikbuzz.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.krikbuzz.auth.JwtAuthFilter;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Route rules (same origin, no CORS):
 * public  - GET /api/health, /api/auth/**, GET /api/matches,
 *           GET /api/matches/*\/balls, GET /api/matches/*\/scoreboard,
 *           GET /api/matches/*\/leaderboard, GET /api/matches/*\/chat, /ws,
 *           POST /api/matches/*\/ask (optional token; rate limit per user or IP),
 *           GET non-/api and non-/ws paths (static files and SPA fallback)
 * token   - POST /api/matches/*\/predictions, .../chat
 * admin   - POST /api/matches/*\/simulate
 * Missing or invalid token gives 401. A fan on an admin route gives 403.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http, JwtAuthFilter jwtAuthFilter, ObjectMapper objectMapper) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session ->
                        session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        // Public endpoints
                        .requestMatchers("/api/health").permitAll()
                        .requestMatchers("/api/auth/**").permitAll()
                        .requestMatchers(HttpMethod.GET,
                                "/api/matches",
                                "/api/matches/*/balls",
                                "/api/matches/*/scoreboard",
                                "/api/matches/*/leaderboard",
                                "/api/matches/*/chat",
                                "/api/matches/*/predictions/open").permitAll()
                        .requestMatchers(HttpMethod.GET,
                                "/api/matches/*/predictions/mine").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/matches/*/ask").permitAll()
                        .requestMatchers("/ws", "/ws/**").permitAll()
                        // Static frontend files and SPA routes (never /api or /ws)
                        .requestMatchers(request -> "GET".equalsIgnoreCase(request.getMethod())
                                && !isBackendPath(request.getRequestURI())).permitAll()
                        // Admin only
                        .requestMatchers(HttpMethod.POST, "/api/matches/*/simulate").hasRole("ADMIN")
                        // Fan features that need a valid token
                        .requestMatchers(HttpMethod.POST,
                                "/api/matches/*/predictions",
                                "/api/matches/*/chat").authenticated()
                        .anyRequest().authenticated())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, e) ->
                                writeError(response, objectMapper,
                                        HttpServletResponse.SC_UNAUTHORIZED, "Unauthorized"))
                        .accessDeniedHandler((request, response, e) ->
                                writeError(response, objectMapper,
                                        HttpServletResponse.SC_FORBIDDEN, "Forbidden")))
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    private static boolean isBackendPath(String uri) {
        return uri.equals("/api") || uri.startsWith("/api/")
                || uri.equals("/ws") || uri.startsWith("/ws/");
    }

    private static void writeError(
            HttpServletResponse response, ObjectMapper objectMapper, int status, String message)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getWriter(), Map.of("error", message));
    }
}
