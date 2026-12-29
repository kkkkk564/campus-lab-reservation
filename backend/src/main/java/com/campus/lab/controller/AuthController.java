package com.campus.lab.controller;

import com.campus.lab.common.Result;
import com.campus.lab.dto.LoginRequest;
import com.campus.lab.dto.LoginResponse;
import com.campus.lab.dto.PasswordChangeRequest;
import com.campus.lab.dto.ProfileUpdateRequest;
import com.campus.lab.dto.RegisterRequest;
import com.campus.lab.dto.UserInfo;
import com.campus.lab.service.AuthService;
import com.campus.lab.util.Auths;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证与「我的」相关接口，统一前缀 {@code /api/auth}，一律返回 {@code Result}。
 *
 * <p>权限：{@code /login}、{@code /register} 已在 WebConfig 中排除 JWT 校验，可匿名访问；
 * 其余接口都要求携带有效令牌。当前用户身份统一取自 {@code Auths.userId(request)}
 * （由 JwtInterceptor 校验令牌后写入 request attribute），请求体里没有 id 字段，
 * 因此不存在「改到别人」的入口。</p>
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    /**
     * 登录并签发令牌。
     *
     * <p>权限：匿名（不需要令牌）。参数为用户名 + 明文密码；账号被停用时同样拒绝，
     * 但「查无此人」与「密码错误」返回同一句提示，避免枚举用户名。
     * 返回 {@code LoginResponse{token, user}}；失败时由 GlobalExceptionHandler 转成
     * HTTP 400 + {@code Result.code=1}，msg 可直接展示。</p>
     */
    @PostMapping("/login")
    public Result<LoginResponse> login(@Valid @RequestBody LoginRequest req) {
        return Result.ok(authService.login(req));
    }

    /**
     * 自助注册（无需登录，已在 WebConfig 中排除 JWT 校验）。
     * 系统只有「学生 / 管理员」两种身份，注册一律创建学生账号，角色由服务端写死。
     */
    @PostMapping("/register")
    public Result<LoginResponse> register(@Valid @RequestBody RegisterRequest req) {
        return Result.ok(authService.register(req));
    }

    /**
     * 取当前登录人的最新资料。
     *
     * <p>权限：仅需登录。用户 id 取自令牌，返回的 {@code UserInfo} 不含密码哈希与 tokenVersion。
     * 前端在刷新页面、或管理员改过角色后用它同步本地身份。</p>
     */
    @GetMapping("/me")
    public Result<UserInfo> me(HttpServletRequest request) {
        return Result.ok(authService.me(Auths.userId(request)));
    }

    /**
     * 滑动续签：需要携带仍有效的令牌（未在 WebConfig 中排除，因此受 JwtInterceptor 校验）。
     * 用于「有操作就保持登录、闲置 10 分钟才登出」的会话策略。
     */
    @PostMapping("/refresh")
    public Result<LoginResponse> refresh(HttpServletRequest request) {
        return Result.ok(authService.refresh(Auths.userId(request)));
    }

    /**
     * 修改自己的登录密码。
     *
     * <p>权限：仅需登录，且必须携带正确的原密码（不匹配报「原密码错误」）。
     * 副作用：tokenVersion +1，改密后包括当前令牌在内的所有旧令牌立即失效，
     * 前端需要引导用户重新登录。返回 data 为 null，成功与否只看 {@code Result.code}。</p>
     */
    @PutMapping("/password")
    public Result<Void> changePassword(@Valid @RequestBody PasswordChangeRequest req,
                                       HttpServletRequest request) {
        authService.changePassword(Auths.userId(request), req);
        return Result.ok();
    }

    /** 个人中心：修改自己的联系方式（仅电话 / 邮箱）。 */
    @PutMapping("/profile")
    public Result<UserInfo> updateProfile(@Valid @RequestBody ProfileUpdateRequest req,
                                          HttpServletRequest request) {
        return Result.ok(authService.updateProfile(Auths.userId(request), req));
    }
}
