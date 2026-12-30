package com.campus.lab.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 审批请求体，对应 {@code PUT /api/reservations/{id}/review}（仅管理员）。
 *
 * <p>同一接口同时承担「通过」「驳回」「撤销已通过」三种动作，靠 {@code action} 区分：
 * PENDING 仅在开始前可 approve，始终可 reject；APPROVED 仅在开始前可 reject。</p>
 */
public record ReviewRequest(

        /** 审批动作，只接受 {@code approve} / {@code reject}（小写，区分大小写），其它值报错而非静默忽略。 */
        @NotBlank(message = "审批动作不能为空")
        String action,

        /** 审批意见，选填，最长 300；会连同审批人与审批时间一起落库，学生端可见。 */
        @Size(max = 300, message = "审批意见最长 300 个字符")
        String comment) {
}
