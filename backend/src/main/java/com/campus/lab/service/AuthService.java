package com.campus.lab.service;

import com.campus.lab.common.BizException;
import com.campus.lab.dto.LoginRequest;
import com.campus.lab.dto.LoginResponse;
import com.campus.lab.dto.PasswordChangeRequest;
import com.campus.lab.dto.ProfileUpdateRequest;
import com.campus.lab.dto.RegisterRequest;
import com.campus.lab.dto.UserInfo;
import com.campus.lab.entity.User;
import com.campus.lab.repository.UserRepository;
import com.campus.lab.util.Auths;
import com.campus.lab.util.JwtUtil;
import com.campus.lab.util.PasswordUtil;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 认证与自助账号维护：登录、注册、令牌续签、改密、改个人资料。
 *
 * 依赖 {@link UserRepository}（账号读写）与 {@link JwtUtil}（签发 JWT）；
 * 密码算法细节全部交给 {@link PasswordUtil}，本类不直接接触哈希格式。
 *
 * 关键约束：
 * <ul>
 *   <li>JWT 携带 {@code sys_user.token_version}（声明名 {@code ver}），拦截器逐请求比对；
 *       改密 / 管理员重置密码 / 改角色 / 停用都会自增它，旧令牌立刻被拒（401）；</li>
 *   <li>只有真正写库的方法加 {@code @Transactional}（login 的重哈希、register、改密、改资料），
 *       纯读与续签不加事务，避免一次查询也占用连接；</li>
 *   <li>本类不影响任何统计口径，因此没有 {@code @CacheEvict}。</li>
 * </ul>
 */
@Service
public class AuthService {

    private final UserRepository userRepository;
    private final JwtUtil jwtUtil;

    public AuthService(UserRepository userRepository, JwtUtil jwtUtil) {
        this.userRepository = userRepository;
        this.jwtUtil = jwtUtil;
    }

    /**
     * 账号密码登录，成功后签发令牌并回填用户信息。
     *
     * 校验顺序：账号存在 → 未被停用 → 密码正确。账号不存在与密码错误刻意共用同一句提示，
     * 避免攻击者用错误文案枚举出哪些用户名已注册。
     *
     * 副作用：命中旧 SHA-256 哈希时，会用本次提交的明文重新以 BCrypt 写回（静默升级）。
     * 必须升级的理由：旧格式盐与摘要都可离线高速穷举，而 BCrypt 自带随机盐且可调工作因子；
     * 若不在登录成功这一刻升级，库里就会长期同时存在弱哈希账号。
     * 升级与令牌签发在同一个事务里，登录失败不会写库。
     */
    @Transactional
    public LoginResponse login(LoginRequest req) {
        User user = userRepository.findByUsername(req.username())
                .orElseThrow(() -> new BizException("用户名或密码错误"));
        if (!Boolean.TRUE.equals(user.getActive())) {
            throw new BizException("账号已被停用，请联系管理员");
        }
        if (!PasswordUtil.verify(req.password(), user.getPassword())) {
            throw new BizException("用户名或密码错误");
        }
        // 旧 SHA-256 哈希在登录成功后静默升级为 BCrypt，用户无感知
        // 只在密码校验通过之后才升级：否则等于把任意提交的密码写成新哈希
        if (PasswordUtil.needsUpgrade(user.getPassword())) {
            user.setPassword(PasswordUtil.hash(req.password()));
            userRepository.update(user);
        }
        String token = jwtUtil.generate(user.getId(), user.getUsername(), user.getRole(), versionOf(user));
        return new LoginResponse(token, UserInfo.from(user));
    }

    /**
     * 自助注册：系统只保留「学生 / 管理员」两种身份，自助注册一律创建学生账号，
     * 管理员账号只能由现管理员在「用户管理」中创建。
     *
     * 角色由服务端写死，不读取任何客户端传参——即便请求里塞了 role=ADMIN 也无效；
     * 注册成功后直接签发令牌，省去再登录一次。
     */
    @Transactional
    public LoginResponse register(RegisterRequest req) {
        String username = req.username().trim();
        if (userRepository.findByUsername(username).isPresent()) {
            throw new BizException("用户名已存在");
        }
        User user = new User();
        user.setUsername(username);
        user.setPassword(PasswordUtil.hash(req.password()));
        user.setName(req.name().trim());
        user.setRole(Auths.ROLE_STUDENT);
        user.setDepartment(blankToNull(req.department()));
        user.setPhone(blankToNull(req.phone()));
        user.setEmail(blankToNull(req.email()));
        user.setActive(true);
        userRepository.insert(user);
        String token = jwtUtil.generate(user.getId(), user.getUsername(), user.getRole(), versionOf(user));
        return new LoginResponse(token, UserInfo.from(user));
    }

    /** 按令牌里的用户 id 读库返回最新资料：姓名 / 角色 / 状态以库为准，不用令牌里的旧值。 */
    public UserInfo me(Long userId) {
        return UserInfo.from(userRepository.findById(userId)
                .orElseThrow(() -> new BizException("用户不存在")));
    }

    /**
     * 滑动续签：凭当前仍有效的令牌换取一个新的完整有效期令牌。
     *
     * 之所以重新读库（而不是直接复用旧令牌里的 role/username），是为了让
     * 「已改角色」「已停用」的账号无法靠旧令牌一直续命；令牌本身仍受拦截器
     * 校验，因此过期后无法续签，滑动窗口不会无限延长会话寿命。
     *
     * 副作用：无（只读库 + 签发新令牌），不重置 token_version，也不需要事务。
     * 令牌有效期见 {@code jwt.expire-minutes}（默认 10 分钟），前端在空闲期间定时调用本接口续期。
     */
    public LoginResponse refresh(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BizException("用户不存在"));
        // 签名 / 过期 / 版本号已由 JwtInterceptor 放行过一次，这里只需再防「刚被停用」的账号续命
        if (!Boolean.TRUE.equals(user.getActive())) {
            throw new BizException("账号已被停用，请联系管理员");
        }
        String token = jwtUtil.generate(user.getId(), user.getUsername(), user.getRole(), versionOf(user));
        return new LoginResponse(token, UserInfo.from(user));
    }

    /**
     * 修改自己的密码：校验原密码 → 落 BCrypt 新哈希 → token_version +1。
     *
     * 为什么改密要让旧令牌失效：密码可能已泄露，若旧 token 还能用到自然过期，
     * 「改密」就只是心理安慰。代价是本次请求携带的令牌也一并作废，
     * 前端收到成功响应后必须清掉本地 token 重新登录，否则下一次请求直接 401。
     *
     * 副作用：写 sys_user，自增 token_version；不校验新旧密码是否相同。
     */
    @Transactional
    public void changePassword(Long userId, PasswordChangeRequest req) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BizException("用户不存在"));
        if (!PasswordUtil.verify(req.oldPassword(), user.getPassword())) {
            throw new BizException("原密码错误");
        }
        user.setPassword(PasswordUtil.hash(req.newPassword()));
        // 旧令牌立即作废：改密后要求所有设备重新登录，避免密码泄露后旧 token 继续可用
        user.setTokenVersion(versionOf(user) + 1);
        userRepository.update(user);
    }

    /**
     * 个人中心：修改自己的联系方式（电话 / 邮箱）。
     *
     * 只开放这两个字段——姓名、角色、院系属于身份信息，由管理员在「用户管理」中维护；
     * 若让用户能提交 role，个人中心就成了提权入口。用户 id 来自令牌，改不到别人。
     *
     * 副作用：只更新 phone / email 两列；不递增 token_version，所以改完无需重新登录。
     */
    @Transactional
    public UserInfo updateProfile(Long userId, ProfileUpdateRequest req) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BizException("用户不存在"));
        // 空串统一存 null：前端「清空输入框」与「从未填写」在库里应表现为同一种状态
        user.setPhone(blankToNull(req.phone()));
        user.setEmail(blankToNull(req.email()));
        userRepository.update(user);
        return UserInfo.from(user);
    }

    /** 去掉首尾空白；空串归为 null，避免库里存入 ""（与「未填写」语义保持一致）。 */
    private String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /** 旧数据 token_version 可能为 NULL，统一按 0 处理。 */
    private static int versionOf(User user) {
        return user.getTokenVersion() == null ? 0 : user.getTokenVersion();
    }
}
