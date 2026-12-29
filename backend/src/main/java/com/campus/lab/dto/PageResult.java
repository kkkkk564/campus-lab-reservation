package com.campus.lab.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * 统一分页返回结构。
 *
 * <p>page 从 1 开始；size 夹在 1~100。前端所有列表页都按这个结构消费：
 * {@code { items, total, page, size, totalPages }}。</p>
 *
 * @param items      当前页数据（新建的 ArrayList 副本，不与入参共享引用）
 * @param total      过滤后的总条数，不是本页条数
 * @param page       实际生效的页码，已把小于 1 的值抬到 1
 * @param size       实际生效的每页条数，已夹到 1~100
 * @param totalPages 总页数，total 为 0 时为 0（前端需按 0 处理空列表）
 */
public record PageResult<T>(List<T> items, long total, int page, int size, int totalPages) {

    /**
     * 对「已过滤好的全量列表」做内存分页切片。
     *
     * <p>归一化规则：page 小于 1 抬到 1；size 小于 1 抬到 1、大于 100 压到 100
     * （10 这个默认值由各 Controller 的 {@code defaultValue = "10"} 给出，本方法只兜底）。
     * 页码**上界不回落**：page 超过 totalPages 时不会自动改成最后一页，而是返回空 items
     * 并原样带回请求的 page，由前端依据 totalPages 自行纠正。</p>
     */
    public static <T> PageResult<T> of(List<T> all, int page, int size) {
        int p = Math.max(page, 1);
        int s = Math.min(Math.max(size, 1), 100);
        int total = all == null ? 0 : all.size();
        int from = Math.min((p - 1) * s, total);
        int to = Math.min(from + s, total);
        List<T> items = all == null ? List.of() : new ArrayList<>(all.subList(from, to));
        int totalPages = total == 0 ? 0 : (int) Math.ceil(total / (double) s);
        return new PageResult<>(items, total, p, s, totalPages);
    }
}
