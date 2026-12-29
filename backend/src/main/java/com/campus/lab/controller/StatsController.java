package com.campus.lab.controller;

import com.campus.lab.common.Result;
import com.campus.lab.dto.Dashboard;
import com.campus.lab.dto.LabUsage;
import com.campus.lab.dto.Overview;
import com.campus.lab.dto.StatusCount;
import com.campus.lab.dto.TrendPoint;
import com.campus.lab.service.StatsService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 监控大屏的统计数据接口，统一前缀 {@code /api/stats}。
 *
 * <p>权限：<b>只要求登录</b>，未做管理员限制（大屏对所有角色开放），数据本身是全站聚合、
 * 不含任何个人隐私字段。days 参数统一夹到 7~60 天，默认 14。</p>
 *
 * <p>四组数据分别喂给大屏的四块图：overview → 顶部指标卡；trends → 预约趋势折线图；
 * labUsage → 实验室使用时长排行柱状图；statusDistribution → 预约状态分布饼图。
 * 另有 dashboard 把四者合成一次请求，字段结构与四个单接口完全一致。</p>
 */
@RestController
@RequestMapping("/api/stats")
public class StatsController {

    private final StatsService statsService;

    public StatsController(StatsService statsService) {
        this.statsService = statsService;
    }

    /**
     * 顶部指标卡：实验室总数 / 开放数 / 使用中、设备总数与三态分布、
     * 今日预约总数与已通过/待审批、启用用户数、全库待审批数。
     *
     * <p>权限：仅登录。全部是「此刻」的快照，无参数。</p>
     */
    @GetMapping("/overview")
    public Result<Overview> overview() {
        return Result.ok(statsService.overview());
    }

    /**
     * 预约趋势折线图数据：区间内每天一个点，含当天预约总数与已通过数，缺数据补 0。
     *
     * <p>权限：仅登录。days 默认 14、被夹到 7~60，返回条数恒等于 days（含今天）。</p>
     */
    @GetMapping("/trends")
    public Result<List<TrendPoint>> trends(@RequestParam(defaultValue = "14") int days) {
        return Result.ok(statsService.trends(clampDays(days)));
    }

    /**
     * 实验室使用时长排行（横向柱状图）：每个实验室在区间内的已通过预约条数、
     * 累计小时数与利用率百分比，按小时数降序。
     *
     * <p>权限：仅登录。days 默认 14、夹到 7~60；利用率分母用各实验室自己的开放时长。</p>
     */
    @GetMapping("/lab-usage")
    public Result<List<LabUsage>> labUsage(@RequestParam(defaultValue = "14") int days) {
        return Result.ok(statsService.labUsage(clampDays(days)));
    }

    /**
     * 预约状态分布饼图：固定返回五项「已完成 / 已生效 / 待审批 / 已驳回 / 已取消」，
     * 顺序固定、无数据时计数为 0（前端图例不会跳动）。
     *
     * <p>权限：仅登录。「已完成」= APPROVED 且已过结束时间，「已生效」= APPROVED 且未结束，
     * 与 ReservationDTO#displayStatus、{@code ?status=} 过滤保持同一口径。</p>
     */
    @GetMapping("/status-distribution")
    public Result<List<StatusCount>> statusDistribution() {
        return Result.ok(statsService.statusDistribution());
    }

    /**
     * 监控大屏聚合接口：一次返回大屏所需的四块数据，
     * 替代前端原先的 4 次并行请求。四个单接口保持不变、仍可单独调用。
     *
     * <p>权限：仅登录。结果走名为 "stats" 的 Caffeine 缓存（TTL 默认 30 秒，见 CacheConfig），
     * 与四个单接口不同：任一会改变统计数据的写操作都会清空该缓存。</p>
     */
    @GetMapping("/dashboard")
    public Result<Dashboard> dashboard(@RequestParam(defaultValue = "14") int days) {
        return Result.ok(statsService.dashboard(clampDays(days)));
    }

    /** 与 /trends、/lab-usage 既有的区间限制保持一致（7~60 天）。 */
    private int clampDays(int days) {
        return Math.min(Math.max(days, 7), 60);
    }
}
