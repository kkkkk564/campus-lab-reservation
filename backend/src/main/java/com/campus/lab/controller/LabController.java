package com.campus.lab.controller;

import com.campus.lab.common.Result;
import com.campus.lab.dto.LabDTO;
import com.campus.lab.dto.ReservationDTO;
import com.campus.lab.entity.Lab;
import com.campus.lab.service.LabService;
import com.campus.lab.util.Auths;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

/**
 * 实验室资源接口，统一前缀 {@code /api/labs}。
 *
 * <p>权限：查询类接口（列表 / 详情 / 日时刻表 / 周时刻表）任何登录用户都可访问；
 * 写操作（新建 / 修改 / 改状态 / 删除）在方法内调用 {@code Auths.requireAdmin}，
 * 非管理员抛 AuthException，由 GlobalExceptionHandler 映射为 HTTP 403。</p>
 */
@RestController
@RequestMapping("/api/labs")
public class LabController {

    private final LabService labService;

    public LabController(LabService labService) {
        this.labService = labService;
    }

    /**
     * 实验室列表（不分页，按 id 升序）。
     *
     * <p>权限：任何登录用户。三个筛选参数都可省略、彼此是「与」关系：
     * keyword 模糊匹配名称 / 编号 / 楼栋 / 房间，category 与 status 为全等匹配
     * （status 取 OPEN / CLOSED / MAINTENANCE）。每条记录都附带设备数、故障设备数、
     * 当日预约数与实时状态文案，前端列表页不再逐行补查。</p>
     */
    @GetMapping
    public Result<List<LabDTO>> list(@RequestParam(required = false) String keyword,
                                     @RequestParam(required = false) String category,
                                     @RequestParam(required = false) String status) {
        return Result.ok(labService.list(keyword, category, status));
    }

    /**
     * 单个实验室详情，字段与列表项一致（同样带派生统计），用于详情弹窗。
     *
     * <p>权限：任何登录用户。id 不存在时报「实验室不存在」（HTTP 400）。</p>
     */
    @GetMapping("/{id}")
    public Result<LabDTO> detail(@PathVariable Long id) {
        return Result.ok(labService.detail(id));
    }

    /**
     * 某实验室某一天的时刻表：只返回状态为 PENDING / APPROVED 的预约，供选时段时看占用。
     *
     * <p>权限：任何登录用户。date 必填，格式 yyyy-MM-dd（{@code @DateTimeFormat} 使它
     * 能从查询串直接绑定到 LocalDate，否则 Spring 只认 ISO 的日期时间串）。
     * 返回按仓库查询顺序，未显式排序；同一天同一实验室不冲突，最多 5 条。</p>
     */
    @GetMapping("/{id}/timetable")
    public Result<List<ReservationDTO>> timetable(@PathVariable Long id,
                                                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return Result.ok(labService.timetable(id, date));
    }

    /**
     * 周预约表：start 为周一（也可传任意日期，返回其起 7 天）。
     * 只返回 PENDING / APPROVED，前端渲染成「星期 × 固定时段」的课程表。
     */
    @GetMapping("/{id}/week")
    public Result<List<ReservationDTO>> week(@PathVariable Long id,
                                             @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate start) {
        return Result.ok(labService.week(id, start));
    }

    /**
     * 新建实验室。
     *
     * <p>权限：管理员。直接收 {@code Lab} 实体，因此没有 Bean Validation，
     * 编号唯一性、名称长度、开放时段与容量都由 LabService 兜底校验。
     * 返回新建后的 {@code LabDTO}（含派生统计）。</p>
     */
    @PostMapping
    public Result<LabDTO> create(@RequestBody Lab lab, HttpServletRequest request) {
        Auths.requireAdmin(request);
        return Result.ok(labService.create(lab));
    }

    /**
     * 修改实验室（全量覆盖 + 默认值补齐）。
     *
     * <p>权限：管理员。服务端会拒绝把容量改到小于「今天及以后已有预约的最大人数」，
     * 也会重新校验开放时段，避免改出「开放晚于关闭」的配置。</p>
     */
    @PutMapping("/{id}")
    public Result<LabDTO> update(@PathVariable Long id, @RequestBody Lab lab, HttpServletRequest request) {
        Auths.requireAdmin(request);
        return Result.ok(labService.update(id, lab));
    }

    /**
     * 单独切换实验室状态（列表页的「开放 / 关闭 / 维护」开关）。
     *
     * <p>权限：管理员。status 只接受 OPEN / CLOSED / MAINTENANCE，其它值报错；
     * 不在该枚举内不会写库。返回 data 为 null。</p>
     */
    @PutMapping("/{id}/status")
    public Result<Void> updateStatus(@PathVariable Long id, @RequestParam String status,
                                     HttpServletRequest request) {
        Auths.requireAdmin(request);
        labService.updateStatus(id, status);
        return Result.ok();
    }

    /**
     * 删除实验室。
     *
     * <p>权限：管理员。存在任何预约记录或名下还有设备时都会被拒（防止预约/设备悬挂），
     * 需先转移设备、清理预约。</p>
     */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id, HttpServletRequest request) {
        Auths.requireAdmin(request);
        labService.delete(id);
        return Result.ok();
    }
}
