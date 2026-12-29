package com.campus.lab.dto;

import java.util.List;

/**
 * 监控大屏聚合响应：把原先 4 次独立请求
 * （/stats/overview、/stats/trends、/stats/lab-usage、/stats/status-distribution）
 * 合并为一次请求，减少 HTTP 往返与每请求一次的鉴权查询。
 *
 * 各字段的结构与对应单接口的返回完全一致，四个单接口仍然保留可用。
 *
 * @param overview           顶部指标卡：实验室 / 设备 / 今日预约 / 用户四组数字
 * @param trends             折线图「近 N 天预约趋势」：每天一个点，total 与 approved 两条线
 * @param labUsage           柱状图「实验室使用时长排行」：按 hours 降序
 * @param statusDistribution 饼图「预约状态分布」：中文图例 + 条数
 */
public record Dashboard(Overview overview,
                        /** 折线图「近 N 天预约趋势」：每天一个点，total 与 approved 两条线。 */
                        List<TrendPoint> trends,
                        /** 柱状图「实验室使用时长排行」：按 hours 降序。 */
                        List<LabUsage> labUsage,
                        /** 饼图「预约状态分布」：中文图例 + 条数，五项固定顺序。 */
                        List<StatusCount> statusDistribution) {
}
