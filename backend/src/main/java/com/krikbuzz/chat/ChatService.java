package com.krikbuzz.chat;

import com.krikbuzz.match.MatchRepository;
import com.krikbuzz.moderation.ModerationService;
import com.krikbuzz.user.User;
import com.krikbuzz.user.UserRepository;
import com.krikbuzz.web.ApiException;
import com.krikbuzz.ws.MatchHub;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Chat send and history. Send order: validate text, check match, rate limit
 * (before moderation so spam never burns LLM calls), moderate, then store in a
 * short transaction and broadcast after the save commits.
 *
 * <p>Moderation can take up to 2 s, so it runs OUTSIDE any DB transaction. The
 * Hikari pool has only 5 connections; holding one during an LLM call would let a
 * few slow moderations starve the simulator and the feed.</p>
 */
@Service
public class ChatService {

    public static final int MAX_TEXT_LENGTH = 500;
    public static final int RECENT_ON_CONNECT = 50;
    public static final int MAX_HISTORY_LIMIT = 200;

    private final ChatMessageRepository messages;
    private final MatchRepository matches;
    private final UserRepository users;
    private final ChatRateLimiter rateLimiter;
    private final ModerationService moderationService;
    private final MatchHub matchHub;
    private final TransactionTemplate transactionTemplate;

    public ChatService(
            ChatMessageRepository messages,
            MatchRepository matches,
            UserRepository users,
            ChatRateLimiter rateLimiter,
            ModerationService moderationService,
            MatchHub matchHub,
            TransactionTemplate transactionTemplate) {
        this.messages = messages;
        this.matches = matches;
        this.users = users;
        this.rateLimiter = rateLimiter;
        this.moderationService = moderationService;
        this.matchHub = matchHub;
        this.transactionTemplate = transactionTemplate;
    }

    public ChatMessageView send(String matchId, String email, String rawText) {
        String text = rawText == null ? "" : rawText.trim();
        if (text.isEmpty() || text.length() > MAX_TEXT_LENGTH) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "text must be between 1 and " + MAX_TEXT_LENGTH + " characters");
        }
        if (!matches.existsById(matchId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Match not found");
        }
        User user = users.findByEmail(email)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Unauthorized"));
        ChatRateLimiter.Decision decision = rateLimiter.tryAcquire(user.getId());
        if (!decision.allowed()) {
            long seconds = Math.max(1, (decision.retryAfterMs() + 999) / 1000);
            throw new RateLimitException(seconds);
        }
        // No DB transaction is open here: moderation may wait up to 2 s on the LLM.
        if (!moderationService.isAllowed(text)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY,
                    ModerationService.BLOCKED_MESSAGE);
        }
        ChatMessageView view = transactionTemplate.execute(status -> {
            ChatMessage saved = messages.saveAndFlush(new ChatMessage(matchId, user.getId(), text));
            return new ChatMessageView(
                    saved.getId(),
                    saved.getMatchId(),
                    saved.getUserId(),
                    user.getName(),
                    saved.getText(),
                    saved.getCreatedAt());
        });
        if (view == null) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not save message");
        }
        // Only after the short transaction has committed.
        matchHub.publishChat(matchId, view);
        return view;
    }

    @Transactional(readOnly = true)
    public List<ChatMessageView> history(String matchId, int limit) {
        if (!matches.existsById(matchId)) {
            throw new ApiException(HttpStatus.NOT_FOUND, "Match not found");
        }
        return recent(matchId, limit);
    }

    /** Oldest first. Shared by GET history and the messages sent on WS connect. */
    @Transactional(readOnly = true)
    public List<ChatMessageView> recent(String matchId, int limit) {
        int capped = Math.min(Math.max(limit, 1), MAX_HISTORY_LIMIT);
        List<ChatMessage> latest = new ArrayList<>(
                messages.findByMatchIdOrderByIdDesc(matchId, PageRequest.of(0, capped)));
        Collections.reverse(latest);
        if (latest.isEmpty()) {
            return List.of();
        }
        Set<Long> userIds = latest.stream()
                .map(ChatMessage::getUserId)
                .collect(Collectors.toSet());
        Map<Long, String> names = users.findAllById(userIds).stream()
                .collect(Collectors.toMap(User::getId, User::getName));
        List<ChatMessageView> views = new ArrayList<>(latest.size());
        for (ChatMessage message : latest) {
            views.add(new ChatMessageView(
                    message.getId(),
                    message.getMatchId(),
                    message.getUserId(),
                    names.getOrDefault(message.getUserId(), ""),
                    message.getText(),
                    message.getCreatedAt()));
        }
        return views;
    }
}
