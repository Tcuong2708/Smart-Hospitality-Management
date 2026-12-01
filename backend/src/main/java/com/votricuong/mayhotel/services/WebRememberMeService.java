package com.votricuong.mayhotel.services;

import com.votricuong.mayhotel.documents.User;
import com.votricuong.mayhotel.documents.WebRememberToken;
import com.votricuong.mayhotel.repositories.UserRepository;
import com.votricuong.mayhotel.repositories.WebRememberTokenRepository;
import org.springframework.stereotype.Service;
import org.springframework.http.ResponseCookie;
import jakarta.servlet.http.HttpServletResponse;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Date;
import java.util.Optional;
import java.util.UUID;

@Service
public class WebRememberMeService {
    public static final String COOKIE_NAME = "MAYHOTEL_REMEMBER";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final WebRememberTokenRepository tokens;
    private final UserRepository users;

    public WebRememberMeService(WebRememberTokenRepository tokens, UserRepository users) {
        this.tokens = tokens;
        this.users = users;
    }

    public String issue(Long userId) {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String rawToken = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tokens.save(WebRememberToken.builder()
                .id(UUID.randomUUID().toString())
                .userId(userId)
                .tokenHash(hash(rawToken))
                .createdAt(new Date())
                .build());
        return rawToken;
    }

    public Optional<User> findActiveUser(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) return Optional.empty();
        return tokens.findByTokenHash(hash(rawToken))
                .flatMap(token -> users.findById(token.getUserId()))
                .filter(user -> user.getStatus() != null
                        && ("Hoạt động".equalsIgnoreCase(user.getStatus())
                        || "Active".equalsIgnoreCase(user.getStatus())));
    }

    public void revoke(String rawToken) {
        if (rawToken != null && !rawToken.isBlank()) {
            tokens.deleteByTokenHash(hash(rawToken));
        }
    }

    public void writeCookie(HttpServletResponse response, String rawToken, boolean secure) {
        response.addHeader("Set-Cookie", ResponseCookie.from(COOKIE_NAME, rawToken)
                .httpOnly(true)
                .secure(secure)
                .path("/")
                .sameSite("Lax")
                .maxAge(Duration.ofDays(3650))
                .build()
                .toString());
    }

    public void clearCookie(HttpServletResponse response, boolean secure) {
        response.addHeader("Set-Cookie", ResponseCookie.from(COOKIE_NAME, "")
                .httpOnly(true)
                .secure(secure)
                .path("/")
                .sameSite("Lax")
                .maxAge(Duration.ZERO)
                .build()
                .toString());
    }

    private String hash(String rawToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }
}
