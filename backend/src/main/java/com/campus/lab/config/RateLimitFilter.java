package com.campus.lab.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 轻量按 IP 限流（固定 60 秒窗口），保护登录 / 注册 / 上传三个入口。
 *
 * 不引入 Bucket4j 等额外依赖：单实例校园系统用内存计数足够；若将来多实例部署，
 * 换成 Redis + Lua 原子计数即可（与本项目开题方向一致）。
 *
 * 配置：app.rate-limit.*（见 application.yml），可通过环境变量关闭或调整阈值。
 */
@Component
// 优先级贴近最高：在鉴权拦截器与业务逻辑之前就把超频请求掐掉，被拒的请求不再产生查库开销
@Order(Ordered.HIGHEST_PRECEDENCE + 20)
public class RateLimitFilter extends OncePerRequestFilter {

    /** 固定窗口长度：60 秒。窗口从该 key 的第一次请求开始计时，不滑动。 */
    private static final long WINDOW_MS = 60_000;

    /** 计数表超过这个规模就顺手清一次，防止被大量伪造 IP 撑爆内存。 */
    private static final int CLEANUP_THRESHOLD = 5_000;

    private final boolean enabled;
    private final int loginLimit;
    private final int registerLimit;
    private final int uploadLimit;

    /** key = URI|IP，value = 该窗口的计数；ConcurrentHashMap + compute 保证同一 key 原子自增。 */
    private final Map<String, Window> windows = new ConcurrentHashMap<>();

    /** 阈值来自 app.rate-limit.*，<=0 视为不限流（见 doFilterInternal 的判断）。 */
    public RateLimitFilter(@Value("${app.rate-limit.enabled:true}") boolean enabled,
                           @Value("${app.rate-limit.login-per-minute:30}") int loginLimit,
                           @Value("${app.rate-limit.register-per-minute:10}") int registerLimit,
                           @Value("${app.rate-limit.upload-per-minute:30}") int uploadLimit) {
        this.enabled = enabled;
        this.loginLimit = loginLimit;
        this.registerLimit = registerLimit;
        this.uploadLimit = uploadLimit;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        int limit = limitFor(request.getRequestURI());
        // 未开启、该接口不参与限流（limit=0）、或跨域预检都直接放行：
        // OPTIONS 必须放过，否则浏览器的预检先被 429，真正请求根本发不出去
        if (!enabled || limit <= 0 || "OPTIONS".equalsIgnoreCase(request.getMethod())) {
            filterChain.doFilter(request, response);
            return;
        }
        // key 里带 URI：各接口独立计数，登录被限流不会连带把上传也锁死
        String key = request.getRequestURI() + "|" + clientIp(request);
        if (!allow(key, limit)) {
            // 429 而非 403：语义是「慢一点」而不是「没权限」；Retry-After 告诉客户端 60 秒后再试
            response.setStatus(429);
            response.setHeader("Retry-After", "60");
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"code\":429,\"msg\":\"请求过于频繁，请稍后再试\",\"data\":null}");
            return;
        }
        filterChain.doFilter(request, response);
    }

    /** 只保护三个「可被暴力穷举或灌文件」的入口；返回 0 表示不限流。 */
    private int limitFor(String uri) {
        return switch (uri) {
            case "/api/auth/login" -> loginLimit;
            case "/api/auth/register" -> registerLimit;
            case "/api/uploads" -> uploadLimit;
            default -> 0;
        };
    }

    /**
     * 固定窗口计数：窗口内首次请求建窗口（count=1），之后自增，过期则重开窗口。
     * compute 是原子操作，并发请求不会丢计数。
     */
    private boolean allow(String key, int limit) {
        long now = System.currentTimeMillis();
        Window window = windows.compute(key, (k, old) -> {
            if (old == null || now - old.start >= WINDOW_MS) {
                return new Window(now);
            }
            old.count++;
            return old;
        });
        // 惰性清理：只在表变大时扫描，清掉两个窗口（120 秒）都没再访问的 key
        if (windows.size() > CLEANUP_THRESHOLD) {
            windows.entrySet().removeIf(e -> now - e.getValue().start >= 2 * WINDOW_MS);
        }
        // 新窗口的 count 已经是 1，所以「第 limit+1 次」才开始拒绝，即允许每分钟 limit 次
        return window.count <= limit;
    }

    /**
     * 取客户端 IP：优先 X-Forwarded-For 的第一段（反向代理/网关场景）。
     * 注意该头可被客户端伪造，只有部署在可信代理后面才有意义；直连公网时等同于自报家门，
     * 攻击者换头即可绕过——校园内网单实例场景可接受，上公网应改为取连接真实源地址。
     */
    private String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    /** 固定窗口计数；start 为窗口起点，count 为窗口内请求数。 */
    private static final class Window {
        private final long start;
        private int count;

        private Window(long start) {
            this.start = start;
            this.count = 1;
        }
    }
}
