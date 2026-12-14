package com.aeromes.common.util;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * 数值计算工具
 * <p>
 * 项目里所有金额、工时、数量一律使用 BigDecimal，禁止 double / float。
 * 这些方法是 6.2 / 6.10 等章节公式的落地工具。
 */
public final class DecimalUtil {

    /** 数量精度：4 位小数（物料 kg / L / 片） */
    public static final int QTY_SCALE = 4;

    /** 工时精度：3 位小数 */
    public static final int HOUR_SCALE = 3;

    /** 金额精度：2 位小数 */
    public static final int MONEY_SCALE = 2;

    /** 百分比精度：2 位小数 */
    public static final int RATE_SCALE = 2;

    private DecimalUtil() {
    }

    public static BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    public static BigDecimal of(Number value) {
        return value == null ? BigDecimal.ZERO : new BigDecimal(value.toString());
    }

    /** 安全除法，除数为 0 返回 fallback */
    public static BigDecimal divide(BigDecimal numerator, BigDecimal denominator,
                                    int scale, BigDecimal fallback) {
        if (denominator == null || denominator.signum() == 0) {
            return fallback;
        }
        return nz(numerator).divide(denominator, scale, RoundingMode.HALF_UP);
    }

    /** 百分比：numerator / denominator × 100 */
    public static BigDecimal percent(BigDecimal numerator, BigDecimal denominator) {
        return divide(nz(numerator).multiply(BigDecimal.valueOf(100)), denominator, RATE_SCALE, BigDecimal.ZERO);
    }

    /** 保留 4 位小数的数量 */
    public static BigDecimal qty(BigDecimal value) {
        return nz(value).setScale(QTY_SCALE, RoundingMode.HALF_UP);
    }

    /** 保留 3 位小数的工时 */
    public static BigDecimal hour(BigDecimal value) {
        return nz(value).setScale(HOUR_SCALE, RoundingMode.HALF_UP);
    }

    /** 保留 2 位小数的金额 */
    public static BigDecimal money(BigDecimal value) {
        return nz(value).setScale(MONEY_SCALE, RoundingMode.HALF_UP);
    }

    /** 比较：a > b */
    public static boolean gt(BigDecimal a, BigDecimal b) {
        return nz(a).compareTo(nz(b)) > 0;
    }

    /** 比较：a >= b */
    public static boolean ge(BigDecimal a, BigDecimal b) {
        return nz(a).compareTo(nz(b)) >= 0;
    }

    /** 比较：a < b */
    public static boolean lt(BigDecimal a, BigDecimal b) {
        return nz(a).compareTo(nz(b)) < 0;
    }

    /** 比较：a <= b */
    public static boolean le(BigDecimal a, BigDecimal b) {
        return nz(a).compareTo(nz(b)) <= 0;
    }
}
