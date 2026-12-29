package com.campus.lab.common;

/**
 * 统一响应体，所有 Controller 的返回值都被它包一层，前端只按 {@code code} 分支。
 *
 * 泛型 {@code T} 是 data 的类型：无返回值的接口用 {@code Result<Void>}，
 * 列表用 {@code Result<List<Xxx>>}，避免每个接口各造一个响应类。
 *
 * 约定：{@code code=0} 成功；非 0 失败——业务失败固定为 1（前端只弹 msg），
 * 401/429 由拦截器与限流过滤器直接写出裸 JSON（此时请求还没进入 Controller，用不上本类）。
 * 用静态工厂而不是 new，是为了让「成功码 0 / 失败码 1」只在这一个文件里定义。
 */
public class Result<T> {

    /** 0 = 成功；1 = 业务失败；401/429 仅出现在拦截器、过滤器手写的响应里 */
    private int code;
    /** 给用户看的提示文案，失败时由 GlobalExceptionHandler 统一填充 */
    private String msg;
    /** 业务数据；失败时为 null */
    private T data;

    /** 无参构造保留给 Jackson 反序列化（如测试里把响应体读回对象）。 */
    public Result() {
    }

    public Result(int code, String msg, T data) {
        this.code = code;
        this.msg = msg;
        this.data = data;
    }

    /** 成功且无数据：删除、改状态这类只关心成败的接口用。 */
    public static <T> Result<T> ok() {
        return new Result<>(0, "ok", null);
    }

    /** 成功并携带数据；大多数查询接口走这个重载。 */
    public static <T> Result<T> ok(T data) {
        return new Result<>(0, "ok", data);
    }

    /**
     * 业务失败：HTTP 状态码仍是 400（由 GlobalExceptionHandler 决定），
     * 这里只负责把 body 里的 code 置成 1，前端据此弹 msg 并 reject。
     */
    public static <T> Result<T> error(String msg) {
        return new Result<>(1, msg, null);
    }

    public int getCode() {
        return code;
    }

    public void setCode(int code) {
        this.code = code;
    }

    public String getMsg() {
        return msg;
    }

    public void setMsg(String msg) {
        this.msg = msg;
    }

    public T getData() {
        return data;
    }

    public void setData(T data) {
        this.data = data;
    }
}
