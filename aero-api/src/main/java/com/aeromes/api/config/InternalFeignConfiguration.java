package com.aeromes.api.config;
import com.aeromes.common.context.LoginUser;
import com.aeromes.common.util.JwtUtil;
import feign.RequestInterceptor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import java.util.List;

/** 服务之间使用独立的短期签名令牌，内部接口拒绝普通用户令牌。 */
public class InternalFeignConfiguration {
    @Bean
    public com.aeromes.api.fallback.MaterialFeignFallback materialFallback() {
        return new com.aeromes.api.fallback.MaterialFeignFallback();
    }
    @Bean
    public RequestInterceptor serviceIdentity(@Value("${aero.jwt.secret}") String secret) {
        return template -> {
            LoginUser service = new LoginUser();
            service.setUserId(0L); service.setUsername("service"); service.setEmpName("服务调用");
            service.setRoles(List.of("INTERNAL"));
            template.header("Authorization", "Bearer " + JwtUtil.sign(service, secret, 60));
        };
    }
}
