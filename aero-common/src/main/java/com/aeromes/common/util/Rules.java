package com.aeromes.common.util;
import com.aeromes.common.exception.*;
import com.aeromes.common.context.UserContext;
import com.aeromes.common.result.Result;
import java.math.BigDecimal;
import java.util.Objects;

public final class Rules {
    private Rules() {}
    public static void require(boolean valid, String message) { if (!valid) throw new BizException(ErrorCode.BIZ_RULE_BLOCKED, message); }
    public static void text(String value,String name) { require(value != null && !value.isBlank(), name + "不能为空"); }
    public static BigDecimal zero(BigDecimal value) { return value == null ? BigDecimal.ZERO : value; }
    public static int zero(Integer value) { return value == null ? 0 : value; }
    public static <T> T remote(Result<T> result) {
        if (result == null) throw new BizException(ErrorCode.REMOTE_CALL_FAILED);
        if (!result.isSuccess()) throw new BizException(result.getCode(),result.getMsg());
        return result.getData();
    }
    public static void scope(String workshop) {
        String scope = UserContext.scopedWorkshop(null);
        if (scope != null && !Objects.equals(scope, workshop)) throw new BizException(ErrorCode.FORBIDDEN);
    }
}
