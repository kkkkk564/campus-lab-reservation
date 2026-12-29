package com.campus.lab.service;

import com.campus.lab.common.BizException;
import com.campus.lab.common.ReservationSlots;
import com.campus.lab.common.ReservationWindow;
import com.campus.lab.dto.PageResult;
import com.campus.lab.dto.ReservationCreateRequest;
import com.campus.lab.dto.ReservationDTO;
import com.campus.lab.dto.ReviewRequest;
import com.campus.lab.entity.Lab;
import com.campus.lab.entity.Reservation;
import com.campus.lab.entity.User;
import com.campus.lab.repository.LabRepository;
import com.campus.lab.repository.ReservationRepository;
import com.campus.lab.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 预约业务层：创建、列表、取消、审批、附件读取。
 *
 * <p>三条贯穿全类的约定，改动时任何一条都不能破坏：
 * <ul>
 *   <li><b>加锁顺序固定</b>：「先实验室行、再预约行」。create 与 review 必须一致，
 *       顺序颠倒或只锁一边都可能死锁 / 漏检；</li>
 *   <li><b>占用口径</b>：只有 PENDING 与 APPROVED 占时段，REJECTED / CANCELLED 立即释放；</li>
 *   <li><b>状态口径</b>：库里只存 4 个原始状态，FINISHED 是展示层派生（APPROVED + 已过结束时间），
 *       列表筛选、大屏分布、前端标签必须用同一套判断。</li>
 * </ul>
 *
 * <p>所有写操作都带 {@code @CacheEvict(stats)}：大屏的待审批数、状态分布、使用时长都吃这份缓存。
 */
@Service
public class ReservationService {

    /** 预约主表：列表查询、行锁（审批时）、加锁冲突读 */
    private final ReservationRepository reservationRepository;
    /** 只用于两件事：加实验室行锁（串行化入口）、读实验室状态与开放时间 */
    private final LabRepository labRepository;
    /** 组装 DTO 时补预约人姓名/院系；创建时确认用户仍然存在 */
    private final UserRepository userRepository;
    /** 附件归属校验与读取（导师同意书） */
    private final FileStorageService fileStorageService;
    /** 预约窗口：今天起共 N 天（含今天），默认 14 天，可用 RESERVATION_MAX_ADVANCE_DAYS 覆盖 */
    private final int maxAdvanceDays;

    public ReservationService(ReservationRepository reservationRepository,
                              LabRepository labRepository,
                              UserRepository userRepository,
                              FileStorageService fileStorageService,
                              @Value("${app.reservation.max-advance-days:14}") int maxAdvanceDays) {
        this.reservationRepository = reservationRepository;
        this.labRepository = labRepository;
        this.userRepository = userRepository;
        this.fileStorageService = fileStorageService;
        this.maxAdvanceDays = maxAdvanceDays;
    }

    /**
     * 创建预约（学生）。校验链按「越便宜越靠前」排列，尽量减少无谓查库：
     * 实验室可用 → 日期窗口 → 固定时段 → 开放时间 → 当天是否已过 → 容量 → 时段冲突 → 附件归属。
     *
     * <p>并发要点：方法一进来就对实验室行加悲观写锁，同一实验室的 create / review 在此串行化，
     * 把「先查冲突再插入」的竞态窗口关掉；冲突检测本身再用加锁读，双保险。
     *
     * <p>落库的 start/end 取 {@link ReservationSlots.Slot} 里的标准字符串，而不是请求原值 ——
     * 即使请求传了 "8:15" 这类等价写法，入库也统一成 "08:15"，保证字符串比较与展示一致。
     *
     * @param userId 当前登录用户，来自令牌而非请求体（否则可以替别人预约）
     * @param req    预约请求；attachmentKey 必须是通过 /api/uploads 上传、且属于本人的文件
     */
    @CacheEvict(cacheNames = "stats", allEntries = true)
    @Transactional
    public ReservationDTO create(Long userId, ReservationCreateRequest req) {
        // 先对实验室行加悲观写锁：同一实验室的预约创建/审批在此串行化，消除"先查后写"竞态
        Lab lab = labRepository.findByIdForUpdate(req.labId())
                .orElseThrow(() -> new BizException("实验室不存在"));
        if (!"OPEN".equals(lab.getStatus())) {
            throw new BizException("实验室当前不可预约（已关闭或维护中）");
        }
        LocalDate today = LocalDate.now();
        if (req.date().isBefore(today)) {
            throw new BizException("预约日期不能早于今天");
        }
        if (req.date().isAfter(ReservationWindow.latest(today, maxAdvanceDays))) {
            throw new BizException(ReservationWindow.description(today, maxAdvanceDays));
        }
        LocalTime start;
        LocalTime end;
        // 只能选择固定时段：起止时间必须与 5 个预设时段之一完全一致
        ReservationSlots.Slot slot = ReservationSlots.find(req.startTime(), req.endTime())
                .orElseThrow(() -> new BizException("预约时间必须选择固定时段：" + ReservationSlots.description()));
        start = parse(slot.start());
        end = parse(slot.end());
        if (!start.isBefore(end)) {
            throw new BizException("结束时间必须晚于开始时间");
        }
        LocalTime open = parse(lab.getOpenTime());
        LocalTime close = parse(lab.getCloseTime());
        if (start.isBefore(open) || end.isAfter(close)) {
            throw new BizException("预约时间须在开放时间 " + lab.getOpenTime() + " - " + lab.getCloseTime() + " 之内");
        }
        if (req.date().equals(today) && !start.isAfter(LocalTime.now())) {
            throw new BizException("当天的预约开始时间必须晚于当前时间");
        }
        if (lab.getCapacity() != null && req.headcount() > lab.getCapacity()) {
            throw new BizException("使用人数超过实验室容量（" + lab.getCapacity() + " 人）");
        }
        checkConflict(lab.getId(), req.date(), start, end, null);

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BizException("用户不存在"));
        // 附件必须是当前用户通过 /api/uploads 落盘的真实文件：key 带用户前缀，防止盗用他人文件
        if (!fileStorageService.ownedBy(req.attachmentKey(), userId)) {
            throw new BizException("导师同意书无效或已过期，请重新上传");
        }
        Reservation r = new Reservation();
        r.setLabId(lab.getId());
        r.setUserId(userId);
        r.setTitle(req.title());
        r.setPurpose(req.purpose());
        r.setDate(req.date());
        r.setStartTime(slot.start());
        r.setEndTime(slot.end());
        r.setHeadcount(req.headcount());
        r.setStatus("PENDING");
        r.setAttachmentKey(req.attachmentKey());
        r.setAttachmentName(normalizeAttachmentName(req.attachmentName()));
        r = reservationRepository.save(r);
        return ReservationDTO.of(r, lab, user);
    }

    /**
     * 读取预约附件（导师同意书）。
     *
     * 权限：本人或管理员。管理员在「预约审批」里需要看到同意书才能决定通过/驳回，
     * 学生也该能回看自己上传的文件。
     */
    public Attachment loadAttachment(Long userId, String role, Long id) {
        Reservation r = reservationRepository.findById(id)
                .orElseThrow(() -> new BizException("预约不存在"));
        if (!"ADMIN".equals(role) && !r.getUserId().equals(userId)) {
            throw new BizException("无权查看该预约的同意书");
        }
        if (r.getAttachmentKey() == null || r.getAttachmentKey().isBlank()) {
            throw new BizException("该预约没有上传导师同意书");
        }
        return new Attachment(fileStorageService.load(r.getAttachmentKey()), r.getAttachmentName());
    }

    /** 附件名兜底：空名给默认文案，超长截断 —— 列宽 200，超了会撞 DB 约束变成 500。 */
    private String normalizeAttachmentName(String name) {
        String value = name == null ? "" : name.trim();
        if (value.isEmpty()) {
            return "导师同意书";
        }
        return value.length() > 200 ? value.substring(0, 200) : value;
    }

    /** 附件下载结果：文件资源 + 原始文件名 */
    public record Attachment(Resource resource, String fileName) {
    }

    /**
     * 预约列表（分页）。
     *
     * <p>数据范围由 scope 决定：管理员传 {@code all} 才看全量，其余一律只看自己 ——
     * 这里同时判角色，学生伪造 scope=all 也进不了全量分支。
     *
     * <p>日期与状态过滤在内存里做，分页在最后一步 {@link PageResult#of} 完成。
     * 当前量级（几十到几百条）足够；数据量大时应把过滤与分页一起下推到 SQL。
     *
     * @param scope  仅管理员有效："all" = 全部记录，其余 = 只看自己
     * @param status 展示态筛选，含派生的 FINISHED，口径见 {@link #matchStatus}
     */
    public PageResult<ReservationDTO> list(Long userId, String role, String scope, String status, LocalDate date,
                                           int page, int size) {
        List<Reservation> list;
        if ("all".equals(scope) && "ADMIN".equals(role)) {
            list = reservationRepository.findAllByOrderByDateDescStartTimeDesc();
        } else {
            list = reservationRepository.findByUserIdOrderByDateDescStartTimeDesc(userId);
        }
        Map<Long, Lab> labs = labRepository.findAll().stream()
                .collect(Collectors.toMap(Lab::getId, Function.identity()));
        Map<Long, User> users = userRepository.findAll().stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        List<ReservationDTO> all = list.stream()
                .filter(r -> date == null || date.equals(r.getDate()))
                .filter(r -> matchStatus(r, status))
                .map(r -> ReservationDTO.of(r, labs.get(r.getLabId()), users.get(r.getUserId())))
                .collect(Collectors.toList());
        return PageResult.of(all, page, size);
    }

    /**
     * 状态过滤，口径与 {@link ReservationDTO#displayStatus()} 严格一致：
     * <ul>
     *   <li>FINISHED：APPROVED 且结束时间已过（派生状态）</li>
     *   <li>APPROVED：APPROVED 且尚未结束（即展示层仍为「已生效」）</li>
     *   <li>PENDING / REJECTED / CANCELLED：原始状态</li>
     * </ul>
     * 「已完成」由 APPROVED 派生而来，APPROVED 若不排除已完成，两个口径会互相重叠，
     * 导致按「已生效」筛选时把已完成的记录也带出来。
     */
    private boolean matchStatus(Reservation r, String status) {
        if (status == null || status.isBlank()) {
            return true;
        }
        if ("FINISHED".equals(status)) {
            return "APPROVED".equals(r.getStatus()) && endBeforeNow(r);
        }
        if ("APPROVED".equals(status)) {
            return "APPROVED".equals(r.getStatus()) && !endBeforeNow(r);
        }
        return status.equals(r.getStatus());
    }

    /**
     * 取消预约（本人或管理员）。
     *
     * <p>三条判据与前端 {@code cancellable} 严格对齐：状态是 PENDING/APPROVED、
     * 日期不早于今天、当天则当前时刻早于开始时间。少一条就会出现
     * 「前端能点、后端报错」或反过来的错位。
     *
     * <p>取消后状态变 CANCELLED，冲突查询不再把它算作占用，时段立即释放。
     */
    @CacheEvict(cacheNames = "stats", allEntries = true)
    @Transactional
    public void cancel(Long userId, String role, Long id) {
        Reservation r = reservationRepository.findById(id)
                .orElseThrow(() -> new BizException("预约不存在"));
        if (!"ADMIN".equals(role) && !r.getUserId().equals(userId)) {
            throw new BizException("只能取消自己的预约");
        }
        if (!"PENDING".equals(r.getStatus()) && !"APPROVED".equals(r.getStatus())) {
            throw new BizException("当前状态不可取消");
        }
        if (r.getDate().isBefore(LocalDate.now())) {
            throw new BizException("预约日期已过，无法取消");
        }
        if (r.getDate().equals(LocalDate.now()) && !LocalTime.now().isBefore(parse(r.getStartTime()))) {
            throw new BizException("预约已开始或已结束，无法取消");
        }
        r.setStatus("CANCELLED");
        reservationRepository.save(r);
    }

    /**
     * 审批预约（管理员）。只有三种合法输入，其余一律拒绝：
     * <ol>
     *   <li>PENDING + approve：二次冲突检测通过后置 APPROVED；</li>
     *   <li>PENDING + reject：置 REJECTED；</li>
     *   <li>APPROVED + reject 且尚未开始：重新驳回，撤销已生效的审批，时段立即释放。</li>
     * </ol>
     * APPROVED + approve 显式报错而不是静默成功 —— 让调用方知道点错了，而不是以为又生效了一次。
     *
     * <p>锁顺序与 create 一致：先实验室行、再预约行。锁内必须用 {@code locked} 重读，
     * 否则拿到的是加锁前的旧快照，二次冲突检测会漏掉刚提交的预约。
     *
     * @param adminName 审批人姓名，写入 reviewed_by；重新驳回会覆盖上一次的审批人
     */
    @CacheEvict(cacheNames = "stats", allEntries = true)
    @Transactional
    public void review(String adminName, Long id, ReviewRequest req) {
        boolean approve = "approve".equals(req.action());
        if (!approve && !"reject".equals(req.action())) {
            throw new BizException("action 仅支持 approve / reject");
        }
        Reservation r = reservationRepository.findById(id)
                .orElseThrow(() -> new BizException("预约不存在"));
        // 与 create 保持相同加锁顺序（先实验室行、后预约行），避免死锁；
        // 实验室行锁保证同一实验室的审批互相串行，锁内重读可看到刚提交的冲突预约
        Lab lab = labRepository.findByIdForUpdate(r.getLabId())
                .orElseThrow(() -> new BizException("关联实验室不存在"));
        Reservation locked = reservationRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new BizException("预约不存在"));
        if ("PENDING".equals(locked.getStatus())) {
            if (approve) {
                if (!"OPEN".equals(lab.getStatus())) {
                    throw new BizException("实验室当前不可用（已关闭或维护中），建议驳回");
                }
                checkConflict(locked.getLabId(), locked.getDate(),
                        parse(locked.getStartTime()), parse(locked.getEndTime()), locked.getId());
                locked.setStatus("APPROVED");
            } else {
                locked.setStatus("REJECTED");
            }
        } else if ("APPROVED".equals(locked.getStatus())) {
            // 重新驳回：管理员撤销一条已通过、但尚未开始使用的预约。
            // 只允许 reject —— 已通过的预约再点「通过」没有业务意义，直接报错而不是静默成功。
            if (approve) {
                throw new BizException("该预约已通过审批，无需重复通过");
            }
            if (!notStarted(locked)) {
                throw new BizException("预约已开始或已结束，不能再驳回");
            }
            // 驳回后该时段立即释放，后续同实验室的冲突校验不再把它算作占用（status 不再属于 PENDING/APPROVED）
            locked.setStatus("REJECTED");
        } else {
            throw new BizException("仅待审批或未开始的已通过预约可以操作");
        }
        locked.setReviewComment(req.comment());
        locked.setReviewedBy(adminName);
        locked.setReviewedAt(LocalDateTime.now());
        reservationRepository.save(locked);
    }

    /** 预约是否「还没开始」：过期日期视为已开始过；今天则比较当前时刻与开始时间。 */
    private boolean notStarted(Reservation r) {
        LocalDate today = LocalDate.now();
        if (r.getDate().isAfter(today)) {
            return true;
        }
        if (r.getDate().isBefore(today)) {
            return false;
        }
        return LocalTime.now().isBefore(parse(r.getStartTime()));
    }

    /**
     * 时段重叠检测。区间 [start,end) 与 [s,e) 重叠的充要条件是 {@code start < e && s < end}，
     * 严格小于保证「上一场 09:50 结束、下一场 09:50 开始」不被误判为冲突。
     *
     * <p>必须用加锁读（SELECT ... FOR UPDATE）而不是普通查询：REPEATABLE READ 下普通读
     * 看到的是事务开始时的快照，并发事务刚插入的冲突预约看不见，会导致双占位落库。
     *
     * @param excludeId 审批时传自身 id，避免「自己和自己冲突」
     */
    private void checkConflict(Long labId, LocalDate date, LocalTime start, LocalTime end, Long excludeId) {
        // 加锁读（SELECT ... FOR UPDATE）：读取最新已提交数据并在索引区间上加锁，
        // 即使并发事务刚插入冲突预约，这里也能看到，防止双占位落库
        List<Reservation> list = reservationRepository
                .findActiveByLabAndDateForUpdate(labId, date, List.of("PENDING", "APPROVED"));
        for (Reservation r : list) {
            if (excludeId != null && excludeId.equals(r.getId())) {
                continue;
            }
            LocalTime s = parse(r.getStartTime());
            LocalTime e = parse(r.getEndTime());
            if (start.isBefore(e) && s.isBefore(end)) {
                throw new BizException("时段冲突：该实验室 " + r.getStartTime() + " - " + r.getEndTime()
                        + " 已被占用（" + r.getTitle() + "）");
            }
        }
    }

    /** 结束时刻是否已过。列表的 FINISHED/APPROVED 筛选都依赖它，必须与前端 displayStatus 同口径。 */
    private boolean endBeforeNow(Reservation r) {
        return LocalDateTime.of(r.getDate(), parse(r.getEndTime())).isBefore(LocalDateTime.now());
    }

    /** HH:mm → LocalTime。库里是 VARCHAR，脏数据在这里转成可读的业务异常，而不是冒到前端变 500。 */
    private LocalTime parse(String time) {
        try {
            return LocalTime.parse(time);
        } catch (Exception e) {
            throw new BizException("时间格式不正确，应为 HH:mm");
        }
    }
}
