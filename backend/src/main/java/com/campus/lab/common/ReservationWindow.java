package com.campus.lab.common;

import java.time.LocalDate;

/**
 * 预约日期窗口：只能预约「今天起 N 天内」的日期（含今天），类似车票预售期。
 *
 * 例：N = 14 时，今天 2026-10-27 最晚可约到 2026-11-09（今天 + 13 天，共 14 个日历日）。
 *
 * <b>双份常量的坑</b>：天数 N 不是写死在这里，而是由
 * {@code app.reservation.max-advance-days}（默认 14，环境变量 RESERVATION_MAX_ADVANCE_DAYS）注入，
 * 前端另有同值常量 {@code MAX_ADVANCE_DAYS = 14}（{@code frontend/src/views/LabsView.vue}）。
 * 改规则要同时改配置与前端常量，否则前端日历允许选、后端却拒绝（或反之）。
 */
public final class ReservationWindow {

    /** 工具类禁止实例化。 */
    private ReservationWindow() {
    }

    /**
     * 窗口内最晚可预约的日期 = 今天 + (天 - 1)。
     * 减 1 是因为「含今天」：14 天窗口是今天到第 13 天后，而不是第 14 天后。
     * Math.max(1, days) 兜住配置成 0 或负数的情况，至少还能约今天。
     */
    public static LocalDate latest(LocalDate today, int days) {
        int span = Math.max(1, days);
        return today.plusDays(span - 1L);
    }

    /** 判断日期是否落在窗口内（含首尾）；date 为 null 时返回 false，省去调用方判空。 */
    public static boolean contains(LocalDate date, LocalDate today, int days) {
        return date != null && !date.isBefore(today) && !date.isAfter(latest(today, days));
    }

    /** 用于错误提示，带上最晚日期，方便用户直接改期。 */
    public static String description(LocalDate today, int days) {
        int span = Math.max(1, days);
        return "只能预约今天起 " + span + " 天内的日期（含今天，最晚 " + latest(today, span) + "）";
    }
}
