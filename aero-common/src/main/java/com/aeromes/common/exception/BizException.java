package com.aeromes.common.exception;

import lombok.Getter;

/**
 * 业务异常
 * <p>
 * 业务异常不打印堆栈（可预期的流程分支），只记录 code 与 msg。
 */
@Getter
public class BizException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final int code;

    public BizException(String msg) {
        super(msg);
        this.code = ErrorCode.BIZ_RULE_BLOCKED.getCode();
    }

    public BizException(ErrorCode errorCode) {
        super(errorCode.getMsg());
        this.code = errorCode.getCode();
    }

    public BizException(ErrorCode errorCode, String msg) {
        super(msg);
        this.code = errorCode.getCode();
    }

    public BizException(int code, String msg) {
        super(msg);
        this.code = code;
    }

    /** 条件成立时抛出 */
    public static void throwIf(boolean condition, ErrorCode errorCode, String msg) {
        if (condition) {
            throw new BizException(errorCode, msg);
        }
    }

    /** 条件成立时抛出（默认提示） */
    public static void throwIf(boolean condition, ErrorCode errorCode) {
        if (condition) {
            throw new BizException(errorCode);
        }
    }
}
