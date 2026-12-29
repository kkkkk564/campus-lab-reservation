package com.campus.lab.dto;

import com.campus.lab.entity.Device;
import com.campus.lab.entity.Lab;

import java.time.LocalDateTime;

/**
 * 设备的对外视图，用于 {@code GET /api/devices} 分页列表、故障清单与 PDF 导出。
 *
 * <p>labName 由 {@code of(...)} 用已批量取回的 Lab 填充，避免逐条回查实验室。</p>
 *
 * @param id           设备主键
 * @param labId        所属实验室 id
 * @param labName      所属实验室名称，关联不到时为空串
 * @param name         设备名称（最长 60）
 * @param model        型号（最长 255）
 * @param status       NORMAL 正常 / FAULTY 故障 / REPAIRING 维修中 / SCRAPPED 已报废
 * @param purchaseDate 购置日期字符串，选填（不参与状态计算）
 * @param price        价格，选填
 * @param remark       备注（最长 300）
 * @param faultDesc    故障描述，报修时写入；恢复正常时被清空，报废时保留作为原因
 * @param reportBy     报修人姓名，取自报修时的登录用户名
 * @param reportAt     报修时间
 * @param createdAt    入库时间
 */
public record DeviceDTO(Long id, Long labId, String labName, String name, String model, String status,
                        String purchaseDate, Double price, String remark, String faultDesc, String reportBy,
                        LocalDateTime reportAt, LocalDateTime createdAt) {

    /** 实体 → DTO；lab 为 null（实验室已被删）时 labName 退化为空串，不抛异常。 */
    public static DeviceDTO of(Device d, Lab lab) {
        return new DeviceDTO(d.getId(), d.getLabId(), lab != null ? lab.getName() : "",
                d.getName(), d.getModel(), d.getStatus(), d.getPurchaseDate(), d.getPrice(), d.getRemark(),
                d.getFaultDesc(), d.getReportBy(), d.getReportAt(), d.getCreatedAt());
    }
}
