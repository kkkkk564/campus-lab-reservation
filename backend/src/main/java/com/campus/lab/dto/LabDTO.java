package com.campus.lab.dto;

/**
 * 实验室列表 / 详情的返回结构，由 LabService#toDTOs 批量组装
 * （{@code GET /api/labs}、{@code GET /api/labs/{id}}，以及新建/修改后的回显）。
 *
 * <p>除实验室自身字段外，还拼了 4 个派生字段（deviceCount / faultyCount /
 * todayReservations / currentStatus），让列表页一次拿全，不必逐行再查设备与预约。</p>
 *
 * @param id                实验室主键
 * @param code              实验室编号（唯一，最长 30）
 * @param name              名称（最长 60）
 * @param building          所在楼栋
 * @param room              房间号
 * @param category          分类，如种子数据里的「计算机」，按全等匹配筛选
 * @param capacity          容量（人数），预约人数不得超过它
 * @param manager           负责人姓名
 * @param phone             负责人电话
 * @param openTime          开放时间 HH:mm，预约时段必须落在其内
 * @param closeTime         关闭时间 HH:mm，必须晚于 openTime
 * @param status            配置状态：OPEN 开放 / CLOSED 关闭 / MAINTENANCE 维护中
 * @param description       简介
 * @param equipment         主要设备描述
 * @param deviceCount       该实验室设备总数（不受筛选影响）
 * @param faultyCount       故障 + 维修中的设备数（FAULTY + REPAIRING）
 * @param todayReservations 当日有效预约条数（PENDING + APPROVED）
 * @param currentStatus     实时状态中文文案：使用中 / 即将开始（60 分钟内）/ 空闲 / 维护中 / 已关闭
 */
public record LabDTO(Long id, String code, String name, String building, String room, String category,
                     Integer capacity, String manager, String phone, String openTime, String closeTime,
                     String status, String description, String equipment,
                     long deviceCount, long faultyCount, long todayReservations, String currentStatus) {
}
