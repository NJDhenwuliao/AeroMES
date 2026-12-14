package com.aeromes.common.util;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Collections;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

/**
 * Redis 通用工具
 * <p>
 * 重点提供分布式锁，用于库存扣减（C-08 confirmIssue）。
 * 锁的释放用 Lua 脚本比对 value，避免误删他人持有的锁。
 */
@Component
@RequiredArgsConstructor
public class RedisUtil {

    /** 释放锁：只有 value 匹配才删，保证不会删掉别人的锁 */
    private static final DefaultRedisScript<Long> UNLOCK_SCRIPT = new DefaultRedisScript<>(
            "if redis.call('get', KEYS[1]) == ARGV[1] then return redis.call('del', KEYS[1]) else return 0 end",
            Long.class
    );

    private final RedisTemplate<String, Object> redisTemplate;

    /* ---------------- 基础 KV ---------------- */

    public void set(String key, Object value) {
        redisTemplate.opsForValue().set(key, value);
    }

    public void set(String key, Object value, Duration ttl) {
        redisTemplate.opsForValue().set(key, value, ttl);
    }

    @SuppressWarnings("unchecked")
    public <T> T get(String key, Class<T> clazz) {
        Object value = redisTemplate.opsForValue().get(key);
        return value == null ? null : (T) value;
    }

    public Object get(String key) {
        return redisTemplate.opsForValue().get(key);
    }

    public Boolean delete(String key) {
        return redisTemplate.delete(key);
    }

    /** 按前缀批量删除（用于看板缓存失效 board:*） */
    public long deleteByPrefix(String prefix) {
        var keys = redisTemplate.keys(prefix + "*");
        if (keys == null || keys.isEmpty()) {
            return 0L;
        }
        Long removed = redisTemplate.delete(keys);
        return removed == null ? 0L : removed;
    }

    public Boolean hasKey(String key) {
        return redisTemplate.hasKey(key);
    }

    public Long increment(String key, long delta) {
        return redisTemplate.opsForValue().increment(key, delta);
    }

    /* ---------------- 分布式锁 ---------------- */

    /**
     * 尝试加锁（非阻塞）
     *
     * @param key   锁键，如 lock:stock:MAT-A:WH01
     * @param value 持有者标识（UUID），释放时比对
     * @param ttl   超时时间，防止死锁
     */
    public boolean tryLock(String key, String value, Duration ttl) {
        Boolean ok = redisTemplate.opsForValue().setIfAbsent(key, value, ttl);
        return Boolean.TRUE.equals(ok);
    }

    /** 释放锁（Lua 比对 value） */
    public boolean unlock(String key, String value) {
        Long result = redisTemplate.execute(UNLOCK_SCRIPT, Collections.singletonList(key), value);
        return result != null && result > 0;
    }

    /**
     * 加锁执行模板：自动加锁 / 释放，加锁失败直接抛异常由调用方处理。
     * 锁等待用简单自旋，默认最多等 3 秒。
     */
    public <T> T executeWithLock(String key, Duration ttl, long waitMillis, Supplier<T> action) {
        String value = UUID.randomUUID().toString();
        long deadline = System.currentTimeMillis() + waitMillis;
        boolean locked = false;
        try {
            while (System.currentTimeMillis() < deadline) {
                if (tryLock(key, value, ttl)) {
                    locked = true;
                    break;
                }
                try {
                    Thread.sleep(50L);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            if (!locked) {
                throw new IllegalStateException("获取锁超时：" + key);
            }
            return action.get();
        } finally {
            if (locked) {
                unlock(key, value);
            }
        }
    }

    /** 无返回值的加锁执行 */
    public void executeWithLock(String key, Duration ttl, long waitMillis, Runnable action) {
        executeWithLock(key, ttl, waitMillis, () -> {
            action.run();
            return null;
        });
    }

    /** 便捷：过期时间转 TimeUnit（保留给老接口用） */
    public void setWithSeconds(String key, Object value, long seconds) {
        redisTemplate.opsForValue().set(key, value, seconds, TimeUnit.SECONDS);
    }
}
