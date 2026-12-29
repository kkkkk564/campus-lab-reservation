package com.campus.lab.common;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常处理。
 *
 * 状态码约定：
 * <ul>
 *   <li>BizException（可预期的业务失败）→ 400，msg 为业务层给出的可展示文案；</li>
 *   <li>AuthException（权限不足）→ 403；</li>
 *   <li>参数类错误（校验失败 / 缺少参数 / 类型不匹配 / JSON 解析失败 / 约束违规）→ 400；</li>
 *   <li>未知接口 → 404；请求方法不支持 → 405；</li>
 *   <li>其余未预期异常 → 500，msg 为<b>固定通用文案</b>，异常细节只进服务端日志。</li>
 * </ul>
 *
 * 2026-10-27 补强：此前缺少参数、路径变量类型错误、非法 JSON、未知路由、方法不允许
 * 都会落到兜底分支被误报为 500，前端只能提示「服务器内部错误」。现在逐类映射为
 * 正确的 4xx，并保留可读的提示文案。
 *
 * 注意：JWT 拦截器直接写 401 响应且不进入本切面，因此未登录/令牌过期仍走
 * 前端的 401 分支，不受此处改动影响。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /** 对内对外统一的兜底文案：不含任何异常细节。 */
    private static final String INTERNAL_ERROR_MESSAGE = "服务器内部错误，请稍后重试";

    /** 业务失败 → 400：msg 由业务层给出，是唯一允许直接透给用户的异常文案。 */
    @ExceptionHandler(BizException.class)
    public ResponseEntity<Result<Void>> handleBiz(BizException e) {
        // 业务异常是「可预期的失败」，文案由业务层给出，原样返回给用户。
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Result.error(e.getMessage()));
    }

    /** 权限不足 → 403：与 400 区分开，前端/日志能一眼看出是「角色不对」而不是「参数不对」。 */
    @ExceptionHandler(AuthException.class)
    public ResponseEntity<Result<Void>> handleForbidden(AuthException e) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Result.error(e.getMessage()));
    }

    /** @Valid 校验请求体（DTO）失败 → 400；只取第一条字段错误，避免一次弹出一串提示。 */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Void>> handleValid(MethodArgumentNotValidException e) {
        String msg = "参数错误";
        if (e.getBindingResult() != null && !e.getBindingResult().getFieldErrors().isEmpty()) {
            msg = e.getBindingResult().getFieldErrors().get(0).getDefaultMessage();
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Result.error(msg));
    }

    /** 方法参数上的 @Validated 校验（如 @RequestParam 约束）失败。 */
    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Result<Void>> handleConstraint(ConstraintViolationException e) {
        String msg = "参数错误";
        if (e.getConstraintViolations() != null && !e.getConstraintViolations().isEmpty()) {
            msg = e.getConstraintViolations().iterator().next().getMessage();
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Result.error(msg));
    }

    /** 缺少 @RequestParam 必填参数 → 400，并把参数名回显，方便前端定位。 */
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<Result<Void>> handleMissingParam(MissingServletRequestParameterException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Result.error("缺少必要参数：" + e.getParameterName()));
    }

    /** 路径变量/查询参数类型不匹配（如 id 传了 abc）→ 400，而不是兜底成 500。 */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<Result<Void>> handleTypeMismatch(MethodArgumentTypeMismatchException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Result.error("参数格式不正确：" + e.getName()));
    }

    /** 请求体不是合法 JSON（或字段类型对不上）→ 400；不回显解析细节，避免泄露内部结构。 */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Result<Void>> handleUnreadable(HttpMessageNotReadableException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Result.error("请求体格式不正确，请检查 JSON"));
    }

    /** 接口存在但方法不对（如 GET 打了 POST 接口）→ 405。 */
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<Result<Void>> handleMethodNotSupported(HttpRequestMethodNotSupportedException e) {
        return ResponseEntity.status(HttpStatus.METHOD_NOT_ALLOWED)
                .body(Result.error("不支持的请求方法：" + e.getMethod()));
    }

    /** 路径没有对应的静态资源/接口 → 404；Spring Boot 3 找不到 Handler 时抛的是这个异常。 */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<Result<Void>> handleNoResource(NoResourceFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Result.error("接口不存在"));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Void>> handleUploadSize(MaxUploadSizeExceededException e) {
        // Spring 在进入 Controller 之前就因 multipart 超限抛错，业务层校验来不及执行
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Result.error("附件大小不能超过 10MB"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleOther(Exception e) {
        // 原始异常（含消息与堆栈）只写服务端日志，响应体里绝不带 e.getMessage()
        log.error("服务器内部错误", e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(Result.error(INTERNAL_ERROR_MESSAGE));
    }
}
