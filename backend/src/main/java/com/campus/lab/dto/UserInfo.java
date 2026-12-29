package com.campus.lab.dto;

import com.campus.lab.entity.User;

import java.time.LocalDateTime;

/**
 * 对外暴露的用户视图，用于登录响应、{@code GET /api/auth/me}、
 * 个人中心改资料返回，以及管理员「用户管理」列表（{@code GET /api/users}）。
 *
 * <p>刻意不含 password 与 tokenVersion：密码哈希绝不出口，令牌版本号属于内部失效机制。</p>
 *
 * @param id         用户主键，令牌 subject 用的就是它
 * @param username   登录名，全局唯一，管理员创建时校验重名
 * @param name       真实姓名；若该用户是管理员，审批时其姓名会写入预约的 reviewedBy
 * @param role       角色，仅 STUDENT / ADMIN 两种，前端据此控制菜单与按钮
 * @param department 院系 / 班级，选填
 * @param phone      手机号，选填；空串在入库前已被归一化为 null
 * @param email      邮箱，选填；同上
 * @param active     是否启用；false 的账号登录直接被拒，已签发的令牌也过不了 JwtInterceptor
 * @param createdAt  创建时间，仅展示用
 */
public record UserInfo(Long id, String username, String name, String role, String department,
                       String phone, String email, Boolean active, LocalDateTime createdAt) {

    /** 实体 → DTO 的唯一转换入口，字段一一对应，除空值外不做加工。 */
    public static UserInfo from(User u) {
        return new UserInfo(u.getId(), u.getUsername(), u.getName(), u.getRole(), u.getDepartment(),
                u.getPhone(), u.getEmail(), u.getActive(), u.getCreatedAt());
    }
}
