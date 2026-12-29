package com.campus.lab.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

/**
 * 统计缓存：大屏每 30 秒轮询一次，而 dashboard 要跑多组聚合查询。
 * 这里用 Caffeine 做 30 秒 TTL 的进程内缓存，既降低数据库压力，又避免数据过时太久。
 *
 * 所有会改变统计口径的动作（预约创建/取消/审批、实验室/设备/用户增删改）都会清空该缓存。
 */
@Configuration
@EnableCaching
public class CacheConfig {

    /**
     * 只声明一个名为 "stats" 的缓存：@Cacheable/@CacheEvict 都以这个名字引用，
     * 名字对不上（拼写错误）不会报错，只会静默不缓存，所以集中在这里定义。
     *
     * expireAfterWrite 从写入时刻起算，不因读而续期；maximumSize 只是防御上限，
     * 实际 key 只有 dashboard:<days> 寥寥几个（days 取值有限）。
     */
    @Bean
    public CacheManager cacheManager(@Value("${app.stats-cache-seconds:30}") long ttlSeconds) {
        CaffeineCacheManager manager = new CaffeineCacheManager("stats");
        manager.setCaffeine(Caffeine.newBuilder()
                // Math.max(1, ...)：TTL 配成 0 会被 Caffeine 当成非法参数
                .expireAfterWrite(Duration.ofSeconds(Math.max(1, ttlSeconds)))
                .maximumSize(16));
        return manager;
    }
}
