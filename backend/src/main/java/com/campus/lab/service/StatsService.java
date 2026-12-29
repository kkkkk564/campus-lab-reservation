package com.campus.lab.service;

import com.campus.lab.dto.Dashboard;
import com.campus.lab.dto.LabUsage;
import com.campus.lab.dto.Overview;
import com.campus.lab.dto.StatusCount;
import com.campus.lab.dto.TrendPoint;
import com.campus.lab.entity.Lab;
import com.campus.lab.entity.Reservation;
import com.campus.lab.repository.DeviceRepository;
import com.campus.lab.repository.LabRepository;
import com.campus.lab.repository.ReservationRepository;
import com.campus.lab.repository.UserRepository;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 监控大屏的统计聚合：顶部指标卡、近 N 天预约趋势、预约状态分布、实验室使用时长排行。
 *
 * 纯只读服务，不写任何表；口径全部建立在 lab / device / reservation / user 四张表上。
 * 依赖 {@link LabService} 的实时状态引擎判断「使用中」，本类不重复实现时段比较逻辑。
 *
 * 唯一缓存点是 {@link #dashboard(int)}（cacheName = "stats"，TTL 由
 * {@code app.stats-cache-seconds} 控制，默认 30 秒，见 CacheConfig）：
 * 它是大屏每轮刷新的唯一入口，一次要跑 4 组聚合，缓存的收益最大；
 * 其余单指标接口每次实时查库，少一处缓存键就少一处失效遗漏。
 * 缓存失效由写侧负责——预约、实验室、设备、用户的增删改都带 {@code @CacheEvict("stats")}。
 *
 * 派生口径统一为：「已完成」= APPROVED 且结束时间已过，「已生效」= APPROVED 且未结束，
 * 与 {@code ReservationDTO.displayStatus()} 完全一致，避免列表与饼图对不上。
 */
@Service
public class StatsService {

    private final LabRepository labRepository;
    private final DeviceRepository deviceRepository;
    private final ReservationRepository reservationRepository;
    private final UserRepository userRepository;
    private final LabService labService;

    public StatsService(LabRepository labRepository, DeviceRepository deviceRepository,
                        ReservationRepository reservationRepository, UserRepository userRepository,
                        LabService labService) {
        this.labRepository = labRepository;
        this.deviceRepository = deviceRepository;
        this.reservationRepository = reservationRepository;
        this.userRepository = userRepository;
        this.labService = labService;
    }

    /**
     * 顶部指标卡（不缓存，每次实时算）。
     *
     * 只做数据装载：全部实验室 + 今日全部预约（任何状态），其余口径见下面的重载。
     * 今日预约用 {@code findByDate(today)} 一次取回，而不是分别 count 已通过/待审批，
     * 三个数字来自同一份列表，不会出现「总数 10 但已通过 7 + 待审批 4」的自相矛盾。
     */
    public Overview overview() {
        LocalDate today = LocalDate.now();
        return overview(labRepository.findAll(), reservationRepository.findByDate(today));
    }

    /**
     * overview 的纯计算实现：把数据装载与计算分离，便于大屏聚合接口复用已批量取回的数据，
     * 同时保证与单独调用 /stats/overview 的产出完全一致。
     *
     * 各指标口径：
     * <ul>
     *   <li>inUseLabs：只在 OPEN 的实验室里数「使用中」——维护中/已关闭的实验室
     *       即便有历史预约也不该显示成正在被使用；判定交给 LabService，避免两套时段规则；</li>
     *   <li>todayApproved / todayPending 只认库里的原始状态，不派生 FINISHED，
     *       所以「今日已通过」含今天已经结束的场次；</li>
     *   <li>设备三类是分别取全量状态计数，SCRAPPED 不进任何一格，
     *       故 normal + faulty + repairing 可能小于 totalDevices；</li>
     *   <li>pendingApprovals 是全库待审批数（不限今天），审批页红点用它。</li>
     * </ul>
     */
    private Overview overview(List<Lab> labs, List<Reservation> todayList) {
        long openLabs = labs.stream().filter(l -> "OPEN".equals(l.getStatus())).count();
        Map<Long, List<Reservation>> todayActive = todayList.stream()
                .filter(r -> "PENDING".equals(r.getStatus()) || "APPROVED".equals(r.getStatus()))
                .collect(Collectors.groupingBy(Reservation::getLabId));
        long inUseLabs = labs.stream()
                .filter(l -> "OPEN".equals(l.getStatus()))
                .filter(l -> "使用中".equals(
                        labService.currentStatus(l, todayActive.getOrDefault(l.getId(), List.of()))))
                .count();

        long todayApproved = todayList.stream().filter(r -> "APPROVED".equals(r.getStatus())).count();
        long todayPending = todayList.stream().filter(r -> "PENDING".equals(r.getStatus())).count();

        Map<String, Long> deviceByStatus = deviceStatusCounts();

        return new Overview(
                labs.size(), openLabs, inUseLabs,
                deviceRepository.count(),
                deviceByStatus.getOrDefault("NORMAL", 0L),
                deviceByStatus.getOrDefault("FAULTY", 0L),
                deviceByStatus.getOrDefault("REPAIRING", 0L),
                todayList.size(), todayApproved, todayPending,
                userRepository.countByActiveTrue(),
                reservationRepository.countByStatus("PENDING"));
    }

    /** 设备状态分布：一次分组聚合替代多次 countByStatus。 */
    private Map<String, Long> deviceStatusCounts() {
        Map<String, Long> counts = new HashMap<>();
        for (Object[] row : deviceRepository.countGroupedByStatus()) {
            counts.put((String) row[0], ((Number) row[1]).longValue());
        }
        return counts;
    }

    /**
     * 近 days 天（含今天）的预约趋势，单接口入口。
     *
     * 区间 = [今天-(days-1), 今天]；days 由控制器夹在 7~60，本方法不再防御。
     * 一次区间查询后交给重载做分组，避免按天循环查 14 次库。
     */
    public List<TrendPoint> trends(int days) {
        LocalDate start = rangeStart(days);
        return trends(days, start, reservationRepository
                .findByDateBetweenOrderByDateAsc(start, LocalDate.now()));
    }

    /**
     * 趋势的纯计算：按天分组后逐日填点。
     *
     * 关键点是「按 days 循环生成日期，而不是遍历查询结果」——没有预约的那天必须补一个 0，
     * 否则折线图会跳日期，两条线的 X 轴还会错位。返回条数因此恒等于 days。
     * total 计当天全部状态（含已驳回/取消），approved 只计 APPROVED（不派生已完成）。
     */
    private List<TrendPoint> trends(int days, LocalDate start, List<Reservation> list) {
        Map<LocalDate, List<Reservation>> byDate = list.stream()
                .collect(Collectors.groupingBy(Reservation::getDate));
        List<TrendPoint> out = new ArrayList<>();
        for (int i = 0; i < days; i++) {
            LocalDate d = start.plusDays(i);
            List<Reservation> rs = byDate.getOrDefault(d, List.of());
            long approved = rs.stream().filter(r -> "APPROVED".equals(r.getStatus())).count();
            out.add(new TrendPoint(d.toString(), rs.size(), approved));
        }
        return out;
    }

    /**
     * 近 days 天各实验室的使用时长排行，单接口入口。
     *
     * 只统计 APPROVED：待审批的还没真正用上，驳回/取消的更不能算使用量。
     * 结果按时长降序，前端直接按下标渲染横条。
     */
    public List<LabUsage> labUsage(int days) {
        LocalDate start = rangeStart(days);
        return labUsage(days, labRepository.findAll(), reservationRepository
                .findByDateBetweenOrderByDateAsc(start, LocalDate.now()));
    }

    /**
     * 使用时长的纯计算：逐实验室累计 APPROVED 预约时长，再除以「可预约时长」得到利用率。
     *
     * 注意本方法是「对所有实验室」输出，包含零使用的（前端排行榜再自行截取），
     * 这样柱状图的分类轴不会因为某些实验室当期没被预约而缺项。
     * 单条预约时长解析失败按 0 计（{@link #hours}），不因为一条脏数据丢掉整个图表。
     */
    private List<LabUsage> labUsage(int days, List<Lab> labs, List<Reservation> list) {
        Map<Long, List<Reservation>> byLab = list.stream()
                .filter(r -> "APPROVED".equals(r.getStatus()))
                .collect(Collectors.groupingBy(Reservation::getLabId));
        List<LabUsage> out = new ArrayList<>();
        for (Lab lab : labs) {
            List<Reservation> rs = byLab.getOrDefault(lab.getId(), List.of());
            double hours = rs.stream()
                    .mapToDouble(r -> hours(r))
                    .sum();
            // 分母按该实验室自己的开放时长算：原来硬编码 days × 14.0（隐含 08:00–22:00），
            // 会让 24 小时开放的实验室（如 LAB-302）利用率被系统性低估，也对不上
            // 「开放时间」这一列显示给用户的值。这里直接由 openTime/closeTime 推出。
            double available = dailyAvailableHours(lab) * days;
            double util = available > 0 ? Math.min(100.0, hours / available * 100.0) : 0;
            out.add(new LabUsage(lab.getId(), lab.getName(), rs.size(),
                    Math.round(hours * 10) / 10.0, Math.round(util * 10) / 10.0));
        }
        return out.stream()
                .sorted(Comparator.comparingDouble(LabUsage::hours).reversed())
                .collect(Collectors.toList());
    }

    /**
     * 该实验室每日可预约时长（小时），由自身的开放时段推出。
     * 解析失败或时段非法时回退为 14 小时（即原先的隐含口径），避免此处抛异常
     * 把整个大屏接口带崩。
     */
    private double dailyAvailableHours(Lab lab) {
        try {
            long minutes = Duration.between(LocalTime.parse(lab.getOpenTime()),
                    LocalTime.parse(lab.getCloseTime())).toMinutes();
            return minutes > 0 ? minutes / 60.0 : 0;
        } catch (Exception e) {
            return 14.0;
        }
    }

    /**
     * 监控大屏聚合：把 /stats/overview、/stats/trends、/stats/lab-usage、/stats/status-distribution
     * 四次请求合并为一次，减少 HTTP 往返与重复鉴权查询。
     *
     * 各字段由与单接口完全相同的计算逻辑产出，因此结果与逐个调用四个接口等价；
     * 额外收益是四块图表来自同一份数据快照，不再出现「各图表取自不同时刻」的错位。
     *
     * 缓存：key 为 {@code 'dashboard:<days>'}，不同天数各存一份（CacheConfig 里 maximumSize=16）；
     * TTL 到期前直接返回旧快照，所以数据最多滞后 {@code app.stats-cache-seconds}（默认 30 秒）。
     * 写操作靠 {@code @CacheEvict(cacheNames = "stats", allEntries = true)} 整体清空，
     * 因此这里不需要（也不应该）在方法体内手动维护缓存。
     */
    @Cacheable(cacheNames = "stats", key = "'dashboard:' + #days")
    public Dashboard dashboard(int days) {
        LocalDate today = LocalDate.now();
        LocalDate start = rangeStart(days);

        List<Lab> labs = labRepository.findAll();
        List<Reservation> rangeList = reservationRepository
                .findByDateBetweenOrderByDateAsc(start, today);
        // 区间上界即当天，故由此派生当日预约与 findByDate(today) 等价，可省去一次查询
        List<Reservation> todayList = rangeList.stream()
                .filter(r -> today.equals(r.getDate()))
                .collect(Collectors.toList());

        return new Dashboard(
                overview(labs, todayList),
                trends(days, start, rangeList),
                labUsage(days, labs, rangeList),
                statusDistribution());
    }

    /** 区间下界 = 今天 -(days-1)，即「含今天共 days 天」；用 -1 是为了不与过去 days+1 天混淆。 */
    private LocalDate rangeStart(int days) {
        return LocalDate.now().minusDays(days - 1L);
    }

    /**
     * 预约状态分布：数据库侧 group by 出各状态计数，
     * 仅对 APPROVED 子集投影 (date, endTime) 两列来区分「已完成 / 已生效」，
     * 不再把 reservation 全表实体捞进内存。
     *
     * 五项顺序固定（已完成 / 已生效 / 待审批 / 已驳回 / 已取消），前端按下标取色；
     * 其中「已完成 + 已生效」恰好等于库里 APPROVED 的总数，两者互斥不重复。
     * endTime 存的是 VARCHAR("HH:mm")，跟「当前时刻」比较无法安全下推到 SQL，
     * 只能把这两列取回应用层判断。
     */
    public List<StatusCount> statusDistribution() {
        Map<String, Long> raw = new HashMap<>();
        for (Object[] row : reservationRepository.countGroupedByStatus()) {
            raw.put((String) row[0], ((Number) row[1]).longValue());
        }

        LocalDateTime now = LocalDateTime.now();
        long finished = 0;
        long activeApproved = 0;
        for (Object[] row : reservationRepository.findApprovedDateAndEndTime()) {
            LocalDate date = toLocalDate(row[0]);
            if (date == null) {
                continue;
            }
            LocalDateTime end = LocalDateTime.of(date, safeParse((String) row[1]));
            if (end.isBefore(now)) {
                finished++;
            } else {
                activeApproved++;
            }
        }

        List<StatusCount> out = new ArrayList<>();
        out.add(new StatusCount("已完成", finished));
        out.add(new StatusCount("已生效", activeApproved));
        out.add(new StatusCount("待审批", raw.getOrDefault("PENDING", 0L)));
        out.add(new StatusCount("已驳回", raw.getOrDefault("REJECTED", 0L)));
        out.add(new StatusCount("已取消", raw.getOrDefault("CANCELLED", 0L)));
        return out;
    }

    /** 兼容不同 JDBC 驱动对 DATE 列的映射（LocalDate / java.sql.Date）。 */
    private LocalDate toLocalDate(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof LocalDate d) {
            return d;
        }
        if (value instanceof java.sql.Date d) {
            return d.toLocalDate();
        }
        return LocalDate.parse(String.valueOf(value));
    }

    /** 单条预约的时长（小时）；时间格式不合法返回 0，不让一条脏数据把整张排行表带崩。 */
    private double hours(Reservation r) {
        try {
            return Duration.between(LocalTime.parse(r.getStartTime()), LocalTime.parse(r.getEndTime()))
                    .toMinutes() / 60.0;
        } catch (Exception e) {
            return 0;
        }
    }

    /** 解析 HH:mm；脏数据回退到 00:00，使这条预约落进「已完成」而不是让接口 500。 */
    private LocalTime safeParse(String time) {
        try {
            return LocalTime.parse(time);
        } catch (Exception e) {
            return LocalTime.MIDNIGHT;
        }
    }
}
