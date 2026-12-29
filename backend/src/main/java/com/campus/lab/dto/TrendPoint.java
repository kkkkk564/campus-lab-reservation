package com.campus.lab.dto;

/**
 * 预约趋势图的一个点，对应 {@code GET /api/stats/trends?days=}，
 * 也是大屏「近 N 天预约趋势」折线图（MonitorView 的 renderTrends）的数据源。
 *
 * <p>区间为 [今天-(days-1), 今天]，days 由 StatsController 夹到 7~60，缺数据的日期补 0，
 * 因此返回条数恒等于 days。</p>
 *
 * @param date     日期 yyyy-MM-dd，X 轴刻度
 * @param total    当天全部预约条数（含已驳回 / 已取消）
 * @param approved 当天状态为 APPROVED 的条数（含已结束的，库里状态未变，不按 FINISHED 派生）
 */
public record TrendPoint(String date, long total, long approved) {
}
