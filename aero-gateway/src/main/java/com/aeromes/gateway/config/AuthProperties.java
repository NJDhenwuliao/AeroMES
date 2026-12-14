package com.aeromes.gateway.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 网关鉴权配置（对应 aero.gateway.auth.* 前缀）
 */
@Data
@Component
@ConfigurationProperties(prefix = "aero.gateway.auth")
public class AuthProperties {

    /** JWT 密钥，必须与 order 服务的 aero.jwt.secret 一致 */
    private String secret;

    /** token 有效期（秒），默认 2 小时 */
    private long expireSeconds = 7200L;

    /** 免鉴权路径（Ant 风格） */
    private List<String> whiteList = new ArrayList<>();
}
