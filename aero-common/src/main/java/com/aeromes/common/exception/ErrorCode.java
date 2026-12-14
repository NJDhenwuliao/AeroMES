package com.aeromes.common.exception;

import lombok.Getter;

/**
 * 全局错误码
 * <p>
 * 分段规则：
 * <pre>
 *      0        成功
 *   1001~1999   客户端错误（参数、认证、权限、不存在、冲突）
 *   2001~2999   业务规则拦截（HTTP 仍返 200）
 *   5000~5999   服务端异常
 * </pre>
 */
@Getter
public enum ErrorCode {

    SUCCESS(0, "成功", 200),

    /* ---------- 1001 ~ 1999 客户端错误 ---------- */
    PARAM_INVALID(1001, "参数校验失败", 400),
    UNAUTHORIZED(1002, "未登录或登录已失效", 401),
    FORBIDDEN(1003, "无访问权限", 403),
    NOT_FOUND(1004, "资源不存在", 404),
    CONFLICT(1005, "数据冲突", 409),
    METHOD_NOT_ALLOWED(1006, "请求方法不支持", 405),
    UPLOAD_FAILED(1007, "文件上传失败", 400),

    /* ---------- 2001 ~ 2999 业务规则拦截 ---------- */
    STATE_ILLEGAL(2001, "状态机非法迁移", 200),
    BIZ_RULE_BLOCKED(2002, "业务规则拦截", 200),
    TIME_CONFLICT(2003, "时段冲突", 200),
    REPORT_FAILED(2004, "报表生成失败", 200),
    STOCK_NOT_ENOUGH(2005, "库存不足", 200),
    QTY_OVERFLOW(2006, "数量超出可流转上限", 200),
    QUALIFICATION_MISMATCH(2007, "人员资质不匹配", 200),

    /* ---------- 5000 ~ 5999 服务端异常 ---------- */
    REMOTE_CALL_FAILED(5000, "远程服务调用失败", 200),
    SYSTEM_ERROR(5001, "系统内部异常", 500);

    /** 业务码 */
    private final int code;

    /** 默认提示 */
    private final String msg;

    /** 对应的 HTTP 状态码 */
    private final int httpStatus;

    ErrorCode(int code, String msg, int httpStatus) {
        this.code = code;
        this.msg = msg;
        this.httpStatus = httpStatus;
    }
}
