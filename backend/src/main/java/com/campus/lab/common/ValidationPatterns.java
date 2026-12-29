package com.campus.lab.common;

/**
 * 表单校验正则常量。
 *
 * 注册与个人中心都要校验电话/邮箱，抽到这里共用，避免两处口径漂移
 * （之前 {@code ReservationDTO.displayStatus} 就是因为同类逻辑写了两遍而分叉过）。
 *
 * 用法：Dto 字段上 {@code @Pattern(regexp = ValidationPatterns.PHONE, message = "...")}，
 * 注解的 regexp 要求编译期常量，所以这里只能是 {@code static final String}，不能改成方法。
 */
public final class ValidationPatterns {

    /** 可留空；填写时须为 1[3-9] 开头共 11 位手机号。 */
    public static final String PHONE = "^$|^1[3-9]\\d{9}$";

    /**
     * 可留空；填写时要求域名含点。
     * 叠加正则的原因：Hibernate 的 {@code @Email} 会放行 {@code a@b}、{@code user@localhost}
     * 这类无点域名，与前端规则不一致。
     */
    public static final String EMAIL = "^$|^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$";

    private ValidationPatterns() {
    }
}
