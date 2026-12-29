package com.campus.lab.dto;

import com.campus.lab.common.ValidationPatterns;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 管理员新建 / 修改用户请求。
 *
 * 电话与邮箱的校验口径刻意与注册（{@link RegisterRequest}）、个人中心
 * （{@link ProfileUpdateRequest}）保持一致 —— 三处共用 {@link ValidationPatterns}。
 * 此前这里唯一没做校验，导致「用户在个人中心改不了非法邮箱，管理员却能直接塞进去」
 * 的双标：同一份联系方式，两套口径。
 *
 * 两个正则都显式允许空串（{@code ^$|...}），因此手机号/邮箱仍为选填。
 */
public record UserSaveRequest(

        /** 登录名，最长 50（注册侧只有 20，此处放宽是为历史数据留余量）；新建时查重。 */
        @NotBlank(message = "用户名不能为空")
        @Size(max = 50, message = "用户名最长 50 个字符")
        String username,

        /** 初始密码，最长 32；新建时留空则服务端用默认密码 123456，修改用户时不生效。 */
        @Size(max = 32, message = "密码最长 32 个字符")
        String password,

        /** 真实姓名，最长 50（注册侧为 20）；若该用户是管理员，审批时会以此名署名。 */
        @NotBlank(message = "姓名不能为空")
        @Size(max = 50, message = "姓名最长 50 个字符")
        String name,

        /** 角色，必填；服务端只接受 STUDENT / ADMIN，其余值报「角色不合法」。 */
        @NotBlank(message = "角色不能为空")
        String role,

        /** 院系 / 班级，选填；与 user.department 列长对齐。 */
        @Size(max = 50, message = "院系/班级最长 50 个字符")
        String department,

        /** 手机号，选填；须为 1[3-9] 开头共 11 位（ValidationPatterns.PHONE）。 */
        @Pattern(regexp = ValidationPatterns.PHONE, message = "手机号格式不正确")
        String phone,

        /** 邮箱，选填；@Email 之外再叠加含点域名正则，与注册/个人中心同口径。 */
        @Email(message = "邮箱格式不正确")
        @Pattern(regexp = ValidationPatterns.EMAIL, message = "邮箱格式不正确")
        @Size(max = 100, message = "邮箱最长 100 个字符")
        String email,

        /** 启用状态：新建时 null 视为 true；修改时 null 表示不改，false 会把对方踢下线。 */
        Boolean active) {
}
