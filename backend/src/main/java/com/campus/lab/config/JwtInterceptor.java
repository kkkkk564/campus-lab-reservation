package com.campus.lab.config;

import com.campus.lab.entity.User;
import com.campus.lab.repository.UserRepository;
import com.campus.lab.util.JwtUtil;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

/**
 * JWT 认证拦截器：校验 Authorization: Bearer <token>，
 * 将 userId / role / userName 注入请求属性。
 *
 * 拦截范围见 {@link WebConfig}：/api/** 全拦，只放行登录与注册两个接口。
 * 校验通过后把身份写进 request attribute（而不是 ThreadLocal）：
 * attribute 的生命周期与 request 绑定，请求结束自动消失，不需要 try/finally 清理；
 * ThreadLocal 在 Tomcat 线程池复用下忘了清理就会串号，把 A 的身份带给下一个请求。
 *
 * 每个请求都会按 subject（=userId）回查一次数据库：代价是一次主键查询，换来
 * 「停用/改角色/改密」立刻生效——不能只信令牌里的 claims。
 */
@Component
public class JwtInterceptor implements HandlerInterceptor {

    private final JwtUtil jwtUtil;
    private final UserRepository userRepository;

    public JwtInterceptor(JwtUtil jwtUtil, UserRepository userRepository) {
        this.jwtUtil = jwtUtil;
        this.userRepository = userRepository;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        String auth = request.getHeader("Authorization");
        // 没带令牌或格式不对（如漏了 "Bearer " 前缀）一律按未登录处理，不再往下走
        if (auth == null || !auth.startsWith("Bearer ")) {
            return reject(response);
        }
        try {
            Claims claims = jwtUtil.parse(auth.substring(7));
            Long userId = Long.valueOf(claims.getSubject());
            User user = userRepository.findById(userId).orElse(null);
            if (user == null || !Boolean.TRUE.equals(user.getActive())) {
                return reject(response);
            }
            // 令牌版本校验：改密 / 重置密码 / 角色变更后旧 token 立即失效
            int tokenVersion = claims.get("ver") instanceof Number n ? n.intValue() : 0;
            // 库里该列可为 NULL（历史数据），语义上等同 0，避免拆箱 NPE
            int currentVersion = user.getTokenVersion() == null ? 0 : user.getTokenVersion();
            if (tokenVersion != currentVersion) {
                return reject(response);
            }
            // role 取库里的值而不是 claims：令牌里的角色只是签发时的快照，过期即失真。
            // 改角色本身会让 token_version +1（旧令牌直接失效），这里再取库值属于双保险
            request.setAttribute("userId", user.getId());
            request.setAttribute("role", user.getRole());
            // 注意是「姓名」不是登录名 username，管理员审批记录、公告发布人都用这个展示
            request.setAttribute("userName", user.getName());
            return true;
        } catch (Exception e) {
            // 签名不匹配、已过期、格式损坏都在这里统一吞掉：对外只暴露「未登录」，不泄露失败原因
            return reject(response);
        }
    }

    /**
     * 直接写 401 响应体。
     * 这里手拼 JSON 而不用 Result：拦截器在 Controller 之前执行，抛出的异常不会进
     * {@code @RestControllerAdvice}，只能自己写；格式保持与 Result 一致，前端才能统一解析。
     */
    private boolean reject(HttpServletResponse response) throws IOException {
        response.setStatus(401);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write("{\"code\":401,\"msg\":\"未登录或登录已过期\",\"data\":null}");
        return false;
    }
}
