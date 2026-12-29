package com.campus.lab.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 设备报修请求体，对应 {@code POST /api/devices/{id}/report}（任何登录用户都可报修）。
 *
 * <p>只收一段故障描述：状态由服务端改写（置 FAULTY），报修人取自令牌的 userName，
 * 报修时间取服务端当前时间，客户端都无法伪造。</p>
 */
public record DeviceReportRequest(

        /** 故障描述，必填，最长 500（与 device.fault_desc 列长一致）；会原样展示在故障清单与 PDF 里。 */
        @NotBlank(message = "故障描述不能为空")
        @Size(max = 500, message = "故障描述最长 500 个字符")
        String description) {
}
