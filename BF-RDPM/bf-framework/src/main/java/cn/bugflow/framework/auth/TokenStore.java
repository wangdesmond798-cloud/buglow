package cn.bugflow.framework.auth;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Component
public class TokenStore {
    private static final Duration TTL = Duration.ofHours(12);

    private static final class Entry {
        private final LoginUser user;
        private final Instant expireAt;

        private Entry(LoginUser user, Instant expireAt) {
            this.user = user;
            this.expireAt = expireAt;
        }
    }

    private final Map<String, Entry> tokens = new ConcurrentHashMap<>();

    public String issue(LoginUser user) {
        String token = UUID.randomUUID().toString().replace("-", "");
        tokens.put(token, new Entry(user, Instant.now().plus(TTL)));
        return token;
    }

    public LoginUser get(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        Entry entry = tokens.get(token);
        if (entry == null) {
            return null;
        }
        if (Instant.now().isAfter(entry.expireAt)) {
            tokens.remove(token);
            return null;
        }
        return entry.user;
    }

    public void revoke(String token) {
        if (token != null) {
            tokens.remove(token);
        }
    }
}
