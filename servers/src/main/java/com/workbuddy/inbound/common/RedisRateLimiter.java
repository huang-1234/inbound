package com.workbuddy.inbound.common;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
@ConditionalOnProperty(name = "app.redis-limiter.enabled", havingValue = "true")
public class RedisRateLimiter implements RateLimiter {
    private static final String PREFIX = "ratelimit:";
    private final StringRedisTemplate redis;

    public RedisRateLimiter(StringRedisTemplate redis) { this.redis = redis; }

    @Override
    public boolean allow(String key, int max, long windowMillis) {
        String k = PREFIX + key;
        Long count = redis.opsForValue().increment(k);
        if (count == null) return false;
        if (count == 1L) redis.expire(k, Duration.ofMillis(windowMillis));
        return count <= max;
    }
}
