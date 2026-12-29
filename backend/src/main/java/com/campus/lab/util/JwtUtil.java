package com.campus.lab.util;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 的签发与解析，项目里唯一的令牌出入口。
 *
 * 载荷只有四个字段：sub=userId、username、role、ver（令牌版本）。
 * 有效期默认 10 分钟（jwt.expire-minutes），配套「滑动续签」——前端带着仍有效的令牌
 * 调 /api/auth/refresh 换一张新票，所以短有效期不会让正常用户频繁掉线。
 *
 * ver 是「强制下线」的开关：改密/重置密码/改角色/停用时 sys_user.token_version 自增，
 * 拦截器比对不上就判定令牌失效，无需维护黑名单。
 */
@Component
public class JwtUtil {

    /** HMAC-SHA256 签名密钥，由 jwt.secret 派生；同一密钥才能验签，换密钥等于让所有旧令牌失效。 */
    private final SecretKey key;
    /** 有效期（毫秒），构造时就把「分钟」换算好，避免每次签发都算一遍。 */
    private final long expireMillis;

    /**
     * 密钥要求至少 256 bit（32 字节），否则 jjwt 会抛 WeakKeyException 导致启动失败——
     * 这是刻意保留的失败：弱密钥签出来的令牌等同于没有签名。
     */
    public JwtUtil(@Value("${jwt.secret}") String secret,
                   @Value("${jwt.expire-minutes:10}") long expireMinutes) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expireMillis = expireMinutes * 60_000L;
    }

    /**
     * 签发令牌。userId 放 sub（标准字段），其余作为自定义 claim。
     *
     * tokenVersion 由调用方从库里读当前值传入，保证「刚改完密码」签出的令牌就是新版本。
     * role 同时写进 claim 只是为了排查方便，鉴权时以库里的值为准（见 JwtInterceptor）。
     */
    public String generate(Long userId, String username, String role, int tokenVersion) {
        Date now = new Date();
        return Jwts.builder()
                .setSubject(String.valueOf(userId))
                .claim("username", username)
                .claim("role", role)
                .claim("ver", tokenVersion)
                .setIssuedAt(now)
                .setExpiration(new Date(now.getTime() + expireMillis))
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
    }

    /**
     * 解析并验签，失败一律抛异常（过期、签名不符、结构损坏），由调用方转成 401。
     *
     * 验签与 exp 校验都由 {@code parseClaimsJws} 完成：它先按 HMAC 校验签名，
     * 再检查 exp / nbf，任一不通过就抛（ExpiredJwtException / SignatureException 等）。
     * 因此调用方不需要（也不应该）自己再判断一次是否过期。
     *
     * 未显式设置 allowedClockSkew：jjwt 默认容忍 0 秒偏差，因此签发端与校验端
     * 系统时间必须基本一致；单机部署（同一台机器）不存在这个问题，
     * 将来若多节点部署，应在这里统一放开几十秒时钟偏差，而不是各节点改系统时间。
     */
    public Claims parse(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(key)
                .build()
                .parseClaimsJws(token)
                .getBody();
    }
}
