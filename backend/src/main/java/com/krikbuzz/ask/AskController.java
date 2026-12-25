package com.krikbuzz.ask;

import com.krikbuzz.auth.JwtService;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public Ask endpoint: optional bearer token. The rate-limit key is the user id
 * when a valid token is present, otherwise the first address in X-Forwarded-For,
 * otherwise the remote address.
 */
@RestController
@RequestMapping("/api/matches/{id}")
public class AskController {

    private static final String BEARER_PREFIX = "Bearer ";
    private static final String FORWARDED_FOR = "X-Forwarded-For";

    private final AskService askService;
    private final JwtService jwtService;

    public AskController(AskService askService, JwtService jwtService) {
        this.askService = askService;
        this.jwtService = jwtService;
    }

    @PostMapping("/ask")
    public Map<String, Object> ask(
            @PathVariable String id,
            @RequestBody(required = false) AskRequest request,
            HttpServletRequest httpRequest) {
        String question = request == null ? null : request.question();
        String answer = askService.ask(id, question, requesterKey(httpRequest));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("answer", answer);
        return body;
    }

    String requesterKey(HttpServletRequest request) {
        Long userId = validUserId(request);
        if (userId != null) {
            return "user:" + userId;
        }
        String forwarded = request.getHeader(FORWARDED_FOR);
        if (forwarded != null) {
            String first = forwarded.split(",", 2)[0].trim();
            if (!first.isEmpty()) {
                return "ip:" + first;
            }
        }
        return "ip:" + request.getRemoteAddr();
    }

    private Long validUserId(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            return null;
        }
        String token = header.substring(BEARER_PREFIX.length()).trim();
        if (token.isEmpty()) {
            return null;
        }
        try {
            return jwtService.parseUserId(token).orElse(null);
        } catch (JwtException | IllegalArgumentException ex) {
            return null;
        }
    }
}
