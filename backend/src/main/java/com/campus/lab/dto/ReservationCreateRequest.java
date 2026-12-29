package com.campus.lab.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * 新建预约请求体，对应 {@code POST /api/reservations}（ReservationController#create）。
 *
 * <p>只有 {@code @NotNull}/{@code @NotBlank} 这类「形状」校验在这里做；日期窗口、固定时段、
 * 开放时间、容量、时段冲突、附件归属都在 ReservationService#create 里逐条校验，
 * 因此本类不出现 {@code @Future} 之类的注解（窗口是「今天起 14 天」，不是简单的未来）。</p>
 */
public record ReservationCreateRequest(

        /** 目标实验室 id；必须存在且 status=OPEN，Service 会先对该行加悲观写锁再校验。 */
        @NotNull(message = "请选择实验室")
        Long labId,

        /** 预约标题，最长 100，用于冲突提示与列表展示（如「算法课设小组讨论」）。 */
        @NotBlank(message = "预约标题不能为空")
        @Size(max = 100, message = "预约标题最长 100 个字符")
        String title,

        /** 用途说明，选填，最长 500；审批时给管理员看。 */
        @Size(max = 500, message = "用途说明最长 500 个字符")
        String purpose,

        /** 使用日期；只能是今天起 14 天内（含今天），越界由 ReservationService#create 拒绝。 */
        @NotNull(message = "请选择日期")
        LocalDate date,

        /** 开始时间 HH:mm；必须与 5 个固定时段之一的 start 完全一致（ReservationSlots）。 */
        @NotBlank(message = "请选择开始时间")
        String startTime,

        /** 结束时间 HH:mm；必须与同一时段的 end 配对，不接受任意区间。 */
        @NotBlank(message = "请选择结束时间")
        String endTime,

        /** 使用人数，至少 1，且不得超过实验室容量（容量校验在 Service）。 */
        @NotNull(message = "请填写使用人数")
        @Min(value = 1, message = "使用人数至少为 1")
        Integer headcount,

        // 导师同意书的存储 key，必填——没有导师同意书不允许提交预约。
        // 先调 POST /api/uploads 拿到 key 再随预约提交；key 形如 u<ownerId>_<32位hex>.<ext>，
        // 其中 ownerId 是上传者 id，Service 用 FileStorageService#ownedBy 校验前缀与文件真实存在，
        // 因此拿到别人的 key 也挂不到自己的预约上。
        /** 先调 POST /api/uploads 拿到 key，再随预约一起提交 */
        @NotBlank(message = "请上传导师同意书")
        String attachmentKey,

        /** 原始文件名，仅用于展示与下载时回填（Service 会 trim 并按 200 截断），不参与磁盘路径。 */
        @NotBlank(message = "请上传导师同意书")
        @Size(max = 200, message = "附件名最长 200 个字符")
        String attachmentName) {
}
