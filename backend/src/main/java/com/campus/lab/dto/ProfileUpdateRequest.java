package com.campus.lab.dto;

import com.campus.lab.common.ValidationPatterns;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 个人中心自助修改联系方式。
 *
 * 只开放电话与邮箱两个字段：姓名、角色、院系属于身份信息，由管理员在「用户管理」中维护。
 * 若允许用户自行提交 role，等于把提权入口暴露在个人中心。
 *
 * <p>注意是全量语义（PUT）：没传或传空串的字段会被清空，而不是「保持原值」，
 * 所以前端每次都回填当前联系方式再提交。</p>
 */
public record ProfileUpdateRequest(

        /** 手机号，选填；没传或空串都会写空，非空时须匹配 11 位手机号正则（ValidationPatterns.PHONE）。 */
        @Pattern(regexp = ValidationPatterns.PHONE, message = "手机号格式不正确")
        String phone,

        /** 邮箱，选填；没传或空串都会写空。@Email 之外叠加含点域名正则，与注册 / 管理员建号同口径。 */
        @Email(message = "邮箱格式不正确")
        @Pattern(regexp = ValidationPatterns.EMAIL, message = "邮箱格式不正确")
        @Size(max = 100, message = "邮箱最长 100 个字符")
        String email) {
}
