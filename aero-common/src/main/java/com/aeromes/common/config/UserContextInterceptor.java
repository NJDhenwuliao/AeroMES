package com.aeromes.common.config;

import com.aeromes.common.context.HeaderConstant;
import com.aeromes.common.context.LoginUser;
import com.aeromes.common.context.UserContext;
import com.aeromes.common.exception.BizException;
import com.aeromes.common.exception.ErrorCode;
import com.aeromes.common.util.JwtUtil;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.method.HandlerMethod;
import java.util.Arrays;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * 用户上下文拦截器
 * <p>
 * 服务独立验证 JWT，将 LoginUser 放入 ThreadLocal，请求结束后清理。
 * 注册见 {@link WebMvcConfig}（本类由 WebMvcConfig 以 @Bean 方式创建）。
 */
public class UserContextInterceptor implements HandlerInterceptor {
    @Value("${aero.jwt.secret}") private String jwtSecret;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        UserContext.clear();
        String path = request.getRequestURI();
        if ("/auth/login".equals(path) || "/ping".equals(path) || "OPTIONS".equals(request.getMethod())) return true;
        String token = JwtUtil.stripPrefix(request.getHeader("Authorization"));
        LoginUser user = token == null ? null : JwtUtil.parse(token, jwtSecret);
        if (user == null || user.getUserId() == null) throw new BizException(ErrorCode.UNAUTHORIZED);
        boolean internal = path.startsWith("/internal/");
        if (internal != user.hasRole("INTERNAL")) throw new BizException(ErrorCode.FORBIDDEN);
        UserContext.set(user);
        if (!internal && handler instanceof HandlerMethod method && !"GET".equals(request.getMethod())) {
            RequireRole rule = method.getMethodAnnotation(RequireRole.class);
            if (rule == null) rule = method.getBeanType().getAnnotation(RequireRole.class);
            String[] roles = rule == null ? new String[]{"PLANNER", "SUPERVISOR"} : rule.value();
            if (!user.hasRole("ADMIN") && Arrays.stream(roles).noneMatch(user::hasRole)) {
                UserContext.clear();
                throw new BizException(ErrorCode.FORBIDDEN);
            }
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        UserContext.clear();
    }
}
