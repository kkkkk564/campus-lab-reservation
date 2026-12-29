package com.campus.lab.dto;

/**
 * 预约状态分布饼图的一项，对应 {@code GET /api/stats/status-distribution}。
 *
 * <p>注意 {@code status} 不是数据库枚举，而是已经翻译好的中文文案
 * （已完成 / 已生效 / 待审批 / 已驳回 / 已取消），前端直接当图例用。
 * 「已完成」与「已生效」由 APPROVED 按结束时间派生，口径与 ReservationDTO#displayStatus 一致。</p>
 *
 * @param status 中文状态名
 * @param count  该状态的预约条数
 */
public record StatusCount(String status, long count) {
}
