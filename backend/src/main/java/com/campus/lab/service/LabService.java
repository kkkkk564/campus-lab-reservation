package com.campus.lab.service;

import com.campus.lab.common.BizException;
import com.campus.lab.dto.LabDTO;
import com.campus.lab.dto.ReservationDTO;
import com.campus.lab.entity.Lab;
import com.campus.lab.entity.Reservation;
import com.campus.lab.repository.DeviceRepository;
import com.campus.lab.repository.LabRepository;
import com.campus.lab.repository.ReservationRepository;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 实验室业务层：列表 / 详情查询、管理端 CRUD，以及**实时状态聚合引擎**。
 *
 * <p>三个依赖各有分工：{@link LabRepository} 同时是预约链路的行锁入口
 * （预约先共享锁定实验室配置，再独占时段），{@link ReservationRepository} 提供
 * 当日有效预约、周表区间查询、删除守卫与容量校验所需的计数，
 * {@link DeviceRepository} 只用于设备数/故障数的批量聚合。
 *
 * <p>两套状态不要混：`status` 是配置态（OPEN/CLOSED/MAINTENANCE，落库），
 * `currentStatus` 是每次请求按当前时刻现算的展示态（使用中/即将开始/空闲/维护中/已关闭，永不落库）。
 * 所有写方法都带 {@code @CacheEvict(stats)}，否则大屏会继续读 30 秒内的旧聚合。
 */
@Service
public class LabService {

    /** 实验室主表；修改配置前先锁定实验室 */
    private final LabRepository labRepository;
    /** 仅用于删除守卫的设备计数与列表页的设备总数/故障数聚合 */
    private final DeviceRepository deviceRepository;
    /** 当日预约、周表、容量下界、删除守卫都走它 */
    private final ReservationRepository reservationRepository;

    public LabService(LabRepository labRepository, DeviceRepository deviceRepository,
                      ReservationRepository reservationRepository) {
        this.labRepository = labRepository;
        this.deviceRepository = deviceRepository;
        this.reservationRepository = reservationRepository;
    }

    /**
     * 实验室列表：关键字 / 分类 / 配置态三重过滤，并为每间实验室算出实时状态。
     *
     * <p>过滤放在内存里做：实验室是低频变更的小表（个位数），一次 findAll 后流式过滤
     * 比拼动态 SQL 简单，也省得为每种筛选组合建索引。keyword 会同时匹配
     * 名称 / 编号 / 楼栋 / 房间号，双方都转小写后做包含匹配。
     *
     * @param keyword  模糊关键字，null 或空白视为不过滤
     * @param category 分类精确匹配，如「计算机类」
     * @param status   配置态精确匹配（OPEN/CLOSED/MAINTENANCE），**不是**实时状态
     */
    public List<LabDTO> list(String keyword, String category, String status) {
        LocalDate today = LocalDate.now();
        List<Lab> labs = labRepository.findAll().stream()
                .filter(l -> status == null || status.isBlank() || status.equals(l.getStatus()))
                .filter(l -> category == null || category.isBlank() || category.equals(l.getCategory()))
                .filter(l -> {
                    if (keyword == null || keyword.isBlank()) {
                        return true;
                    }
                    String k = keyword.trim().toLowerCase(Locale.ROOT);
                    return contains(l.getName(), k) || contains(l.getCode(), k)
                            || contains(l.getBuilding(), k) || contains(l.getRoom(), k);
                })
                .sorted(Comparator.comparing(Lab::getId))
                .collect(Collectors.toList());
        return toDTOs(labs, today);
    }

    /** 单个实验室详情。走 toDTOs 而不是手工拼字段，保证与列表页的字段、实时状态口径完全一致。 */
    public LabDTO detail(Long id) {
        Lab lab = labRepository.findById(id)
                .orElseThrow(() -> new BizException("实验室不存在"));
        return toDTOs(List.of(lab), LocalDate.now()).get(0);
    }

    /**
     * 某实验室某天的时刻表：只取 PENDING/APPROVED，已驳回/已取消不占位。
     *
     * <p>前端用它渲染当日占用，并在预约弹窗中标注可候补时段。
     * 这里给 {@link ReservationDTO#of} 传的 user 是 null —— 时刻表只展示
     * 「哪个时段被占」，不需要暴露预约人信息。
     */
    public List<ReservationDTO> timetable(Long labId, LocalDate date) {
        Lab lab = labRepository.findById(labId)
                .orElseThrow(() -> new BizException("实验室不存在"));
        return reservationRepository.findByLabIdAndDateAndStatusIn(labId, date, List.of("PENDING", "APPROVED"))
                .stream()
                .map(r -> ReservationDTO.of(r, lab, null))
                .collect(Collectors.toList());
    }

    /**
     * 周预约表：返回 start 起 7 天内的有效预约（PENDING / APPROVED）。
     * 前端把结果按「星期 × 固定时段」组装成课程表；只读接口，任何登录用户都可查看。
     */
    public List<ReservationDTO> week(Long labId, LocalDate start) {
        Lab lab = labRepository.findById(labId)
                .orElseThrow(() -> new BizException("实验室不存在"));
        LocalDate end = start.plusDays(6);
        return reservationRepository.findByLabIdAndDateBetweenAndStatusIn(labId, start, end,
                        List.of("PENDING", "APPROVED"))
                .stream()
                .sorted(Comparator.comparing(Reservation::getDate).thenComparing(Reservation::getStartTime))
                .map(r -> ReservationDTO.of(r, lab, null))
                .collect(Collectors.toList());
    }

    /**
     * 新建实验室。校验顺序：编号唯一 → 字段长度 → 补默认值 → 开放时段/容量。
     *
     * <p>先补默认值再校验开放时段，是为了让「只填名称」的请求也能落成合法配置
     * （容量 40、08:00-22:00、OPEN），而不是被 null 判成非法。
     *
     * @param lab 直接收实体：管理端表单字段与表结构一一对应，再包一层 DTO 只会增加映射噪音
     */
    @CacheEvict(cacheNames = "stats", allEntries = true)
    @Transactional
    public LabDTO create(Lab lab) {
        checkCode(lab.getCode(), null);
        validateFields(lab);
        fillDefault(lab);
        // 服务端必须自己校验开放时段与容量：前端那道校验只是便利，不是安全/数据完整性边界。
        // 少了这一层，绕过前端直接调接口就能造出「22:00 开、08:00 关」的实验室，
        // 此后该实验室的任何预约都会被「预约时间须在开放时间 X - Y 之内」永久拒绝。
        validateSchedule(lab);
        labRepository.insert(lab);
        return toDTOs(List.of(lab), LocalDate.now()).get(0);
    }

    /**
     * 全量更新实验室。
     *
     * <p>逐字段 set 而不是直接 {@code save(body)}：body 是游离态实体，id 可能为空或被篡改，
     * 逐字段赋值能保证 id / 主键关联不被覆盖，也让「哪些字段允许改」一目了然。
     *
     * <p>容量校验必须在赋值前、以「今天及以后的有效预约」为下界：先改小再校验就已经晚了，
     * 会把已有预约变成超员数据（而且不报错）。
     */
    @CacheEvict(cacheNames = "stats", allEntries = true)
    @Transactional
    public LabDTO update(Long id, Lab body) {
        Lab lab = labRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new BizException("实验室不存在"));
        checkCode(body.getCode(), id);
        validateFields(body);
        // 缩小容量前先看今天及以后的有效预约，避免把已有预约变成「超员」的坏数据
        if (body.getCapacity() != null) {
            List<Reservation> future = reservationRepository.findByLabIdAndDateGreaterThanEqualAndStatusIn(
                    id, LocalDate.now(), List.of("PENDING", "APPROVED"));
            int maxHeadcount = future.stream().mapToInt(Reservation::getHeadcount).max().orElse(0);
            if (body.getCapacity() < maxHeadcount) {
                throw new BizException("该实验室已有 " + maxHeadcount + " 人的预约，容量不能小于该值");
            }
        }
        lab.setCode(body.getCode());
        lab.setName(body.getName());
        lab.setBuilding(body.getBuilding());
        lab.setRoom(body.getRoom());
        lab.setCategory(body.getCategory());
        lab.setCapacity(body.getCapacity() == null ? 40 : body.getCapacity());
        lab.setManager(body.getManager());
        lab.setPhone(body.getPhone());
        lab.setOpenTime(body.getOpenTime() == null ? "08:00" : body.getOpenTime());
        lab.setCloseTime(body.getCloseTime() == null ? "22:00" : body.getCloseTime());
        lab.setStatus(body.getStatus() == null ? "OPEN" : body.getStatus());
        lab.setDescription(body.getDescription());
        lab.setEquipment(body.getEquipment());
        // 默认值已填入，此处再校验一次：与 create 走同一套规则，防止改出非法时段/容量
        validateSchedule(lab);
        labRepository.update(lab);
        return toDTOs(List.of(lab), LocalDate.now()).get(0);
    }

    /**
     * 只改开放状态（OPEN / CLOSED / MAINTENANCE）。
     *
     * <p>单独开一个接口而不是复用全量更新：管理页的状态切换只需传一个字段，
     * 走 update 得先把整份表单回传，任何一处没带全就会把其他字段冲成默认值。
     */
    @CacheEvict(cacheNames = "stats", allEntries = true)
    @Transactional
    public void updateStatus(Long id, String status) {
        if (!"OPEN".equals(status) && !"CLOSED".equals(status) && !"MAINTENANCE".equals(status)) {
            throw new BizException("状态不合法，仅支持 OPEN / CLOSED / MAINTENANCE");
        }
        Lab lab = labRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new BizException("实验室不存在"));
        lab.setStatus(status);
        labRepository.update(lab);
    }

    /**
     * 删除实验室。两道引用检查都是全量 count（含历史记录）：
     * 外键是 RESTRICT，直接删会撞库抛 500，这里提前拦下并给出可读原因。
     *
     * <p>先查预约再查设备：用户通常是看到「有预约」才知道删不掉，
     * 先报预约数量比先报设备更贴近他当时的操作意图。
     */
    @CacheEvict(cacheNames = "stats", allEntries = true)
    @Transactional
    public void delete(Long id) {
        if (labRepository.findByIdForUpdate(id).isEmpty()) {
            throw new BizException("实验室不存在");
        }
        // 全量校验（含历史与未来日期），防止删除后预约悬挂
        long resCount = reservationRepository.countByLabId(id);
        if (resCount > 0) {
            throw new BizException("该实验室存在 " + resCount + " 条预约记录，不允许删除");
        }
        if (deviceRepository.countByLabId(id) > 0) {
            throw new BizException("该实验室下存在设备，请先转移或删除设备");
        }
        labRepository.deleteById(id);
    }

    /**
     * 状态聚合引擎：根据实验室配置与当日预约，计算当前实时状态。
     * 单实验室场景（详情/新建/修改）入口，内部自行查询当日有效预约。
     */
    public String currentStatus(Lab lab) {
        if (!"OPEN".equals(lab.getStatus())) {
            return "MAINTENANCE".equals(lab.getStatus()) ? "维护中" : "已关闭";
        }
        List<Reservation> todayActive = reservationRepository
                .findByLabIdAndDateAndStatusIn(lab.getId(), LocalDate.now(), List.of("PENDING", "APPROVED"));
        return currentStatus(lab, todayActive);
    }

    /**
     * 状态聚合引擎（批量场景入口）：复用调用方已批量取到的当日有效预约，
     * 避免在监控大屏/列表这类聚合查询里对每个实验室重复查库。
     *
     * @param todayActive 该实验室当日的 PENDING/APPROVED 预约（可为 null，视作空）
     */
    public String currentStatus(Lab lab, List<Reservation> todayActive) {
        if (!"OPEN".equals(lab.getStatus())) {
            return "MAINTENANCE".equals(lab.getStatus()) ? "维护中" : "已关闭";
        }
        if (todayActive == null || todayActive.isEmpty()) {
            return "空闲";
        }
        LocalTime now = LocalTime.now();
        for (Reservation r : todayActive) {
            LocalTime s = LocalTime.parse(r.getStartTime());
            LocalTime e = LocalTime.parse(r.getEndTime());
            if (!now.isBefore(s) && now.isBefore(e)) {
                return "使用中";
            }
        }
        for (Reservation r : todayActive) {
            LocalTime s = LocalTime.parse(r.getStartTime());
            long minutes = Duration.between(now, s).toMinutes();
            if (minutes >= 0 && minutes <= 60) {
                return "即将开始";
            }
        }
        return "空闲";
    }

    /**
     * 批量构建 LabDTO：把原先「每个实验室 5 次单条查询」收敛为固定 2 次批量查询
     * （设备按(实验室,状态)分组聚合 + 当日有效预约一次取回），
     * 使 /api/labs 的 SQL 条数不再随实验室数量线性增长。
     */
    private List<LabDTO> toDTOs(List<Lab> labs, LocalDate today) {
        if (labs == null || labs.isEmpty()) {
            return List.of();
        }
        List<Long> ids = labs.stream().map(Lab::getId).collect(Collectors.toList());

        // index 0 = 设备总数, index 1 = 故障+维修中数量
        Map<Long, long[]> deviceAgg = new HashMap<>();
        for (var row : deviceRepository.countGroupedByLabAndStatus(ids)) {
            Long labId = row.labId();
            String st = row.status();
            long cnt = row.total();
            long[] agg = deviceAgg.computeIfAbsent(labId, k -> new long[2]);
            agg[0] += cnt;
            if ("FAULTY".equals(st) || "REPAIRING".equals(st)) {
                agg[1] += cnt;
            }
        }

        Map<Long, List<Reservation>> todayActive = reservationRepository
                .findByLabIdInAndDateAndStatusIn(ids, today, List.of("PENDING", "APPROVED"))
                .stream()
                .collect(Collectors.groupingBy(Reservation::getLabId));

        return labs.stream().map(l -> {
            long[] agg = deviceAgg.getOrDefault(l.getId(), new long[2]);
            List<Reservation> rs = todayActive.getOrDefault(l.getId(), List.of());
            return new LabDTO(l.getId(), l.getCode(), l.getName(), l.getBuilding(), l.getRoom(), l.getCategory(),
                    l.getCapacity(), l.getManager(), l.getPhone(), l.getOpenTime(), l.getCloseTime(),
                    l.getStatus(), l.getDescription(), l.getEquipment(),
                    agg[0], agg[1], rs.size(), currentStatus(l, rs));
        }).collect(Collectors.toList());
    }

    /**
     * 编号唯一性校验。
     *
     * @param excludeId 更新场景传自己的 id，否则「不改编号只改名称」会被自己判成重复
     */
    private void checkCode(String code, Long excludeId) {
        if (code == null || code.isBlank()) {
            throw new BizException("实验室编号不能为空");
        }
        if (code.length() > 30) {
            throw new BizException("实验室编号最长 30 个字符");
        }
        labRepository.findAll().stream()
                .filter(l -> code.equals(l.getCode()) && !l.getId().equals(excludeId))
                .findAny()
                .ifPresent(l -> {
                    throw new BizException("实验室编号已存在");
                });
    }

    /** 实体直收接口的兜底校验：名称必填、文本字段不超数据库列长，避免直接撞 DB 变成 500。 */
    private void validateFields(Lab lab) {
        if (lab.getName() == null || lab.getName().isBlank()) {
            throw new BizException("实验室名称不能为空");
        }
        if (lab.getName().length() > 60) {
            throw new BizException("实验室名称最长 60 个字符");
        }
        if (lab.getDescription() != null && lab.getDescription().length() > 500) {
            throw new BizException("实验室简介最长 500 个字符");
        }
        if (lab.getEquipment() != null && lab.getEquipment().length() > 500) {
            throw new BizException("主要设备最长 500 个字符");
        }
    }

    /** 新建时补默认值。更新路径不用它 —— update 里对每个可空字段各写了一次同样的兜底。 */
    private void fillDefault(Lab lab) {
        if (lab.getCapacity() == null) {
            lab.setCapacity(40);
        }
        if (lab.getOpenTime() == null) {
            lab.setOpenTime("08:00");
        }
        if (lab.getCloseTime() == null) {
            lab.setCloseTime("22:00");
        }
        if (lab.getStatus() == null) {
            lab.setStatus("OPEN");
        }
    }

    /**
     * 校验开放时段与容量。
     *
     * 前端 LabManageView 也做了同样的检查，但那只是「便利」——绕过前端直接调
     * 接口时，服务端必须自己把关，否则会落库出「开放时间晚于关闭时间」这类
     * 自相矛盾的配置，而后果是隐蔽的：该实验室不会被禁用，但它的每一个预约
     * 都会被拒绝，界面上还看不出原因。
     */
    private void validateSchedule(Lab lab) {
        LocalTime open = parseTime(lab.getOpenTime(), "开放时间");
        LocalTime close = parseTime(lab.getCloseTime(), "关闭时间");
        if (!open.isBefore(close)) {
            throw new BizException("关闭时间必须晚于开放时间（当前 " + lab.getOpenTime()
                    + " - " + lab.getCloseTime() + "）");
        }
        if (lab.getCapacity() == null || lab.getCapacity() <= 0) {
            throw new BizException("实验室容量必须大于 0");
        }
    }

    /** 解析 HH:mm；失败时给出带字段名的友好提示，而不是让 LocalTime 抛原始异常。 */
    private LocalTime parseTime(String value, String label) {
        try {
            return LocalTime.parse(value);
        } catch (Exception e) {
            throw new BizException(label + "格式不正确，应为 HH:mm（当前值：" + value + "）");
        }
    }

    /** 空安全的包含匹配。调用方已把 keyword 转小写，这里只需把被匹配值也转小写。 */
    private boolean contains(String value, String keyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(keyword);
    }
}
