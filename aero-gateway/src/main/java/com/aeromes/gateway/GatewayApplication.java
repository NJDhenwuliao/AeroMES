package com.aeromes.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * API 网关（8080）
 * <p>
 * 职责：统一入口、路由转发（StripPrefix=2）、JWT 鉴权与用户信息透传。
 * 注意：本模块基于 WebFlux，不可引入 spring-boot-starter-web。
 */
@SpringBootApplication
@EnableDiscoveryClient
public class GatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(GatewayApplication.class, args);
    }
}
