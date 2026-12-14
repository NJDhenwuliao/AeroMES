package com.aeromes.common.context;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 登录用户快照（由服务校验 JWT 后创建）
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class LoginUser implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 用户主键 */
    private Long userId;

    /** 登录账号 */
    private String username;

    /** 工号 */
    private String empNo;

    /** 姓名 */
    private String empName;

    /** 角色列表，如 PLANNER / WAREHOUSE / TEAM_LEADER / OPERATOR / QC / SUPERVISOR / ADMIN */
    private List<String> roles;

    /** 所属车间，车间主任用于数据隔离 */
    private String workshop;

    public static LoginUser anonymous() {
        return new LoginUser(null, "anonymous", null, "匿名", Collections.emptyList(), null);
    }

    public boolean hasRole(String role) {
        return roles != null && roles.contains(role);
    }

    public boolean isSupervisor() {
        return hasRole("SUPERVISOR");
    }

    /** 从请求头里的逗号分隔字符串构造 roles */
    public static List<String> parseRoles(String raw) {
        if (raw == null || raw.isBlank()) {
            return Collections.emptyList();
        }
        return Arrays.stream(raw.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
