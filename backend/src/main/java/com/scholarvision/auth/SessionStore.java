package com.scholarvision.auth;

import com.scholarvision.exception.BusinessException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;
import static org.springframework.http.HttpStatus.*;

@Service
public class SessionStore {
    // 首次失败设置固定窗口，后续失败不延长有效期。
    private static final DefaultRedisScript<Long> FAILURE = new DefaultRedisScript<>("""
            local count = redis.call('INCR', KEYS[1])
            if count == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end
            return count
            """, Long.class);
    private static final DefaultRedisScript<Long> WAIT = new DefaultRedisScript<>("""
            if tonumber(redis.call('GET', KEYS[1]) or '0') >= 5 then
                return math.max(1, redis.call('TTL', KEYS[1]))
            end
            return 0
            """, Long.class);
    private final SecureRandom random = new SecureRandom();
    private final StringRedisTemplate redis;
    private final String prefix;
    private final long sessionSeconds;
    private final long failureSeconds;

    SessionStore(StringRedisTemplate redis, @Value("${scholarvision.auth.prefix:sv}") String prefix,
                 @Value("${scholarvision.auth.session-seconds:1800}") long sessionSeconds,
                 @Value("${scholarvision.auth.failure-seconds:600}") long failureSeconds) {
        if (sessionSeconds < 1 || failureSeconds < 1 || prefix.isBlank()) {
            throw new IllegalArgumentException("会话前缀不能为空，有效期必须为正数");
        }
        this.redis = redis;
        this.prefix = prefix;
        this.sessionSeconds = sessionSeconds;
        this.failureSeconds = failureSeconds;
    }

    private String failures(String username) {
        return prefix + ":login:fail:" + username;
    }

    long retryAfter(String username) {
        return execute(() -> redis.execute(WAIT, List.of(failures(username))));
    }

    void recordFailure(String username) {
        execute(() -> redis.execute(FAILURE, List.of(failures(username)), Long.toString(failureSeconds)));
    }

    record Login(String token, String tokenType, long expiresIn, UserController.User user) {
        @Override public String toString() { return "登录结果（凭证已隐藏）"; }
    }

    private String randomToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public String ticket(String token, String path) {
        String ticket = randomToken();
        boolean created = execute(() -> redis.opsForValue().setIfAbsent(
                key(ticket) + path, key(token), Duration.ofMinutes(10)));
        if (!created) throw unavailable();
        return ticket;
    }

    String mediaOwner(String ticket, String path) {
        if (ticket == null || !ticket.matches("[A-Za-z0-9_-]{43}")) throw invalid();
        String session = execute(() -> redis.opsForValue().get(key(ticket) + path));
        if (session == null) throw invalid();
        String id = execute(() -> redis.opsForValue().get(session));
        if (id == null) throw invalid();
        return id;
    }

    Login issue(UserController.User user) {
        String token = randomToken();
        execute(() -> redis.delete(failures(user.username())));
        boolean created = execute(() -> redis.opsForValue().setIfAbsent(
                key(token), Long.toString(user.id()), Duration.ofSeconds(sessionSeconds)));
        if (!created) throw unavailable();
        return new Login(token, "Bearer", sessionSeconds, user);
    }

    private String key(String token) {
        try {
            var sha = java.security.MessageDigest.getInstance("SHA-256");
            return prefix + ":session:" + java.util.HexFormat.of().formatHex(
                    sha.digest(token.getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    String owner(String token) {
        String id = execute(() -> redis.opsForValue().get(key(token)));
        if (id == null) throw invalid();
        return id;
    }

    void revoke(String token) {
        if (!execute(() -> redis.delete(key(token)))) throw invalid();
    }

    static BusinessException invalid() {
        return new BusinessException(UNAUTHORIZED, "SESSION_INVALID", "请重新登录");
    }

    private static BusinessException unavailable() {
        return new BusinessException(SERVICE_UNAVAILABLE, "SESSION_UNAVAILABLE", "会话服务暂不可用，请稍后重试");
    }

    private <T> T execute(Supplier<T> operation) {
        try {
            return operation.get();
        } catch (DataAccessException ex) {
            throw unavailable();
        }
    }
}
