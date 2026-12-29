package com.campus.lab.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 自助修改密码请求体，对应 {@code PUT /api/auth/password}（AuthController#changePassword）。
 *
 * <p>只能改自己的密码：用户 id 取自令牌，请求体里没有 id 字段。
 * 改密成功后 tokenVersion +1，其它设备上的旧令牌立即失效。</p>
 */
public record PasswordChangeRequest(

        /** 当前密码明文，用于确认是本人操作；与服务端 BCrypt 哈希比对，不匹配报「原密码错误」。 */
        @NotBlank(message = "原密码不能为空")
        String oldPassword,

        /** 新密码明文，6~32 位（与注册同口径）；前端 ProfileView 仅限了 maxlength=32，下限由服务端把关。 */
        @NotBlank(message = "新密码不能为空")
        @Size(min = 6, max = 32, message = "新密码长度需为 6-32 位")
        String newPassword) {
}
