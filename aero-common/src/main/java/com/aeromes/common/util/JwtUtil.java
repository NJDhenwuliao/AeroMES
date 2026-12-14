package com.aeromes.common.util;

import com.aeromes.common.context.LoginUser;
import com.auth0.jwt.JWT;
import com.auth0.jwt.JWTVerifier;
import com.auth0.jwt.algorithms.Algorithm;
import com.auth0.jwt.exceptions.JWTVerificationException;
import com.auth0.jwt.interfaces.DecodedJWT;

import java.util.Date;
import java.util.List;
import java.util.UUID;

/**
 * JWT 工具
 * <p>
 * 签发端（order 服务的认证接口）与校验端（网关）共用同一密钥，
 * 密钥通过配置项 aero.jwt.secret 注入，不写死在代码里。
 */
public final class JwtUtil {

    /** JWT 里的自定义 claim 名 */
    public static final String CLAIM_USER_ID = "uid";
    public static final String CLAIM_USERNAME = "uname";
    public static final String CLAIM_EMP_NO = "empNo";
    public static final String CLAIM_EMP_NAME = "empName";
    public static final String CLAIM_ROLES = "roles";
    public static final String CLAIM_WORKSHOP = "workshop";

    private JwtUtil() {
    }

    /**
     * 签发 token
     *
     * @param user      登录用户
     * @param secret    密钥
     * @param expireSec 有效期（秒）
     */
    public static String sign(LoginUser user, String secret, long expireSec) {
        Date now = new Date();
        Date exp = new Date(now.getTime() + expireSec * 1000L);
        return JWT.create()
                .withJWTId(UUID.randomUUID().toString().replace("-", ""))
                .withClaim(CLAIM_USER_ID, user.getUserId())
                .withClaim(CLAIM_USERNAME, user.getUsername())
                .withClaim(CLAIM_EMP_NO, user.getEmpNo())
                .withClaim(CLAIM_EMP_NAME, user.getEmpName())
                .withClaim(CLAIM_ROLES, user.getRoles() == null ? List.of() : user.getRoles())
                .withClaim(CLAIM_WORKSHOP, user.getWorkshop())
                .withIssuedAt(now)
                .withExpiresAt(exp)
                .sign(Algorithm.HMAC256(secret));
    }

    /** 校验并解码，失败抛 JWTVerificationException */
    public static DecodedJWT verify(String token, String secret) {
        JWTVerifier verifier = JWT.require(Algorithm.HMAC256(secret)).build();
        return verifier.verify(token);
    }

    /** 从 token 还原登录用户，失败返回 null */
    public static LoginUser parse(String token, String secret) {
        try {
            DecodedJWT jwt = verify(token, secret);
            LoginUser user = new LoginUser();
            user.setUserId(jwt.getClaim(CLAIM_USER_ID).asLong());
            user.setUsername(jwt.getClaim(CLAIM_USERNAME).asString());
            user.setEmpNo(jwt.getClaim(CLAIM_EMP_NO).asString());
            user.setEmpName(jwt.getClaim(CLAIM_EMP_NAME).asString());
            user.setRoles(jwt.getClaim(CLAIM_ROLES).asList(String.class));
            user.setWorkshop(jwt.getClaim(CLAIM_WORKSHOP).asString());
            return user;
        } catch (JWTVerificationException e) {
            return null;
        }
    }

    /** 取 jti（token 唯一标识，用于黑名单） */
    public static String getJti(String token, String secret) {
        try {
            return verify(token, secret).getId();
        } catch (JWTVerificationException e) {
            return null;
        }
    }

    /** 去掉 Bearer 前缀 */
    public static String stripPrefix(String header) {
        if (header == null) {
            return null;
        }
        if (header.startsWith("Bearer ")) {
            return header.substring(7);
        }
        return header;
    }
}
