package com.aeromes.common.result;

import com.aeromes.common.exception.ErrorCode;
import lombok.Data;

import java.io.Serializable;

/**
 * 统一返回体
 * <p>
 * 约定：code = 0 表示成功，其余见 {@link com.aeromes.common.exception.ErrorCode}。
 * 业务异常（1001~2004）HTTP 状态码仍返回 200，靠 code 区分，前端拦截器统一提示。
 *
 * @param <T> 业务数据类型
 */
@Data
public class Result<T> implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 状态码，0 成功 */
    private int code;

    /** 提示信息 */
    private String msg;

    /** 业务数据 */
    private T data;

    /** 服务端时间戳（毫秒） */
    private long ts;

    public Result() {
        this.ts = System.currentTimeMillis();
    }

    public Result(int code, String msg, T data) {
        this.code = code;
        this.msg = msg;
        this.data = data;
        this.ts = System.currentTimeMillis();
    }

    public static <T> Result<T> ok() {
        return new Result<>(ErrorCode.SUCCESS.getCode(), "ok", null);
    }

    public static <T> Result<T> ok(T data) {
        return new Result<>(ErrorCode.SUCCESS.getCode(), "ok", data);
    }

    public static <T> Result<T> ok(T data, String msg) {
        return new Result<>(ErrorCode.SUCCESS.getCode(), msg, data);
    }

    public static <T> Result<T> fail(ErrorCode errorCode) {
        return new Result<>(errorCode.getCode(), errorCode.getMsg(), null);
    }

    public static <T> Result<T> fail(ErrorCode errorCode, String msg) {
        return new Result<>(errorCode.getCode(), msg, null);
    }

    public static <T> Result<T> fail(int code, String msg) {
        return new Result<>(code, msg, null);
    }

    /** 是否成功 */
    public boolean isSuccess() {
        return this.code == ErrorCode.SUCCESS.getCode();
    }
}
