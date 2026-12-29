package com.campus.lab.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * 系统用户（表 sys_user），学生与管理员共用一张表，靠 {@code role} 区分。
 *
 * 表结构由 Flyway（db/migration）维护，实体只做映射，故这里没有 @Table(indexes=...)；
 * username 的唯一约束来自 {@code @Column(unique = true)}（库里的 UK_51bvuy...）。
 * 删用户用 {@code active = false} 的逻辑停用，而不是物理删除——预约表有外键指向本表，
 * 且审批记录需要保留操作人信息。
 */
@Entity
@Table(name = "sys_user")
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 登录名，唯一、≤50 字符；创建后不可修改（用户管理接口不更新这一列）。 */
    @Column(nullable = false, unique = true, length = 50)
    private String username;

    /** 密码哈希（不是明文）：新数据为 BCrypt，历史数据可能是旧的 sha256(salt+raw) 格式。 */
    @Column(nullable = false)
    private String password;

    /** 真实姓名，≤50 字符；审批人、公告发布人等留痕字段展示的是它，不是登录名。 */
    @Column(nullable = false, length = 50)
    private String name;

    /** STUDENT / ADMIN */
    @Column(nullable = false, length = 20)
    private String role;

    /**
     * 令牌版本：修改密码 / 重置密码 / 角色或状态变更时自增，
     * JWT 中携带该版本号，拦截器比对不一致即视为失效（旧的登录态立即作废）。
     */
    private Integer tokenVersion = 0;

    /** 院系/班级，选填；用户列表的关键词搜索会匹配这一列。 */
    private String department;

    /** 手机号，选填；格式由 DTO 上的 @Pattern 校验，库里不设长度上限（varchar 255）。 */
    private String phone;

    /** 邮箱，选填；同样只在校验层约束格式。 */
    private String email;

    /** 是否启用：false 时登录被拒、已签发令牌也被拦截器判为无效（逻辑停用，不物理删除）。 */
    private Boolean active = true;

    /** 创建时间，由实体默认值写入（库里该列没有 DEFAULT，直接 INSERT 才会落库）。 */
    private LocalDateTime createdAt = LocalDateTime.now();

    public User() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getDepartment() {
        return department;
    }

    public void setDepartment(String department) {
        this.department = department;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public Boolean getActive() {
        return active;
    }

    public void setActive(Boolean active) {
        this.active = active;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public Integer getTokenVersion() {
        return tokenVersion;
    }

    public void setTokenVersion(Integer tokenVersion) {
        this.tokenVersion = tokenVersion;
    }
}
