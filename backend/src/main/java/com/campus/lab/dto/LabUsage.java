package com.campus.lab.dto;

/**
 * 单个实验室的使用情况，对应 {@code GET /api/stats/lab-usage?days=}，
 * 也是大屏「实验室使用时长排行（近 N 天 · 小时）」横向柱状图的数据源。
 *
 * <p>列表按 {@code hours} 降序返回，前端可直接按下标顺序渲染。</p>
 *
 * @param labId        实验室 id
 * @param name         实验室名称
 * @param reservations 区间内该实验室状态为 APPROVED 的预约条数
 * @param hours        这些预约的时长合计（小时，保留 1 位小数）
 * @param utilization  利用率百分比 = hours / (该实验室每日开放时长 × days) × 100，
 *                     上限截到 100，保留 1 位小数；开放时长解析失败时按每日 14 小时兜底
 */
public record LabUsage(Long labId, String name, long reservations, double hours, double utilization) {
}
