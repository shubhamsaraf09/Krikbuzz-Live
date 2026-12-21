package com.krikbuzz.auth.dto;

import com.krikbuzz.user.User;
import java.util.Locale;

public record UserResponse(Long id, String email, String name, String role) {

    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getEmail(),
                user.getName(),
                user.getRole().name().toLowerCase(Locale.ROOT));
    }
}
