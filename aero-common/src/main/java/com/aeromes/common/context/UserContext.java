package com.aeromes.common.context;

/**
 * 当前登录用户上下文
 * <p>
 * 网关及业务服务各自校验 JWT；服务拦截器将校验后的身份放入 ThreadLocal，
 * 业务代码通过 {@link #get()} 取用，不信任调用者直接传入的身份请求头。
 * <p>
 * 注意：异步线程（@Async、定时任务、MQ 消费者）中 ThreadLocal 会丢失，
 * 需要在入口处显式 set，结束时 clear。
 */
public final class UserContext {

    private static final ThreadLocal<LoginUser> HOLDER = new ThreadLocal<>();

    private UserContext() {
    }

    public static void set(LoginUser user) {
        HOLDER.set(user);
    }

    public static LoginUser get() {
        LoginUser user = HOLDER.get();
        return user == null ? LoginUser.anonymous() : user;
    }

    public static void clear() {
        HOLDER.remove();
    }

    /** 当前用户 ID */
    public static Long getUserId() {
        return get().getUserId();
    }

    /** 当前用户工号 */
    public static String getEmpNo() {
        return get().getEmpNo();
    }

    /** 当前用户姓名 */
    public static String getEmpName() {
        return get().getEmpName();
    }

    /** 当前用户所属车间（可能为 null） */
    public static String getWorkshop() {
        return get().getWorkshop();
    }

    /** 是否拥有某个角色 */
    public static boolean hasRole(String role) {
        return get().hasRole(role);
    }

    /** 是否超级管理员 */
    public static boolean isAdmin() {
        return get().hasRole("ADMIN");
    }

    /**
     * 数据权限：车间主任只能看自己车间。
     * 返回有效车间过滤值，null 表示不限制。
     */
    public static String scopedWorkshop(String requestWorkshop) {
        LoginUser user = get();
        if (!user.hasRole("ADMIN") && user.isSupervisor() && user.getWorkshop() != null && !user.getWorkshop().isBlank() && !"全厂".equals(user.getWorkshop())) {
            return user.getWorkshop();
        }
        return requestWorkshop;
    }
}
