package com.campus.lab.service;

import com.campus.lab.repository.ReservationRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.HashSet;
import java.util.List;

/**
 * 孤儿附件清理：上传后预约没提交成功、或用户放弃提交，文件会留在磁盘上。
 * 这里定期扫描「未被任何预约引用 + 超过 24 小时」的文件并删除。
 *
 * 启动时也跑一次（ApplicationReadyEvent），补上「进程停机期间没人清理」的窗口；
 * 运行期间则每 6 小时扫一遍，避免垃圾长期堆积。
 * 24 小时的保留期用于避免误删「刚上传、正在填表」的文件。
 */
@Service
public class UploadCleanupService {

    private static final Logger log = LoggerFactory.getLogger(UploadCleanupService.class);

    private static final long ORPHAN_MAX_AGE_MS = 24L * 60 * 60 * 1000;

    private final FileStorageService fileStorageService;
    private final ReservationRepository reservationRepository;

    public UploadCleanupService(FileStorageService fileStorageService,
                                ReservationRepository reservationRepository) {
        this.fileStorageService = fileStorageService;
        this.reservationRepository = reservationRepository;
    }

    /**
     * 启动完成后跑一次。
     *
     * 用 {@link ApplicationReadyEvent} 而不是 {@code @PostConstruct}：
     * 后者执行时数据源 / MyBatis 未必就绪，查「被引用的 key」会直接失败；
     * 选 ApplicationReadyEvent 也保证不会拖慢启动过程本身（此时端口已可用）。
     */
    @EventListener(ApplicationReadyEvent.class)
    public void cleanupOnStartup() {
        runCleanup();
    }

    /**
     * 每 6 小时清理一次。
     *
     * {@code fixedDelay} 而非 {@code fixedRate}：从上一次执行「结束」开始计时，
     * 磁盘慢、文件多时不会叠跑出两个清理任务同时删文件。
     * {@code initialDelay} 10 分钟是为了错开启动时那次扫描，避免刚启动就扫两遍盘。
     * 定时生效的前提是启动类上的 {@code @EnableScheduling}（LabSystemApplication 已声明），
     * 没有它 {@code @Scheduled} 方法不会被调用，任务只剩启动时那一次。
     */
    @Scheduled(fixedDelay = 6L * 60 * 60 * 1000, initialDelay = 10L * 60 * 1000)
    public void scheduledCleanup() {
        runCleanup();
    }

    /**
     * 清理主体：先取「被任何预约引用的 key」全集，再交给 {@link FileStorageService} 做差集删除。
     *
     * 引用集合必须包含所有状态（含 CANCELLED / REJECTED）的预约——已驳回的预约
     * 仍需保留同意书备查，不能因为「不会再被批准」就把文件删掉。
     * 整个方法吞掉异常：清理是后台杂务，失败只记 warn，绝不能影响启动或业务请求。
     */
    private void runCleanup() {
        try {
            List<String> referenced = reservationRepository.findAllAttachmentKeys();
            int removed = fileStorageService.cleanupOrphans(new HashSet<>(referenced), ORPHAN_MAX_AGE_MS);
            if (removed > 0) {
                log.info("本次清理 {} 个未被引用的附件", removed);
            }
        } catch (Exception e) {
            // 清理失败不影响主流程，更不能阻断启动
            log.warn("清理孤儿附件失败", e);
        }
    }
}
