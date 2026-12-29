package com.campus.lab;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 应用启动类。
 *
 * <p>{@code @EnableScheduling} 不是可有可无的：{@code UploadCleanupService} 依赖
 * {@code @Scheduled} 每 6 小时清理孤儿附件，去掉这个注解定时任务会**静默不执行**
 * ——不报错、不告警，只是 uploads 目录里的垃圾文件越积越多。
 *
 * <p>启动阶段有三个隐含顺序，排查问题时值得记住：
 * <ol>
 *   <li>Flyway 先按 {@code db/migration} 建表或建 baseline，Hibernate 只做结构校验
 *       （{@code ddl-auto=validate}），不会自己改表；</li>
 *   <li>{@code DataSeeder} 是 CommandLineRunner，容器就绪后按「用户表是否为空」决定是否写种子数据，
 *       因此清空某张业务表不会触发重新种子；</li>
 *   <li>上传目录的创建与孤儿清理在应用就绪事件之后，早于第一次文件上传请求。</li>
 * </ol>
 */
@SpringBootApplication
@EnableScheduling
public class LabSystemApplication {

    /** 入口。端口/绑定地址建议用 {@code --server.port} / {@code --server.address} 显式传入，避免被环境变量覆盖。 */
    public static void main(String[] args) {
        SpringApplication.run(LabSystemApplication.class, args);
    }
}
