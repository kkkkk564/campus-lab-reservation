package com.campus.lab.common;

/**
 * 业务异常：表示「参数或状态不允许」，由 GlobalExceptionHandler 映射为 HTTP 400。
 *
 * message 会原样返回给前端直接展示，所以文案要写成用户能看懂的一句话
 * （如「时段冲突：… 已被占用」），不要塞堆栈或英文错误码。
 * 权限不足请抛 {@link AuthException}（403），技术性故障请直接抛运行时异常走 500 兜底。
 */
public class BizException extends RuntimeException {

    /** 不保留 cause：业务失败是预期分支，不需要堆栈；需要时另加重载即可。 */
    public BizException(String message) {
        super(message);
    }
}
