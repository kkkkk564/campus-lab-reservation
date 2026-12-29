package com.campus.lab.dto;

import com.campus.lab.common.ValidationPatterns;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 自助注册请求。
 *
 * 系统只有「学生 / 管理员」两种身份，自助注册一律创建学生账号，因此这里没有 role 字段；
 * 管理员账号必须由现管理员在「用户管理」中创建。客户端即便额外传 role 也不会被读取。
 *
 * 电话与邮箱为选填：留空放行，一旦填写则校验格式（正则里用 ^$ 显式允许空串）。
 */
public record RegisterRequest(

        /** 登录用户名，3~20 位；前端 RegisterView 的 username 规则与此同值（3~20）。 */
        @NotBlank(message = "用户名不能为空")
        @Size(min = 3, max = 20, message = "用户名长度需为 3~20 个字符")
        String username,

        /** 明文密码，6~32 位，落库前由 PasswordUtil 转 BCrypt；前端同值（6~32）。 */
        @NotBlank(message = "密码不能为空")
        @Size(min = 6, max = 32, message = "密码长度需为 6~32 个字符")
        String password,

        /** 真实姓名，用于列表与审批页展示申请人；前端同值（最长 20）。 */
        @NotBlank(message = "姓名不能为空")
        @Size(max = 20, message = "姓名最长 20 个字符")
        String name,

        /** 院系 / 部门，选填；与 user.department 列长 50 对齐，前端同值。 */
        @Size(max = 50, message = "院系/部门最长 50 个字符")
        String department,

        /** 手机号，选填；填写时须为 1[3-9] 开头共 11 位，正则见 ValidationPatterns.PHONE。 */
        @Pattern(regexp = ValidationPatterns.PHONE, message = "手机号格式不正确")
        String phone,

        /** 邮箱，选填；@Email 会放行 a@b 这类无点域名，故叠加 EMAIL 正则与前端口径对齐。 */
        @Email(message = "邮箱格式不正确")
        @Pattern(regexp = ValidationPatterns.EMAIL, message = "邮箱格式不正确")
        @Size(max = 100, message = "邮箱最长 100 个字符")
        String email) {
}
