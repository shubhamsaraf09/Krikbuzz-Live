package com.krikbuzz.chat;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/matches/{id}")
public class ChatController {

    private final ChatService chatService;

    public ChatController(ChatService chatService) {
        this.chatService = chatService;
    }

    @PostMapping("/chat")
    public ResponseEntity<ChatMessageView> send(
            @PathVariable String id,
            @RequestBody ChatRequest request,
            Authentication authentication) {
        ChatMessageView view = chatService.send(
                id, authentication.getName(), request == null ? null : request.text());
        return ResponseEntity.status(HttpStatus.CREATED).body(view);
    }

    @GetMapping("/chat")
    public Map<String, Object> history(
            @PathVariable String id,
            @RequestParam(defaultValue = "50") int limit) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("messages", chatService.history(id, limit));
        return body;
    }
}
