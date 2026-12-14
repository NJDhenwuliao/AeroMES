package com.aeromes.common.util;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.support.atomic.RedisAtomicLong;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 业务单号发号器
 * <p>
 * 格式统一为 {@code 前缀-yyyy-MM-4位序列}，例：
 * <pre>
 *   WO-2026-10-0143     生产工单
 *   ISS-2026-10-0337    领料单
 *   OCC-2026-10-0012    资源占用单
 *   ALT-2026-10-0007    延期预警
 *   LBR-2026-10-0215    工时记录
 *   RPT-2026-10-0021    报表实例
 *   ASG-2026-10-0104    派工单
 * </pre>
 * 序列按月重置，存 Redis 的 {@code seq:{prefix}:{yyyyMM}} 键。
 */
@Component
@RequiredArgsConstructor
public class SeqGenerator {

    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("yyyy-MM");
    private static final DateTimeFormatter YEAR_MONTH = DateTimeFormatter.ofPattern("yyyyMM");

    private final StringRedisTemplate stringRedisTemplate;

    /**
     * 生成下一个单号
     *
     * @param prefix 单号前缀，如 WO / ISS / OCC
     */
    public String next(String prefix) {
        return next(prefix, LocalDate.now());
    }

    public String next(String prefix, LocalDate date) {
        String key = "seq:" + prefix + ":" + date.format(YEAR_MONTH);
        RedisAtomicLong counter = new RedisAtomicLong(key, stringRedisTemplate.getConnectionFactory());
        long seq = counter.incrementAndGet();
        // 月份已在键中；不设过期时间，历史月份补单不会重置序列。
        return String.format("%s-%s-%04d", prefix, date.format(MONTH_FMT), seq);
    }

    /**
     * 从指定起始值开始发号（如工单从 0142 起，则先把计数器置为 142）
     */
    public void initIfAbsent(String prefix, LocalDate date, long startValue) {
        String key = "seq:" + prefix + ":" + date.format(YEAR_MONTH);
        stringRedisTemplate.opsForValue().setIfAbsent(key, String.valueOf(startValue));
    }
}
