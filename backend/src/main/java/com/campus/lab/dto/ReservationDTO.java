package com.campus.lab.dto;

import com.campus.lab.entity.Lab;
import com.campus.lab.entity.Reservation;
import com.campus.lab.entity.User;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

/**
 * 预约的对外视图，用于我的预约列表、审批列表、单实验室日/周时刻表。
 *
 * <p>由 {@code of(...)} 把 Reservation + Lab + User 拍平成一个对象，避免前端再发额外的关联查询。</p>
 *
 * <p><b>displayStatus 是派生状态，口径必须全系统一致</b>：数据库里只有 5 种原始状态
 * （WAITLISTED / PENDING / APPROVED / REJECTED / CANCELLED），而 APPROVED 且已过「日期 + 结束时间」
 * 的记录在展示上要变成 FINISHED（已完成）。同一口径出现在三处，改一处必须同步三处：</p>
 * <ol>
 *   <li>前端筛选（MyReservationsView 的状态单选，按 displayStatus 口径理解）；</li>
 *   <li>后端 {@code GET /api/reservations?status=} 过滤（ReservationService#matchStatus）；</li>
 *   <li>大屏状态分布饼图（StatsService#statusDistribution 的「已完成 / 已生效」）。</li>
 * </ol>
 *
 * @param id             预约主键，取消 / 审批 / 下载附件都靠它
 * @param labId          实验室 id
 * @param labName        实验室名称，关联不到时为空串而非 null
 * @param room           房间号，同上
 * @param userId         申请人 id
 * @param username       申请人登录名；时刻表接口不传 User，此时为空串
 * @param name           申请人姓名；同上
 * @param title          预约标题
 * @param purpose        用途说明，可能为 null
 * @param date           使用日期
 * @param startTime      开始时间 HH:mm 字符串（固定时段之一）
 * @param endTime        结束时间 HH:mm 字符串
 * @param headcount      使用人数
 * @param status         数据库里的原始状态，前端做业务判断时用这个
 * @param displayStatus  展示状态 = status，但 APPROVED 且已过结束时变为 FINISHED
 * @param reviewComment  审批意见，未审批时为 null
 * @param reviewedBy     审批人姓名（落库时取管理员 name）
 * @param reviewedAt     审批时间
 * @param createdAt      提交时间
 * @param attachmentName 导师同意书原始文件名；下载走 {@code /api/reservations/{id}/attachment}
 */
public record ReservationDTO(Long id, Long labId, String labName, String room, Long userId, String username,
                             String name, String title, String purpose, LocalDate date, String startTime, String endTime,
                             Integer headcount, String status, String displayStatus, String reviewComment,
                             String reviewedBy, LocalDateTime reviewedAt, LocalDateTime createdAt,
                             String attachmentName, Long queuePosition, LocalDateTime promotedAt) {

    /**
     * 实体 → DTO 转换，同时计算 displayStatus。
     *
     * <p>判定用「日期 + endTime」组成的时间点与当前时刻比较，严格早于才算完成：
     * 恰好等于结束时刻的那一瞬间仍算 APPROVED。与 ReservationService#endBeforeNow、
     * StatsService#statusDistribution 用的是同一个比较方式（isBefore）。</p>
     *
     * @param lab 关联实验室，可为 null（关联丢失时字段退化为空串）
     * @param u   申请人，可为 null（时刻表场景不需要申请人信息）
     */
    public static ReservationDTO of(Reservation r, Lab lab, User u) {
        String display = r.getStatus();
        if ("APPROVED".equals(r.getStatus())) {
            LocalDateTime end = LocalDateTime.of(r.getDate(), LocalTime.parse(r.getEndTime()));
            if (end.isBefore(LocalDateTime.now())) {
                display = "FINISHED";
            }
        }
        return new ReservationDTO(
                r.getId(), r.getLabId(),
                lab != null ? lab.getName() : "", lab != null ? lab.getRoom() : "",
                r.getUserId(),
                u != null ? u.getUsername() : "", u != null ? u.getName() : "",
                r.getTitle(), r.getPurpose(), r.getDate(), r.getStartTime(), r.getEndTime(),
                r.getHeadcount(), r.getStatus(), display,
                r.getReviewComment(), r.getReviewedBy(), r.getReviewedAt(), r.getCreatedAt(),
                r.getAttachmentName(), r.getQueuePosition(), r.getPromotedAt());
    }
}
