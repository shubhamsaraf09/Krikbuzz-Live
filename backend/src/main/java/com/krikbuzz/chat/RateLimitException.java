package com.krikbuzz.chat;

import com.krikbuzz.web.ApiException;
import org.springframework.http.HttpStatus;

/** 429 with {"error":"rate limit exceeded"} and a Retry-After header. */
public class RateLimitException extends ApiException {

    private final long retryAfterSeconds;

    public RateLimitException(long retryAfterSeconds) {
        super(HttpStatus.TOO_MANY_REQUESTS, "rate limit exceeded");
        this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
    }

    public long getRetryAfterSeconds() {
        return retryAfterSeconds;
    }
}
