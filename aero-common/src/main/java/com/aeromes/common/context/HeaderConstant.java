package com.aeromes.common.context;

/**
 * 网关与下游服务之间的请求头约定
 * <p>
 * 网关鉴权通过后写入，下游服务的 UserContextInterceptor 读取。
 * 这些头由网关覆盖写，客户端伪造无效。
 */
public final class HeaderConstant {

    private HeaderConstant() {
    }

    public static final String AUTHORIZATION = "Authorization";

    public static final String TOKEN_PREFIX = "Bearer ";

    public static final String X_USER_ID = "X-User-Id";

    public static final String X_USERNAME = "X-Username";

    public static final String X_EMP_NO = "X-Emp-No";

    public static final String X_USER_NAME = "X-User-Name";

    /** 逗号分隔的角色列表 */
    public static final String X_USER_ROLES = "X-User-Roles";

    public static final String X_WORKSHOP = "X-Workshop";

    /** 内部调用标记：服务间 Feign 调用时置 1，网关拒绝外部带此头 */
    public static final String X_INTERNAL_CALL = "X-Internal-Call";
}
