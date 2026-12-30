package com.campus.lab.entity;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 预约单（表 reservation）：系统的核心业务实体，一条记录 = 某实验室某天某个固定时段的一次申请。
 *
 * 状态共 5 种：WAITLISTED / PENDING / APPROVED / REJECTED / CANCELLED；前端看到的「已完成」是由
 * APPROVED + 结束时间已过派生出来的（见 ReservationDTO#displayStatus），不写库。
 * 占用规则：PENDING 与 APPROVED 都占时段，冲突判定为「同实验室、同日期、时间区间重叠」。
 *
 * 时间列存 "HH:mm" 字符串而不是 SQL TIME：写入的值就是 ReservationSlots 里的固定字符串，
 * 读出来可直接与常量、前端提交值比对，时刻表也能原样展示。
 * 代价是数据库层不方便比较时间，所以「是否已完成」只能在应用层判断
 * （见 ReservationRepository#findApprovedDateAndEndTime，那是专门为此投影两列的方法）。
 *
 * 与 Lab / User 只存 id、由服务层批量关联：列表页需要批量拼装 DTO，避免懒加载与 N+1；
 * 库里仍有 fk_reservation_lab / fk_reservation_user 两个外键保证引用完整。
 */
public class Reservation {

    private Long id;

    // 当前位次只在查询时计算，递补时间与状态变更一起持久化。
    private Long queuePosition;
    private LocalDateTime promotedAt;

    public Long getQueuePosition() {
        return queuePosition;
    }

    public void setQueuePosition(Long queuePosition) {
        this.queuePosition = queuePosition;
    }

    public LocalDateTime getPromotedAt() {
        return promotedAt;
    }

    public void setPromotedAt(LocalDateTime promotedAt) {
        this.promotedAt = promotedAt;
    }

    /** 实验室 id（外键 lab.id）。预约写入时先锁定配置与时段。 */
    private Long labId;

    /** 预约人 id（外键 sys_user.id）。权限校验以它为准：学生只能看/取消自己的预约。 */
    private Long userId;

    /** 预约用途标题，≤100 字符，冲突提示里会带上它，方便判断是谁占了时段。 */
    private String title;

    /** 详细用途说明，≤500 字符，选填。 */
    private String purpose;

    /** 预约日期（只到天）；可约范围由 ReservationWindow 限制在今天起 14 天内。 */
    private LocalDate date;

    /** HH:mm */
    private String startTime;

    /** HH:mm */
    private String endTime;

    /** 使用人数，默认 1；不能超过 Lab.capacity（容量缩小后不追溯已有预约）。 */
    private Integer headcount = 1;

    /** WAITLISTED / PENDING / APPROVED / REJECTED / CANCELLED */
    private String status = "PENDING";

    /** 审批意见，≤300 字符；驳回时说明原因，通过时可为空。 */
    private String reviewComment;

    /** 审批人姓名（不是 id）：审批记录要长期可读，不随账号变动。 */
    private String reviewedBy;

    /** 审批时间；「已通过但未开始」的预约可被重新驳回，靠它与开始时间一起判断。 */
    private LocalDateTime reviewedAt;

    /** 导师同意书原始文件名（展示与下载用） */
    private String attachmentName;

    /** 导师同意书在 upload-dir 下的存储 key，形如 u&lt;ownerId&gt;_&lt;32位hex&gt;.&lt;ext&gt;。 */
    private String attachmentKey;

    /** 创建时间，实体默认值写入。 */
    private LocalDateTime createdAt = LocalDateTime.now();

    public Reservation() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getLabId() {
        return labId;
    }

    public void setLabId(Long labId) {
        this.labId = labId;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getPurpose() {
        return purpose;
    }

    public void setPurpose(String purpose) {
        this.purpose = purpose;
    }

    public LocalDate getDate() {
        return date;
    }

    public void setDate(LocalDate date) {
        this.date = date;
    }

    public String getStartTime() {
        return startTime;
    }

    public void setStartTime(String startTime) {
        this.startTime = startTime;
    }

    public String getEndTime() {
        return endTime;
    }

    public void setEndTime(String endTime) {
        this.endTime = endTime;
    }

    public Integer getHeadcount() {
        return headcount;
    }

    public void setHeadcount(Integer headcount) {
        this.headcount = headcount;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getReviewComment() {
        return reviewComment;
    }

    public void setReviewComment(String reviewComment) {
        this.reviewComment = reviewComment;
    }

    public String getReviewedBy() {
        return reviewedBy;
    }

    public void setReviewedBy(String reviewedBy) {
        this.reviewedBy = reviewedBy;
    }

    public LocalDateTime getReviewedAt() {
        return reviewedAt;
    }

    public void setReviewedAt(LocalDateTime reviewedAt) {
        this.reviewedAt = reviewedAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public String getAttachmentName() {
        return attachmentName;
    }

    public void setAttachmentName(String attachmentName) {
        this.attachmentName = attachmentName;
    }

    public String getAttachmentKey() {
        return attachmentKey;
    }

    public void setAttachmentKey(String attachmentKey) {
        this.attachmentKey = attachmentKey;
    }
}
