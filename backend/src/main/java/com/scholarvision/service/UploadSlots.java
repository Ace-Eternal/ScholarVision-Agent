package com.scholarvision.service;

import com.scholarvision.exception.BusinessException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import static org.springframework.http.HttpStatus.*;

@Service
@EnableScheduling
class UploadSlots {
    private static final DefaultRedisScript<Long> UPDATE = new DefaultRedisScript<>("""
            if redis.call('GET',KEYS[1]) ~= ARGV[1] then return 0 end
            return redis.call('EXPIRE',KEYS[1],ARGV[2])
            """, Long.class);
    private final ConcurrentHashMap<String, String> active = new ConcurrentHashMap<>();
    private final StringRedisTemplate redis;
    private final String prefix;

    UploadSlots(StringRedisTemplate redis, @Value("${scholarvision.auth.prefix:sv}") String prefix) {
        this.redis = redis;
        this.prefix = prefix + ":upload:";
    }

    interface Permit extends AutoCloseable {
        void close();
    }

    Permit acquire(long user, boolean merge) {
        Permit permit = tryAcquire(user, merge);
        if (permit == null) {
            throw new BusinessException(TOO_MANY_REQUESTS, "UPLOAD_CONCURRENCY_LIMIT", "同时上传的请求过多");
        }
        return permit;
    }

    Permit tryAcquire(long user, boolean merge) {
        String token = UUID.randomUUID().toString();
        for (int i = 0; i < (merge ? 1 : VideoUploadService.CONCURRENCY); i++) {
            String key = prefix + user + (merge ? ":merge:" : ":part:") + i;
            if (Boolean.TRUE.equals(redis.opsForValue().setIfAbsent(key, token, Duration.ofSeconds(90)))) {
                active.put(key, token);
                return () -> {
                    active.remove(key, token);
                    redis.execute(UPDATE, List.of(key), token, "0");
                };
            }
        }
        return null;
    }

    @Scheduled(fixedDelay = 20000)
    void renew() {
        active.forEach((key, token) -> redis.execute(UPDATE, List.of(key), token, "90"));
    }
}
