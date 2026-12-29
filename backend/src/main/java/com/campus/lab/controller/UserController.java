package com.campus.lab.controller;

import com.campus.lab.common.Result;
import com.campus.lab.dto.PageResult;
import com.campus.lab.dto.UserInfo;
import com.campus.lab.dto.UserSaveRequest;
import com.campus.lab.service.UserService;
import com.campus.lab.util.Auths;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 用户管理接口，统一前缀 {@code /api/users}，<b>全部要求管理员</b>
 * （每个方法首行都调 {@code Auths.requireAdmin}，非管理员得到 HTTP 403）。
 *
 * <p>这里是创建 ADMIN 账号的唯一入口：自助注册固定为 STUDENT，因此提权只能由现管理员操作。
 * 涉及自身的操作有额外保护（不能改自己的角色、不能停用或删除自己）。</p>
 */
@RestController
@RequestMapping("/api/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    /**
     * 用户分页列表。
     *
     * <p>权限：管理员。keyword 在 Java 层对姓名 / 登录名 / 院系做不区分大小写的包含匹配，
     * role 为全等匹配（STUDENT / ADMIN）；两者都省略时返回全部用户。
     * 未显式排序，沿用仓库 findAll 的顺序，再切片分页（page 从 1 起，size 默认 10 / 上限 100）。
     * 返回的 {@code UserInfo} 不含密码哈希。</p>
     */
    @GetMapping
    public Result<PageResult<UserInfo>> list(@RequestParam(required = false) String keyword,
                                             @RequestParam(required = false) String role,
                                             @RequestParam(defaultValue = "1") int page,
                                             @RequestParam(defaultValue = "10") int size,
                                             HttpServletRequest request) {
        Auths.requireAdmin(request);
        return Result.ok(userService.list(keyword, role, page, size));
    }

    /**
     * 新建用户（这是创建管理员账号的唯一途径）。
     *
     * <p>权限：管理员。用户名重复会报错；role 只接受 STUDENT / ADMIN；
     * password 留空时使用默认密码 123456（属于弱口令，建号后应提示对方尽快自行修改）；
     * active 省略视为启用。返回落库后的 {@code UserInfo}。</p>
     */
    @PostMapping
    public Result<UserInfo> create(@Valid @RequestBody UserSaveRequest req, HttpServletRequest request) {
        Auths.requireAdmin(request);
        return Result.ok(userService.create(req));
    }

    /**
     * 修改用户资料 / 角色 / 启用状态。
     *
     * <p>权限：管理员。两条自我保护：不能把自己的角色改成非 ADMIN、不能把自己停用
     * （否则会立刻失去管理入口）；这两条由 UserService 依据 operatorId 判断。
     * 请求体里的 password 在此接口被忽略，改密请走「重置密码」。</p>
     *
     * <p>副作用：角色或启用状态发生变化时 tokenVersion +1，对方手上的旧令牌立即失效，
     * 降权 / 停用当场生效，不必等令牌自然过期。</p>
     */
    @PutMapping("/{id}")
    public Result<UserInfo> update(@PathVariable Long id, @Valid @RequestBody UserSaveRequest req,
                                   HttpServletRequest request) {
        Auths.requireAdmin(request);
        return Result.ok(userService.update(id, req, Auths.userId(request)));
    }

    /**
     * 删除用户。
     *
     * <p>权限：管理员。不能删除当前登录账号；名下存在任何预约记录时也会被拒
     * （提示具体条数），否则预约会悬挂在已删除的用户上。物理删除、不可恢复。</p>
     */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id, HttpServletRequest request) {
        Auths.requireAdmin(request);
        userService.delete(id, Auths.userId(request));
        return Result.ok();
    }

    /**
     * 重置指定用户的密码为 123456。
     *
     * <p>权限：管理员。不需要提供原密码（这是「忘记密码」的兜底通道）。
     * 关键副作用：tokenVersion +1，该用户在所有设备上的旧令牌立即失效，被强制重新登录——
     * 否则密码泄露后旧令牌仍能继续操作到自然过期。返回值只有成功与否，不回传新密码。</p>
     */
    @PutMapping("/{id}/reset-password")
    public Result<Void> resetPassword(@PathVariable Long id, HttpServletRequest request) {
        Auths.requireAdmin(request);
        userService.resetPassword(id);
        return Result.ok();
    }
}
