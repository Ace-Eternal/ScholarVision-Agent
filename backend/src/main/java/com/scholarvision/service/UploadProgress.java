package com.scholarvision.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.data.redis.RedisConnectionDetails;
import org.springframework.boot.autoconfigure.data.redis.RedisProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

@Service
class UploadProgress {
    private final RedissonClient locks;
    private final StringRedisTemplate redis;
    private final String prefix;

    @Bean(destroyMethod = "shutdown")
    static RedissonClient uploadLocks(RedisConnectionDetails connection, RedisProperties properties) {
        var node = connection.getStandalone();
        Config config = new Config();
        config.setLazyInitialization(true);
        String scheme = properties.getSsl().isEnabled() ? "rediss://" : "redis://";
        config.useSingleServer().setAddress(scheme + node.getHost() + ":" + node.getPort())
                .setDatabase(node.getDatabase()).setUsername(connection.getUsername()).setPassword(connection.getPassword())
                .setConnectionMinimumIdleSize(1).setSubscriptionConnectionMinimumIdleSize(1);
        return Redisson.create(config);
    }

    UploadProgress(RedissonClient locks, StringRedisTemplate redis,
                   @Value("${scholarvision.auth.prefix:sv}") String prefix) {
        this.locks = locks;
        this.redis = redis;
        this.prefix = prefix + ":upload:";
    }

    UploadSlots.Permit lock(String id, boolean exclusive) {
        var pair = locks.getReadWriteLock(prefix + id + ":lock");
        var lock = exclusive ? pair.writeLock() : pair.readLock();
        lock.lock();
        return lock::unlock;
    }

    void reconcile(VideoUploadService.Task task) {
        Instant expiry = task.expiresAt();
        String info = prefix + task.uploadId() + ":info";
        String key = prefix + task.uploadId() + ":parts";
        redis.opsForHash().putAll(info, Map.of("fileSha256", task.fileSha256(),
                "totalChunks", Integer.toString(task.totalChunks()), "status", task.status()));
        redis.expireAt(info, expiry);
        var indices = task.uploadedParts().stream().map(String::valueOf).toList();
        var cached = redis.opsForSet().members(key);
        if (cached.size() != indices.size() || !cached.containsAll(indices)) {
            redis.delete(key);
            if (!indices.isEmpty()) redis.opsForSet().add(key, indices.toArray(String[]::new));
        }
        redis.expireAt(key, expiry);
    }

    void confirm(String id, int index, Instant expiry) {
        String key = prefix + id + ":parts";
        redis.opsForSet().add(key, Integer.toString(index));
        redis.expireAt(key, expiry);
    }

    void clear(String id) {
        redis.delete(List.of(prefix + id + ":info", prefix + id + ":parts"));
    }
}
