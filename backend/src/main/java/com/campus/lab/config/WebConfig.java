package com.campus.lab.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Arrays;

/**
 * Web 层集中配置：JWT 拦截器的挂载范围 + CORS 白名单。
 *
 * 这里是「哪些接口需要登录」的唯一配置点。拦截器本身只负责校验，
 * 若新增免登录接口（如健康检查、公开公告），要在这里 exclude，而不是在拦截器里写 if。
 * CORS 与 JWT 相互独立：跨域预检 OPTIONS 不带 Authorization，必须由 CORS 处理掉。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final JwtInterceptor jwtInterceptor;

    /** 逗号分隔的前端来源；默认只放行本地 Vite，避免线上把 CORS 开成 * */
    @Value("${app.cors.allowed-origins:http://127.0.0.1:5173,http://localhost:5173}")
    private String allowedOrigins;

    /** 拦截器以构造器注入，保证其依赖（JwtUtil / UserRepository）在容器启动时即校验完毕。 */
    public WebConfig(JwtInterceptor jwtInterceptor) {
        this.jwtInterceptor = jwtInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(jwtInterceptor)
                .addPathPatterns("/api/**")
                // 登录与自助注册必须放行：注册若也要令牌，新用户将无从注册
                .excludePathPatterns("/api/auth/login", "/api/auth/register");
    }

    /**
     * CORS：只对 /api/** 生效，来源按配置逐个列出（不能写 *，因为允许携带凭证）。
     * 开发时前端走 Vite 代理其实同源、用不到这段；它是给「前端直连 8080」和部署后独立域名准备的。
     */
    @Override
    public void addCorsMappings(CorsRegistry registry) {
        // 手工 split + trim：@Value 注入的是整串，直接用会把 "a, b" 里的空格带进 origin 比对
        String[] origins = Arrays.stream(allowedOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
        registry.addMapping("/api/**")
                .allowedOrigins(origins)
                .allowedMethods("GET", "POST", "PUT", "DELETE", "OPTIONS")
                .allowedHeaders("*")
                .allowCredentials(true);
    }
}
