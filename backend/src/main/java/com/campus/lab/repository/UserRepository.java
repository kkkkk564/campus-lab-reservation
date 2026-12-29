package com.campus.lab.repository;

import com.campus.lab.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * 用户表访问入口。
 *
 * 没有自定义 SQL：查询都很简单，靠方法名派生即可。用户量在校园场景只有几百行，
 * 需要模糊搜索时服务层直接 findAll 后内存过滤（见 UserService#list），
 * 不要为这种规模去写 Specification。
 */
public interface UserRepository extends JpaRepository<User, Long> {

    /**
     * 按登录名查用户：登录校验、注册查重、新建账号查重都走它。
     * username 上有唯一索引，这里最多返回一条。
     */
    Optional<User> findByUsername(String username);

    /** 统计启用中的账号数，供监控大屏的「活跃用户」指标使用（active = true）。 */
    long countByActiveTrue();

    /**
     * 按姓名或登录名模糊搜索（忽略大小写）。
     * 注意：当前用户管理列表是在内存里过滤的，本方法暂未被调用，保留作为后续下推到 SQL 的备选。
     */
    List<User> findByNameContainingIgnoreCaseOrUsernameContainingIgnoreCase(String name, String username);
}
