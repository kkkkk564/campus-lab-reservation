package com.campus.lab.dto;

/**
 * 监控大屏顶部的指标卡数据，对应 {@code GET /api/stats/overview}，
 * 也是 {@link Dashboard#overview} 那一块。
 *
 * <p>所有数字都是「此刻」的快照：今日类指标按服务器当天日期统计，
 * 设备与用户类指标是全量统计，不受 days 参数影响。</p>
 *
 * @param totalLabs        实验室总数（含关闭 / 维护中的）
 * @param openLabs         配置状态为 OPEN 的实验室数
 * @param inUseLabs        OPEN 且此刻正被占用的实验室数（来自 LabService 的实时状态判定）
 * @param totalDevices     设备总数
 * @param normalDevices    状态 NORMAL 的设备数
 * @param faultyDevices    状态 FAULTY 的设备数
 * @param repairingDevices 状态 REPAIRING 的设备数
 * @param todayTotal       今日预约总条数（所有状态）
 * @param todayApproved    今日状态为 APPROVED 的条数（含已结束的，库里状态未变）
 * @param todayPending     今日待审批条数
 * @param activeUsers      启用状态的用户数
 * @param pendingApprovals 全库待审批总数，审批页红点用它
 */
public record Overview(long totalLabs, long openLabs, long inUseLabs, long totalDevices, long normalDevices,
                       long faultyDevices, long repairingDevices, long todayTotal, long todayApproved,
                       long todayPending, long activeUsers, long pendingApprovals) {
}
