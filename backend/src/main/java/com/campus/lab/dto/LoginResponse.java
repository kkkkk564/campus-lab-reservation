package com.campus.lab.dto;

/**
 * 登录 / 注册 / 续签的统一响应体，由 AuthController#login、#register、#refresh 返回。
 *
 * <p>外层仍包在 {@code Result} 里，前端从 {@code data.token} 取令牌、{@code data.user} 取身份。</p>
 *
 * @param token JWT 原文（不含 "Bearer " 前缀），前端自行拼到 Authorization 头
 * @param user  当前登录人信息，前端存进 Pinia（frontend/src/store/auth.js）用于渲染角色菜单
 */
public record LoginResponse(String token, UserInfo user) {
}
