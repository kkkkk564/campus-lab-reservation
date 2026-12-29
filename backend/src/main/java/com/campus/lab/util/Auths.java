package com.campus.lab.util;

import com.campus.lab.common.AuthException;
import jakarta.servlet.http.HttpServletRequest;

/**
 * 从请求属性中读取 JWT 拦截器注入的当前用户信息。
 *
 * Controller 取当前用户的唯一入口：不要在业务层再解析一次令牌，也不要把 userId 当参数从前端传
 * （那样任何人都能改成别人的 id）。属性由 {@link com.campus.lab.config.JwtInterceptor} 写入，
 * 因此只有 /api/** 下未被放行的接口才能安全调用——登录、注册这两个白名单接口里取到的会是 null。
 *
 * 这里不做判空：能走到 Controller 说明拦截器已经放行，null 代表代码把接口漏配到了白名单，
 * 属于开发期错误，宁可 NPE 暴露也不静默当成匿名用户。
 */
public final class Auths {

    /** 管理员：唯一拥有审批与各类管理权限的角色。 */
    public static final String ROLE_ADMIN = "ADMIN";
    /** 学生：可预约、报修；系统已移除 TEACHER，只剩这两种角色。 */
    public static final String ROLE_STUDENT = "STUDENT";

    /** 工具类禁止实例化。 */
    private Auths() {
    }

    /** 当前用户主键，来自令牌 sub。用于「只能操作自己的数据」这类归属校验。 */
    public static Long userId(HttpServletRequest request) {
        return (Long) request.getAttribute("userId");
    }

    /** 当前角色（取库里的最新值，非令牌里的 claim），取值只有 ADMIN / STUDENT。 */
    public static String role(HttpServletRequest request) {
        return (String) request.getAttribute("role");
    }

    /**
     * 当前用户姓名（sys_user.name），不是登录名 username。
     * 用于写入审批人 reviewed_by、公告发布人、报修人等「留痕」字段，展示给人看。
     */
    public static String userName(HttpServletRequest request) {
        return (String) request.getAttribute("userName");
    }

    /**
     * 管理员断言：非 ADMIN 直接抛 {@link AuthException}，由 GlobalExceptionHandler 转成 403。
     * 放在 Controller 入口而不是 Service 里，是为了让「这个接口谁能调」在路由层一眼可见。
     */
    public static void requireAdmin(HttpServletRequest request) {
        if (!ROLE_ADMIN.equals(role(request))) {
            throw new AuthException("无权限：该操作需要管理员角色");
        }
    }
}
