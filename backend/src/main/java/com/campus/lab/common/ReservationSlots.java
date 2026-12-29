package com.campus.lab.common;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * 全校统一的固定预约时段。
 *
 * 规则调整：不再允许学生自选任意起止时间，只能从以下 5 个时段中选择。
 * 服务端与前端共用同一份口径（前端常量在 {@code frontend/src/utils/slots.js}）。
 *
 * <b>双份常量的坑</b>：这份列表和前端 slots.js 是两份独立数据，没有接口下发。
 * 改时段必须两处同时改——前端只负责把选项渲染出来，真正的裁决在这里的 {@link #find}：
 * 起止字符串与列表不完全一致就直接抛 BizException，用户看到的是「预约时间必须选择固定时段」。
 * 同理，窗口天数改动见 {@link ReservationWindow}（后端配置 + 前端 LabsView 的 MAX_ADVANCE_DAYS）。
 */
public final class ReservationSlots {

    /** 单个时段：start / end 均为 "HH:mm" 字符串，直接落库到 reservation.start_time / end_time。 */
    public record Slot(String start, String end) {
    }

    /** 5 个固定时段，顺序即前端下拉框与时刻表的展示顺序（按上午→晚上排）。 */
    private static final List<Slot> SLOTS = List.of(
            new Slot("08:15", "09:50"),
            new Slot("10:10", "11:45"),
            new Slot("14:30", "16:05"),
            new Slot("16:25", "18:00"),
            new Slot("19:30", "21:05")
    );

    /** 工具类禁止实例化：只有静态方法和常量。 */
    private ReservationSlots() {
    }

    /** 返回不可变列表（SLOTS 由 List.of 构造），调用方无法篡改全局时段表。 */
    public static List<Slot> all() {
        return SLOTS;
    }

    /** 严格匹配：起止时间必须与某个固定时段完全一致。 */
    public static Optional<Slot> find(String start, String end) {
        if (start == null || end == null) {
            return Optional.empty();
        }
        // 只去首尾空白，不做 "9:00" → "09:00" 之类的宽容匹配：格式必须由前端/校验保证
        String s = start.trim();
        String e = end.trim();
        return SLOTS.stream()
                .filter(slot -> slot.start().equals(s) && slot.end().equals(e))
                .findFirst();
    }

    /** 用于错误提示：08:15-09:50、10:10-11:45、… */
    public static String description() {
        return SLOTS.stream()
                .map(slot -> slot.start() + "-" + slot.end())
                .collect(Collectors.joining("、"));
    }
}
