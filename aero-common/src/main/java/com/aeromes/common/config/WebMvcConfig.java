package com.aeromes.common.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import com.aeromes.common.exception.GlobalExceptionHandler;
import com.aeromes.common.util.SeqGenerator;
import com.aeromes.common.util.RedisUtil;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web 层通用配置
 * <p>
 * 各业务服务的启动类扫描根包是 com.aeromes.order / com.aeromes.material ...，
 * 都不包含 com.aeromes.common，所以本类与 {@link UserContextInterceptor} 不会被自动扫描。
 * 服务启动类通过 @Import(WebMvcConfig.class) 引入本类；
 * 而被 @Import 进来的配置类，其字段类型上的 @Component 不会被二次扫描注册，
 * 因此拦截器在本类内部以 @Bean 方式声明，保证装配一定成功。
 */
@Configuration
@Import({GlobalExceptionHandler.class, SeqGenerator.class, RedisUtil.class, com.aeromes.common.sync.SyncConfiguration.class})
public class WebMvcConfig implements WebMvcConfigurer {

    @Bean
    public UserContextInterceptor userContextInterceptor() {
        return new UserContextInterceptor();
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(userContextInterceptor())
                .addPathPatterns("/**")
                .excludePathPatterns(
                        "/doc.html", "/webjars/**", "/v3/api-docs/**", "/swagger-ui/**",
                        "/actuator/**", "/error"
                );
    }
}
