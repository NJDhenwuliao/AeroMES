package com.aeromes.gateway.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 网关 CORS 配置（对应 aero.gateway.cors.*）
 */
@Data
@Component
@ConfigurationProperties(prefix = "aero.gateway.cors")
public class CorsProperties {

    /** 允许的来源，开发期用 * 或 http://localhost:5173 */
    private List<String> allowedOrigins = new ArrayList<>(List.of("*"));

    private List<String> allowedMethods = new ArrayList<>(List.of("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));

    private List<String> allowedHeaders = new ArrayList<>(List.of("*"));

    /** 是否允许携带凭证（allowedOrigins 为 * 时必须为 false） */
    private boolean allowCredentials = false;

    private long maxAge = 3600L;
}
