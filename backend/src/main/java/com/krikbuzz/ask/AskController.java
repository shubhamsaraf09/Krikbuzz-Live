package com.krikbuzz.ask;

import jakarta.servlet.http.HttpServletRequest;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public Ask endpoint: optional bearer token; rate limit is per user or IP. */
@RestController
@RequestMapping("/api/matches/{id}")
public class AskController {

    private final AskService askService;

    public AskController(AskService askService) {
        this.askService = askService;
    }

    @PostMapping("/ask")
    public Map<String, Object> ask(
            @PathVariable String id,
            @RequestBody(required = false) AskRequest request,
            Authentication authentication,
            HttpServletRequest httpRequest) {
        String question = request == null ? null : request.question();
        String answer = askService.ask(id, question, requesterKey(authentication, httpRequest));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("answer", answer);
        return body;
    }

    private static String requesterKey(Authentication authentication, HttpServletRequest request) {
        if (authentication != null && authentication.isAuthenticated()
                && authentication.getName() != null
                && !"anonymousUser".equals(authentication.getName())) {
            return "user:" + authentication.getName();
        }
        return "ip:" + request.getRemoteAddr();
    }
}
