package com.aeromes.gateway.filter;

import com.aeromes.gateway.config.AuthProperties;
import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 网关全局鉴权过滤器
 * <p>
 * 流程：
 * <ol>
 *   <li>白名单直接放行（登录、文档、健康检查）</li>
 *   <li>取 Authorization 头，去掉 Bearer 前缀</li>
 *   <li>校验 JWT 签名与有效期，失败返回 code=1002</li>
 *   <li>解析出 userId / username / empNo / empName / roles / workshop，
 *       写入下游请求头 X-User-*，同时**剥掉客户端自带的这些头**防止伪造</li>
 * </ol>
 * 注意：本类是响应式的，禁止使用 ThreadLocal、阻塞 JDBC。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuthGlobalFilter implements GlobalFilter, Ordered {

    private static final AntPathMatcher MATCHER = new AntPathMatcher();
    private static final ObjectMapper JSON = new ObjectMapper();

    private final AuthProperties authProperties;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest request = exchange.getRequest();
        String path = request.getURI().getPath();

        // 1. 白名单放行
        if (isWhiteList(path)) {
            return chain.filter(exchange);
        }

        // 2. 取 token
        String header = request.getHeaders().getFirst("Authorization");
        if (header == null || header.isBlank()) {
            return reject(exchange, 1002, "未登录，请先登录");
        }
        String token = header.startsWith("Bearer ") ? header.substring(7) : header;

        // 3. 校验
        DecodedJWT jwt;
        try {
            JWTVerifier verifier = JWT.require(Algorithm.HMAC256(authProperties.getSecret())).build();
            jwt = verifier.verify(token);
        } catch (JWTVerificationException e) {
            log.debug("token 校验失败：{}", e.getMessage());
            return reject(exchange, 1002, "登录已失效，请重新登录");
        }

        List<String> roles = jwt.getClaim("roles").asList(String.class);
        if (roles != null && roles.contains("INTERNAL")) return reject(exchange, 1003, "服务令牌不得通过公网网关访问");
        // 各服务独立验证原始 JWT；网关剥离不可信身份头，避免中文 HTTP 头编码问题。

        ServerHttpRequest mutated = request.mutate()
                .headers(headers -> {
                    headers.remove("X-User-Id");
                    headers.remove("X-Username");
                    headers.remove("X-Emp-No");
                    headers.remove("X-User-Name");
                    headers.remove("X-User-Roles");
                    headers.remove("X-Workshop");
                })
                .build();

        return chain.filter(exchange.mutate().request(mutated).build());
    }

    private boolean isWhiteList(String path) {
        for (String pattern : authProperties.getWhiteList()) {
            if (MATCHER.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }

    private Mono<Void> reject(ServerWebExchange exchange, int code, String msg) {
        ServerHttpResponse response = exchange.getResponse();
        response.setStatusCode(HttpStatus.OK);
        response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("msg", msg);
        body.put("data", null);
        body.put("ts", System.currentTimeMillis());
        try {
            byte[] bytes = JSON.writeValueAsBytes(body);
            DataBuffer buffer = response.bufferFactory().wrap(bytes);
            return response.writeWith(Mono.just(buffer));
        } catch (Exception e) {
            byte[] fallback = "{\"code\":1002,\"msg\":\"unauthorized\"}".getBytes(StandardCharsets.UTF_8);
            return response.writeWith(Mono.just(response.bufferFactory().wrap(fallback)));
        }
    }

    private String safe(String v) {
        return v == null ? "" : v;
    }

    private String str(Long v) {
        return v == null ? "" : String.valueOf(v);
    }

    @Override
    public int getOrder() {
        return -100;
    }
}
