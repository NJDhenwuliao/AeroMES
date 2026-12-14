package com.aeromes.common.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Knife4j / OpenAPI 3 文档配置
 * <p>
 * 访问地址：http://localhost:{port}/doc.html
 */
@Configuration
public class Knife4jConfig {

    private static final String SECURITY_SCHEME_NAME = "Authorization";

    @Bean
    public OpenAPI openAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("航空零部件制造执行与进度管理系统 API")
                        .version("1.0.0")
                        .description("""
                                微服务端口：
                                - aero-gateway 8080（统一入口 /api/**）
                                - aero-order-service 8081（UC01 UC02 UC04 + 认证）
                                - aero-material-service 8082（UC03）
                                - aero-process-service 8083（UC05 UC06）
                                - aero-labor-service 8084（UC07）
                                - aero-board-service 8085（UC08 UC09 UC10 UC11）
                                """))
                .addSecurityItem(new SecurityRequirement().addList(SECURITY_SCHEME_NAME))
                .schemaRequirement(SECURITY_SCHEME_NAME, new SecurityScheme()
                        .name(SECURITY_SCHEME_NAME)
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .in(SecurityScheme.In.HEADER));
    }
}
