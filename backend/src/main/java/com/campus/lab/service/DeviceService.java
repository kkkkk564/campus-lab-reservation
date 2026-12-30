package com.campus.lab.service;

import com.campus.lab.common.BizException;
import com.campus.lab.dto.DeviceDTO;
import com.campus.lab.dto.DeviceReportRequest;
import com.campus.lab.dto.PageResult;
import com.campus.lab.entity.Device;
import com.campus.lab.entity.Lab;
import com.campus.lab.repository.DeviceRepository;
import com.campus.lab.repository.LabRepository;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 设备台账：查询 / 分页、增删改、报修、标记修复，以及「故障设备」的统一口径。
 *
 * 状态机（四个取值）：
 * <ul>
 *   <li>NORMAL（正常）→ 报修 → FAULTY（故障）→ 标记修复 → NORMAL；</li>
 *   <li>REPAIRING（维修中）没有独立入口，由管理员在「编辑」里手工置入，表示已送修；</li>
 *   <li>SCRAPPED（已报废）不进入维修流程：报修会被拒绝，但「编辑」仍可把它改回其它状态。</li>
 * </ul>
 *
 * 故障口径固定为 FAULTY + REPAIRING：{@link #faults()} 是 PDF 导出的唯一数据源，
 * 前端「故障设备」弹窗用同一组状态值过滤，两处必须同口径，否则弹窗 3 台、PDF 2 台。
 *
 * 依赖 {@link DeviceRepository} 与 {@link LabRepository}（校验所属实验室、回填实验室名）。
 * 权限由控制器把关：增删改与「标记修复」需管理员，「报修」任何登录用户都可提交。
 * 写操作统一 {@code @CacheEvict("stats")}：大屏的设备总数 / 正常 / 故障 / 维修中都取自本表。
 */
@Service
public class DeviceService {

    private final DeviceRepository deviceRepository;
    private final LabRepository labRepository;

    public DeviceService(DeviceRepository deviceRepository, LabRepository labRepository) {
        this.deviceRepository = deviceRepository;
        this.labRepository = labRepository;
    }

    /**
     * 设备列表（不分页）：按实验室 / 状态 / 关键词过滤，关键词同时命中设备名、型号、实验室名。
     *
     * 三个条件都可由前端任意组合，其中「实验室名」在另一张表，SQL 层要么 join 要么子查询，
     * 而设备总量只有百级，故先 {@code findAll()} 再在内存里过滤。
     * 必须先建好 labId → Lab 的映射：一次查询替代逐条查实验室，避免 N+1。
     * 末尾按 id 升序，让分页切片稳定（否则数据库返回顺序变化会导致翻页重复/漏项）。
     */
    public List<DeviceDTO> list(String keyword, String status, Long labId) {
        Map<Long, Lab> labs = labRepository.findAll().stream()
                .collect(Collectors.toMap(Lab::getId, Function.identity()));
        return deviceRepository.findAll().stream()
                .filter(d -> labId == null || labId.equals(d.getLabId()))
                .filter(d -> status == null || status.isBlank() || status.equals(d.getStatus()))
                .filter(d -> {
                    if (keyword == null || keyword.isBlank()) {
                        return true;
                    }
                    String k = keyword.trim().toLowerCase(Locale.ROOT);
                    Lab lab = labs.get(d.getLabId());
                    return contains(d.getName(), k) || contains(d.getModel(), k)
                            || (lab != null && contains(lab.getName(), k));
                })
                .map(d -> DeviceDTO.of(d, labs.get(d.getLabId())))
                .sorted(Comparator.comparing(DeviceDTO::id))
                .collect(Collectors.toList());
    }

    /** 列表分页：过滤仍在 Java 层完成（涉及跨表实验室名搜索），这里只做切片。 */
    public PageResult<DeviceDTO> page(String keyword, String status, Long labId, int page, int size) {
        return PageResult.of(list(keyword, status, labId), page, size);
    }

    /**
     * 故障 / 维修中的设备清单，按报修时间升序（先报的先修）。
     *
     * 为什么单独抽一个方法：PDF 导出必须与界面看到的是同一批设备，
     * 若两边各写一套过滤条件，一旦有人只改了一处（比如加了 SCRAPPED）就会出现
     * 「弹窗 3 台、导出 2 台」这种最难解释的数据对不上。
     *
     * 注意：前端弹窗是取 /devices 第一页（size ≤ 100）后在前端按同一状态值过滤的，
     * 设备总数超过 100 台时两边数量仍可能不同——那种情况下以 PDF（全量）为准。
     *
     * reportAt 可能为空（历史导入的数据没有报修时间），用 nullsLast 排到末尾，
     * 避免 {@code Comparator.naturalOrder()} 遇到 null 直接抛 NPE。
     */
    public List<DeviceDTO> faults() {
        Comparator<LocalDateTime> nullsLast = Comparator.nullsLast(Comparator.naturalOrder());
        return list(null, null, null).stream()
                .filter(d -> "FAULTY".equals(d.status()) || "REPAIRING".equals(d.status()))
                .sorted(Comparator.comparing(DeviceDTO::reportAt, nullsLast))
                .toList();
    }

    /**
     * 新增设备。
     *
     * 校验顺序：所属实验室必须存在 → 名称必填 / 文本长度兜底 → 状态缺省为 NORMAL。
     * 状态若显式给出也要过白名单，防止直接调接口写入一个界面上渲染不出来的状态。
     *
     * 副作用：写 device 表；清空 stats 缓存（设备总数与状态分布会变）。
     */
    @CacheEvict(cacheNames = "stats", allEntries = true)
    @Transactional
    public DeviceDTO create(Device d) {
        checkLab(d.getLabId());
        validateFields(d);
        fillDefault(d);
        deviceRepository.insert(d);
        return DeviceDTO.of(d, labRepository.findById(d.getLabId()).orElse(null));
    }

    /**
     * 编辑设备（全字段覆盖，status 除外）。
     *
     * status 传 null 表示「本次不改状态」——前端编辑框若漏传不该把设备状态清空；
     * 传了值则必须过白名单。改回 NORMAL 时顺手清掉故障工单，见下面注释。
     *
     * 副作用：写 device 表；清空 stats 缓存。
     */
    @CacheEvict(cacheNames = "stats", allEntries = true)
    @Transactional
    public DeviceDTO update(Long id, Device body) {
        Device d = deviceRepository.findById(id)
                .orElseThrow(() -> new BizException("设备不存在"));
        checkLab(body.getLabId());
        validateFields(body);
        d.setLabId(body.getLabId());
        d.setName(body.getName());
        d.setModel(body.getModel());
        if (body.getStatus() != null) {
            validateStatus(body.getStatus());
            d.setStatus(body.getStatus());
            // 状态被改回「正常」时一并清掉故障工单信息，否则会留下
            // 「状态=正常，却仍有故障描述/报修人，界面上还挂着『故障详情』按钮」的矛盾数据。
            // 这样「编辑改回正常」与「标记修复」两条路径的口径就完全一致了。
            // 只在 NORMAL 时清理：SCRAPPED（已报废）保留故障描述作为原因记录，便于日后回查。
            if ("NORMAL".equals(d.getStatus())) {
                clearFault(d);
            }
        }
        d.setPurchaseDate(body.getPurchaseDate());
        d.setPrice(body.getPrice());
        d.setRemark(body.getRemark());
        deviceRepository.update(d);
        return DeviceDTO.of(d, labRepository.findById(d.getLabId()).orElse(null));
    }

    /**
     * 删除设备（物理删除）。
     *
     * 没有引用检查：预约只关联实验室、不关联具体设备，所以删设备不会产生悬挂外键。
     * 若 id 不存在则报 400 而不是静默成功——前端能据此判断「刷新后已被别人删掉」。
     *
     * 副作用：写 device 表；清空 stats 缓存。
     */
    @CacheEvict(cacheNames = "stats", allEntries = true)
    @Transactional
    public void delete(Long id) {
        if (!deviceRepository.existsById(id)) {
            throw new BizException("设备不存在");
        }
        deviceRepository.deleteById(id);
    }

    /**
     * 报修：把设备置为 FAULTY，并记录故障描述、报修人、报修时间。
     *
     * 允许的前置状态只有 NORMAL：已报废的设备报修没有意义；
     * 已在 FAULTY / REPAIRING 的设备再报一次会覆盖上一次的描述和报修人，等于丢掉原工单。
     * 所以两种「维修流程中」的状态都直接拒绝，让调用方看到明确的 400 而不是默默改数据。
     *
     * 报修人是当前登录用户的姓名（由控制器从令牌取），不接受客户端传值，避免冒名。
     * 学生也能调本接口：设备坏了谁都该能报，修复权限仍然只在管理员手里。
     *
     * 副作用：写 device 表；清空 stats 缓存（故障数 +1、正常数 -1）。
     */
    @CacheEvict(cacheNames = "stats", allEntries = true)
    @Transactional
    public void report(String reporter, Long id, DeviceReportRequest req) {
        Device d = deviceRepository.findById(id)
                .orElseThrow(() -> new BizException("设备不存在"));
        if ("SCRAPPED".equals(d.getStatus())) {
            throw new BizException("该设备已报废，无需报修");
        }
        if ("FAULTY".equals(d.getStatus()) || "REPAIRING".equals(d.getStatus())) {
            throw new BizException("该设备已在维修流程中");
        }
        d.setStatus("FAULTY");
        d.setFaultDesc(req.description());
        d.setReportBy(reporter);
        d.setReportAt(LocalDateTime.now());
        deviceRepository.update(d);
    }

    /**
     * 标记修复：状态置回 NORMAL，同时清空故障工单（描述 / 报修人 / 报修时间）。
     *
     * 与 {@link #update} 里「编辑改回正常」走同一个 {@link #clearFault}，
     * 保证两条入口产出的数据形态完全一致。
     *
     * 现状说明：本方法不校验前置状态，FAULTY / REPAIRING / 甚至 SCRAPPED 都能被标成 NORMAL，
     * 界面上入口只对前两者显示，实际拦截依赖前端。管理员若把报废设备误标为正常，
     * 只能再通过编辑改回 SCRAPPED。
     *
     * 副作用：写 device 表；清空 stats 缓存。
     */
    @CacheEvict(cacheNames = "stats", allEntries = true)
    @Transactional
    public void repair(Long id) {
        Device d = deviceRepository.findById(id)
                .orElseThrow(() -> new BizException("设备不存在"));
        d.setStatus("NORMAL");
        clearFault(d);
        deviceRepository.update(d);
    }

    /**
     * 清空故障工单信息（故障描述 / 报修人 / 报修时间）。
     * 「标记修复」与「编辑把状态改回正常」共用这份实现，避免两条路径的口径再次分叉。
     */
    private void clearFault(Device d) {
        d.setFaultDesc(null);
        d.setReportBy(null);
        d.setReportAt(null);
    }

    /** 所属实验室必须真实存在：设备表只有 lab_id 外键，前端下拉被绕过时这里兜住。 */
    private void checkLab(Long labId) {
        if (labId == null || labRepository.findById(labId).isEmpty()) {
            throw new BizException("所属实验室不存在");
        }
    }

    /** 状态白名单：四个取值与前端下拉、PDF 文案一一对应，多一个少一个都会出现「未知状态」标签。 */
    private void validateStatus(String status) {
        if (!List.of("NORMAL", "FAULTY", "REPAIRING", "SCRAPPED").contains(status)) {
            throw new BizException("设备状态不合法，仅支持 NORMAL / FAULTY / REPAIRING / SCRAPPED");
        }
    }

    /** 实体直收接口的兜底校验：名称必填、文本字段不超数据库列长，避免直接撞 DB 变成 500。 */
    private void validateFields(Device d) {
        if (d.getName() == null || d.getName().isBlank()) {
            throw new BizException("设备名称不能为空");
        }
        if (d.getName().length() > 60) {
            throw new BizException("设备名称最长 60 个字符");
        }
        if (d.getModel() != null && d.getModel().length() > 255) {
            throw new BizException("设备型号最长 255 个字符");
        }
        if (d.getRemark() != null && d.getRemark().length() > 300) {
            throw new BizException("备注最长 300 个字符");
        }
        if (d.getFaultDesc() != null && d.getFaultDesc().length() > 500) {
            throw new BizException("故障描述最长 500 个字符");
        }
    }

    /** 新增时的状态兜底：不传就按 NORMAL；传了仍要校验，避免落库一个非法值。 */
    private void fillDefault(Device d) {
        if (d.getStatus() == null) {
            d.setStatus("NORMAL");
        } else {
            validateStatus(d.getStatus());
        }
    }

    private boolean contains(String value, String keyword) {
        return value != null && value.toLowerCase(Locale.ROOT).contains(keyword);
    }
}
