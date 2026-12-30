package com.campus.lab.controller;

import com.campus.lab.common.Result;
import com.campus.lab.dto.PageResult;
import com.campus.lab.dto.ReservationCreateRequest;
import com.campus.lab.dto.ReservationDTO;
import com.campus.lab.dto.ReviewRequest;
import com.campus.lab.service.ReservationService;
import com.campus.lab.util.Auths;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.core.io.Resource;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

/**
 * 预约接口，统一前缀 {@code /api/reservations}。
 *
 * <p>权限模型：提交与取消都按「本人」鉴权（userId 取自令牌，管理员可代为取消）；
 * {@code scope=all} 的全局列表与审批接口仅管理员可用；下载导师同意书为本人或管理员。
 * 越权时抛 BizException（HTTP 400）或 AuthException（HTTP 403）。</p>
 */
@RestController
@RequestMapping("/api/reservations")
public class ReservationController {

    private final ReservationService reservationService;

    public ReservationController(ReservationService reservationService) {
        this.reservationService = reservationService;
    }

    @GetMapping("/window")
    public Result<java.util.Map<String, Object>> window() {
        return Result.ok(reservationService.bookingWindow());
    }

    /**
     * 预约分页列表，「我的预约」与「预约审批」两个页面共用。
     *
     * <p>权限：任何登录用户。scope=all 且当前角色是 ADMIN 时返回全库预约，
     * 否则一律只返回自己的预约（学生传 scope=all 无效，仍只看自己的）。
     * 排序固定为「日期倒序、开始时间倒序」，过滤在内存完成后才切片分页。</p>
     *
     * <p>status 按 displayStatus 的口径过滤（与前端筛选、大屏状态分布必须一致）：
     * FINISHED = APPROVED 且已过结束时间；APPROVED = APPROVED 且未结束；
     * PENDING / REJECTED / CANCELLED 按原始状态全等匹配；不传则不过滤。
     * date 是使用日期（yyyy-MM-dd，可选）。page 从 1 起，size 默认 10、最大 100。</p>
     */
    @GetMapping
    public Result<PageResult<ReservationDTO>> list(@RequestParam(required = false) String scope,
                                                   @RequestParam(required = false) String status,
                                                   @RequestParam(required = false)
                                                   @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date,
                                                   @RequestParam(required = false) Long reservationId,
                                                   @RequestParam(required = false) String keyword,
                                                   @RequestParam(required = false) String view,
                                                   @RequestParam(defaultValue = "1") int page,
                                                   @RequestParam(defaultValue = "10") int size,
                                                   HttpServletRequest request) {
        return Result.ok(reservationService.list(Auths.userId(request), Auths.role(request),
                scope, status, date, page, size, reservationId, keyword, view));
    }

    /**
     * 提交预约申请。
     *
     * <p>权限：任何登录用户，申请人固定为令牌中的 userId（管理员也走同一入口）。
     * 服务端依次校验：实验室存在且 OPEN、日期在今天起 14 天内、起止时间必须与 5 个
     * 固定时段之一完全一致、落在实验室开放时间内、当天不能约已开始的时段、
     * 人数不超过容量、时段不冲突、附件 key 归属本人。新记录状态固定为 PENDING。</p>
     *
     * <p>返回带实验室名、申请人信息与 displayStatus 的 {@code ReservationDTO}。</p>
     */
    @PostMapping
    public Result<ReservationDTO> create(@Valid @RequestBody ReservationCreateRequest req,
                                         HttpServletRequest request) {
        return Result.ok(reservationService.create(Auths.userId(request), req));
    }

    /** 仅在用户明确选择候补时入队。普通预约接口仍会返回时段冲突。 */
    @PostMapping("/waitlist")
    public Result<ReservationDTO> waitlist(@Valid @RequestBody ReservationCreateRequest req,
                                           HttpServletRequest request) {
        return Result.ok(reservationService.joinWaitlist(Auths.userId(request), req));
    }

    /**
     * 下载「导师同意书」：本人或管理员可读。
     * 用 inline + RFC 5987 文件名，图片/PDF 可直接在浏览器预览，Word 会走下载。
     */
    @GetMapping("/{id}/attachment")
    public ResponseEntity<Resource> attachment(@PathVariable Long id, HttpServletRequest request) {
        // 用 ResponseEntity 而不是 Result：附件要返回二进制流，且需自定义 Content-Disposition / Content-Type
        ReservationService.Attachment attachment = reservationService.loadAttachment(
                Auths.userId(request), Auths.role(request), id);
        ContentDisposition disposition = ContentDisposition.inline()
                .filename(attachment.fileName(), StandardCharsets.UTF_8)
                .build();
        MediaType mediaType = MediaTypeFactory.getMediaType(attachment.fileName())
                .orElse(MediaType.APPLICATION_OCTET_STREAM);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(mediaType)
                .body(attachment.resource());
    }

    /**
     * 取消预约。
     *
     * <p>权限：本人或管理员（学生只能取消自己的，管理员可取消任意预约）。
     * 仅 PENDING / APPROVED 可取消；日期已过、或当天已到开始时间之后都会被拒。
     * 取消后状态变为 CANCELLED 且不可恢复，该时段立即释放给他人预约。</p>
     */
    @PutMapping("/{id}/cancel")
    public Result<Void> cancel(@PathVariable Long id, HttpServletRequest request) {
        reservationService.cancel(Auths.userId(request), Auths.role(request), id);
        return Result.ok();
    }

    /**
     * 审批预约：一个接口承担通过、驳回、撤销已通过三种动作，由 {@code action} 区分。
     *
     * <p>权限：管理员（requireAdmin，否则 403）。审批人姓名取令牌里的 userName 写入
     * reviewedBy，审批时间取服务端当前时间，都不接受客户端传入。
     * PENDING 可 approve / reject；APPROVED 只能 reject 且要求尚未开始；
     * 通过时会重新检查时段冲突（并发的两条 PENDING 只可能通过一条）。</p>
     */
    @PutMapping("/{id}/review")
    public Result<Void> review(@PathVariable Long id, @Valid @RequestBody ReviewRequest req,
                               HttpServletRequest request) {
        Auths.requireAdmin(request);
        reservationService.review(Auths.userName(request), id, req);
        return Result.ok();
    }
}
