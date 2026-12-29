package com.campus.lab.repository;

import com.campus.lab.entity.Reservation;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * 预约表访问入口，同时承担「时段占用」的并发控制。
 *
 * 两类查询要分清：
 * <ul>
 *   <li>普通读（列表、统计、时刻表）——不加锁，走 idx_reservation_* 索引；</li>
 *   <li>加锁读（findByIdForUpdate / findActiveByLabAndDateForUpdate）——只在写事务里用，
 *       必须与 LabRepository#findByIdForUpdate 配合，且保持「先 lab 后 reservation」的顺序。</li>
 * </ul>
 *
 * 列表接口目前是全量查出后内存过滤 + 内存分页（数据量为校园规模，且要按「派生的已完成」筛选），
 * 因此下面几个 find...OrderBy... 方法没有分页参数，这是有意为之，不要误以为漏了。
 * 排序里对 startTime 用字符串比较：值都是定长 "HH:mm"，字典序恰好等于时间序。
 *
 * 另外：这里没有任何 @Modifying 批量更新/删除。预约状态一律走实体 setter + save，
 * 好处是状态变更与 reviewedBy / reviewedAt 等审计字段、以及服务方法上的 @CacheEvict
 * 始终在同一条调用链上，不会出现「SQL 直接改了库、缓存没清」的情况。
 */
public interface ReservationRepository extends JpaRepository<Reservation, Long> {

    /**
     * 某实验室某日的指定状态预约（调用方固定传 PENDING + APPROVED）。
     * 对应「时刻表」与实验室实时状态引擎，走 idx_reservation_lab_date_status。
     */
    List<Reservation> findByLabIdAndDateAndStatusIn(Long labId, LocalDate date, Collection<String> statuses);

    /**
     * 批量读取多个实验室某日的有效预约：一次查询同时支撑「今日预约数」与实验室实时状态引擎，
     * 替代「每实验室各查一次」的 N+1。
     */
    List<Reservation> findByLabIdInAndDateAndStatusIn(Collection<Long> labIds, LocalDate date,
                                                     Collection<String> statuses);

    /**
     * 某实验室某日的全部预约（不限状态），按 id 升序。
     * 注意：当前代码里没有调用方，保留作为按时间线排查占用情况的手段。
     */
    List<Reservation> findByLabIdAndDateOrderByIdAsc(Long labId, LocalDate date);

    /** 某实验室今天及以后的有效预约，用于「缩小容量」时校验是否会超员。 */
    List<Reservation> findByLabIdAndDateGreaterThanEqualAndStatusIn(Long labId, LocalDate date,
                                                                   Collection<String> statuses);

    /** 周预约表：某实验室一段日期区间内的有效预约（含起止日）。 */
    List<Reservation> findByLabIdAndDateBetweenAndStatusIn(Long labId, LocalDate start, LocalDate end,
                                                           Collection<String> statuses);

    /** 「我的预约」：按日期倒序（同一天再按开始时间倒序），由服务层再做状态/日期过滤与分页。 */
    List<Reservation> findByUserIdOrderByDateDescStartTimeDesc(Long userId);

    /** 管理员视图：全量预约，排序口径与学生侧一致。 */
    List<Reservation> findAllByOrderByDateDescStartTimeDesc();

    /** 大屏趋势/区间统计：按日期升序取一段区间（含起止日）。 */
    List<Reservation> findByDateBetweenOrderByDateAsc(LocalDate start, LocalDate end);

    /** 某一天的全部预约（不限状态），用于当日总览；走 idx_reservation_date。 */
    List<Reservation> findByDate(LocalDate date);

    /** 某状态的预约数，目前用于大屏「待审批」指标（PENDING）。 */
    long countByStatus(String status);

    /** 某实验室的预约总数（含历史），删除实验室前用于拦截。 */
    long countByLabId(Long labId);

    /** 某用户的预约总数（含历史），删除用户前校验：有预约记录就不允许删，避免留下悬挂引用。 */
    long countByUserId(Long userId);

    /** 被预约引用的全部附件 key，供孤儿文件清理任务比对。 */
    @Query("select r.attachmentKey from Reservation r where r.attachmentKey is not null")
    List<String> findAllAttachmentKeys();

    /**
     * 状态分布聚合：数据库侧 group by，替代 findAll() 把全表实体捞进内存。
     * 返回 [status, count]。
     */
    @Query("select r.status, count(r) from Reservation r group by r.status")
    List<Object[]> countGroupedByStatus();

    /**
     * 仅取 APPROVED 预约的 (date, endTime) 两列，用于在应用层区分「已完成 / 已生效」。
     * endTime 为 VARCHAR("HH:mm")，与当前时刻的比较无法安全下推到 SQL，故只投影必要列。
     */
    @Query("select r.date, r.endTime from Reservation r where r.status = 'APPROVED'")
    List<Object[]> findApprovedDateAndEndTime();

    /**
     * 悲观写锁读取单条预约（SELECT ... FOR UPDATE），审批时与实验室行锁配合消除并发审批竞态。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reservation r where r.id = :id")
    Optional<Reservation> findByIdForUpdate(@Param("id") Long id);

    /**
     * 悲观写锁读取某实验室某日的有效预约。加锁读读取最新已提交数据，
     * 与实验室行锁配合后可串行化同一实验室的预约创建与审批，杜绝时段双占位。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Reservation r where r.labId = :labId and r.date = :date and r.status in :statuses")
    List<Reservation> findActiveByLabAndDateForUpdate(@Param("labId") Long labId,
                                                      @Param("date") LocalDate date,
                                                      @Param("statuses") Collection<String> statuses);
}
