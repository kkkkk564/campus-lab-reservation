package com.campus.lab.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 登录请求体，对应 {@code POST /api/auth/login}（AuthController#login，免登录接口）。
 *
 * <p>两项都只判空、不判长度或格式：登录只做「查无此人 / 密码不符」的统一失败提示，
 * 避免在校验层泄露「用户名是否存在」。前端 LoginView 同样只要求必填。</p>
 */
public record LoginRequest(

        /** 登录用户名（user.username，唯一）。服务端按原样查询，未做 trim。 */
        @NotBlank(message = "用户名不能为空")
        String username,

        /** 明文密码，服务端用 BCrypt 校验；最小/最大长度留给注册与改密，登录不再校验。 */
        @NotBlank(message = "密码不能为空")
        String password) {
}
