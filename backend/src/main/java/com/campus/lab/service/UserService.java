package com.campus.lab.service;

import com.campus.lab.common.BizException;
import com.campus.lab.dto.PageResult;
import com.campus.lab.dto.UserInfo;
import com.campus.lab.dto.UserSaveRequest;
import com.campus.lab.entity.User;
import com.campus.lab.repository.ReservationRepository;
import com.campus.lab.repository.UserRepository;
import com.campus.lab.util.Auths;
import com.campus.lab.util.PasswordUtil;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * 管理员侧的用户管理：检索分页、新建、修改、删除、重置密码。
 *
 * 依赖 {@link UserRepository} 与 {@link ReservationRepository}（删除前统计预约引用）。
 * 「必须是管理员」由 {@link com.campus.lab.controller.UserController} 用
 * {@code Auths.requireAdmin} 把关；本类只负责「操作者与目标账号是否同一人」这类业务规则。
 *
 * 关键约束：
 * <ul>
 *   <li>防自锁：管理员不能改自己的角色、不能停用自己、不能删除自己；</li>
 *   <li>令牌失效：角色 / 启用状态变化、重置密码都会自增 {@code token_version}，
 *       旧 JWT 立即不可用；</li>
 *   <li>删除守卫：名下有任何预约记录即拒绝，先保住外键而不是删出一堆悬挂数据；</li>
 *   <li>缓存：新建 / 修改 / 删除带 {@code @CacheEvict("stats")}（大屏「活跃用户数」取自本表），
 *       重置密码不改变统计口径，故不清缓存。</li>
 * </ul>
 */
@Service
public class UserService {

    private final UserRepository userRepository;
    private final ReservationRepository reservationRepository;

    public UserService(UserRepository userRepository, ReservationRepository reservationRepository) {
        this.userRepository = userRepository;
        this.reservationRepository = reservationRepository;
    }

    /**
     * 用户列表：角色精确匹配 + 关键词模糊匹配（姓名 / 用户名 / 院系），再内存分页。
     *
     * 为什么在 Java 层过滤：三个条件都是可选，且关键词要命中多列，数据量在校园场景只有几百行，
     * 拼动态 SQL / Specification 的复杂度不值得。{@link PageResult} 会自行把 page/size 夹到合法范围。
     * 注意：本方法不做显式排序，返回顺序取决于数据库（通常是主键序），前端不要依赖它。
     */
    public PageResult<UserInfo> list(String keyword, String role, int page, int size) {
        List<UserInfo> all = userRepository.findAll().stream()
                .filter(u -> role == null || role.isBlank() || role.equals(u.getRole()))
                .filter(u -> {
                    if (keyword == null || keyword.isBlank()) {
                        return true;
                    }
                    String k = keyword.trim().toLowerCase(Locale.ROOT);
                    return contains(u.getName(), k) || contains(u.getUsername(), k) || contains(u.getDepartment(), k);
                })
                .map(UserInfo::from)
                .collect(Collectors.toList());
        return PageResult.of(all, page, size);
    }

    /**
     * 管理员新建账号。
     *
     * 密码留空时落默认值 {@code 123456}（前端会提示「默认密码 123456」），仍走 BCrypt；
     * 角色必须显式给出且只允许 STUDENT / ADMIN，堵住「新建一个不存在的角色」；
     * active 缺省为 true。token_version 保持实体默认 0，新账号的令牌从 0 版开始。
     *
     * 副作用：写 sys_user；清空 stats 缓存（活跃用户数会变）。
     */
    @CacheEvict(cacheNames = "stats", allEntries = true)
    @Transactional
    public UserInfo create(UserSaveRequest req) {
        if (userRepository.findByUsername(req.username()).isPresent()) {
            throw new BizException("用户名已存在");
        }
        validateRole(req.role());
        User u = new User();
        u.setUsername(req.username());
        String pwd = req.password();
        u.setPassword(PasswordUtil.hash(pwd == null || pwd.isBlank() ? "123456" : pwd));
        u.setName(req.name());
        u.setRole(req.role());
        u.setDepartment(req.department());
        u.setPhone(req.phone());
        u.setEmail(req.email());
        u.setActive(req.active() == null || req.active());
        userRepository.insert(u);
        return UserInfo.from(u);
    }

    /**
     * 管理员修改他人（或自己）的资料。
     *
     * 第一道闸是防自锁：把自己降成学生、或把自己停用，会当场失去所有管理入口，
     * 而且没有别的账号能救回来（种子数据只有一个 admin）。
     *
     * 不可改的字段：username（登录名）与 password（走重置密码接口）——本方法不碰这两列，
     * 请求体里即便带了这两个字段也会被忽略，不存在「改个手机号顺手改掉别人登录名」的路径。
     *
     * 副作用：角色或启用状态真的发生变化时 token_version +1，让被降权/停用者的旧令牌立即失效；
     * 只改姓名、电话这类不影响鉴权的字段则不递增，避免用户被无故踢下线。
     */
    @CacheEvict(cacheNames = "stats", allEntries = true)
    @Transactional
    public UserInfo update(Long id, UserSaveRequest req, Long operatorId) {
        User u = userRepository.findById(id)
                .orElseThrow(() -> new BizException("用户不存在"));
        validateRole(req.role());
        // 自我保护：管理员不能把自己降权或停用，否则会当场失去管理入口
        if (id.equals(operatorId)) {
            if (!Auths.ROLE_ADMIN.equals(req.role())) {
                throw new BizException("不能修改自己的角色");
            }
            if (Boolean.FALSE.equals(req.active())) {
                throw new BizException("不能停用自己的账号");
            }
        }
        String oldRole = u.getRole();
        Boolean oldActive = u.getActive();
        u.setName(req.name());
        u.setRole(req.role());
        u.setDepartment(req.department());
        u.setPhone(req.phone());
        u.setEmail(req.email());
        if (req.active() != null) {
            // active 为 null 时保留原状态：避免「只改个手机号」的请求因字段缺失把账号停用
            u.setActive(req.active());
        }
        // 角色或启用状态变化时让旧令牌失效，避免被降权/停用的账号继续用旧 token 操作
        if (!java.util.Objects.equals(oldRole, u.getRole())
                || !java.util.Objects.equals(oldActive, u.getActive())) {
            u.setTokenVersion(versionOf(u) + 1);
        }
        userRepository.update(u);
        return UserInfo.from(u);
    }

    /**
     * 删除账号：先拦「删自己」→ 确认存在 → 统计预约引用 → 物理删除。
     *
     * 为什么有引用就整单拒绝，而不是级联删除：预约是审计记录（谁、何时、批给谁），
     * 跟着账号一起消失会让历史统计和审批记录出现空洞；顺带也避免了外键约束报 500。
     * 注意审批人 reviewedBy 存的是姓名字符串、没有外键，所以删账号不会影响历史审批展示。
     *
     * 副作用：真删 sys_user 行；清空 stats 缓存。
     */
    @CacheEvict(cacheNames = "stats", allEntries = true)
    @Transactional
    public void delete(Long id, Long operatorId) {
        if (id.equals(operatorId)) {
            throw new BizException("不能删除当前登录账号");
        }
        if (!userRepository.existsById(id)) {
            throw new BizException("用户不存在");
        }
        // 全量校验，防止删除后该用户的预约悬挂
        long resCount = reservationRepository.countByUserId(id);
        if (resCount > 0) {
            throw new BizException("该用户名下存在 " + resCount + " 条预约记录，不允许删除");
        }
        userRepository.deleteById(id);
    }

    /**
     * 管理员重置密码：直接置为 {@code 123456}（BCrypt 落库），并让旧令牌失效。
     *
     * 场景是「学生忘密码、管理员线下确认身份后救急」，因此不要求输入原密码；
     * 也正因如此必须自增 token_version——否则账号被盗时重置密码形同虚设。
     *
     * 副作用：写 sys_user；对方所有设备下次请求即 401，必须用新密码重新登录。
     * 不影响 stats 缓存（活跃用户数不因密码变化）。
     */
    @Transactional
    public void resetPassword(Long id) {
        User u = userRepository.findById(id)
                .orElseThrow(() -> new BizException("用户不存在"));
        u.setPassword(PasswordUtil.hash("123456"));
        // 重置密码后旧令牌失效，强制对方重新登录
        u.setTokenVersion(versionOf(u) + 1);
        userRepository.update(u);
    }

    private static int versionOf(User user) {
        return user.getTokenVersion() == null ? 0 : user.getTokenVersion();
    }

    private void validateRole(String role) {
        if (!Auths.ROLE_ADMIN.equals(role) && !Auths.ROLE_STUDENT.equals(role)) {
            throw new BizException("角色不合法，仅支持 STUDENT / ADMIN");
        }
    }

    private boolean contains(String value, String keyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(keyword);
    }
}
