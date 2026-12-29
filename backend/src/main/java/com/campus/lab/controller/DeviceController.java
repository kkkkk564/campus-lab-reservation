package com.campus.lab.controller;

import com.campus.lab.common.Result;
import com.campus.lab.dto.DeviceDTO;
import com.campus.lab.dto.DeviceReportRequest;
import com.campus.lab.dto.PageResult;
import com.campus.lab.entity.Device;
import com.campus.lab.service.DevicePdfService;
import com.campus.lab.service.DeviceService;
import com.campus.lab.util.Auths;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * 设备管理与报修接口，统一前缀 {@code /api/devices}。
 *
 * <p>权限：列表与报修任何登录用户可用；新建 / 修改 / 删除 / 标记修复 / 导出故障 PDF
 * 都在方法内调 {@code Auths.requireAdmin}，非管理员得到 HTTP 403。
 * 报修人姓名取自令牌 userName，客户端无法冒充他人报修。</p>
 */
@RestController
@RequestMapping("/api/devices")
public class DeviceController {

    private final DeviceService deviceService;
    private final DevicePdfService devicePdfService;

    public DeviceController(DeviceService deviceService, DevicePdfService devicePdfService) {
        this.deviceService = deviceService;
        this.devicePdfService = devicePdfService;
    }

    /**
     * 设备分页列表（跨实验室）。
     *
     * <p>权限：任何登录用户。keyword 模糊匹配设备名 / 型号 / 所属实验室名，
     * status 全等匹配（NORMAL / FAULTY / REPAIRING / SCRAPPED），labId 精确定位某个实验室；
     * 三个条件为「与」关系，都省略则返回全部设备，按 id 升序。
     * 分页参数 page 从 1 起、size 默认 10 / 上限 100。</p>
     */
    @GetMapping
    public Result<PageResult<DeviceDTO>> list(@RequestParam(required = false) String keyword,
                                              @RequestParam(required = false) String status,
                                              @RequestParam(required = false) Long labId,
                                              @RequestParam(defaultValue = "1") int page,
                                              @RequestParam(defaultValue = "10") int size) {
        return Result.ok(deviceService.page(keyword, status, labId, page, size));
    }

    /**
     * 导出全部「故障 / 维修中」设备及其报修详情为 PDF（管理员）。
     *
     * 前端以 Blob 方式下载：Content-Disposition 用 RFC 5987 的 filename* 传中文文件名，
     * 避免 Tomcat 默认 ISO-8859-1 编码把文件名写成乱码。
     */
    @GetMapping("/faults/pdf")
    public ResponseEntity<byte[]> exportFaultPdf(HttpServletRequest request) {
        Auths.requireAdmin(request);
        byte[] pdf = devicePdfService.renderFaultDevices(deviceService.faults());
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"));
        String filename = "故障设备报修清单-" + stamp + ".pdf";
        String encoded = URLEncoder.encode(filename, StandardCharsets.UTF_8).replace("+", "%20");
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename*=UTF-8''" + encoded)
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdf);
    }

    /**
     * 新增设备。
     *
     * <p>权限：管理员。直接收 {@code Device} 实体（无 Bean Validation），
     * 名称长度、所属实验室存在性、状态枚举由 DeviceService 校验；
     * status 省略时默认 NORMAL。返回落库后的 {@code DeviceDTO}（含 labName）。</p>
     */
    @PostMapping
    public Result<DeviceDTO> create(@RequestBody Device device, HttpServletRequest request) {
        Auths.requireAdmin(request);
        return Result.ok(deviceService.create(device));
    }

    /**
     * 修改设备。
     *
     * <p>权限：管理员。status 传了才会改，且只接受四个枚举值；把状态改回 NORMAL 时
     * 会顺带清空故障描述 / 报修人 / 报修时间（与「标记修复」同一口径），
     * 改成 SCRAPPED 则保留故障描述作为报废原因。</p>
     */
    @PutMapping("/{id}")
    public Result<DeviceDTO> update(@PathVariable Long id, @RequestBody Device device,
                                    HttpServletRequest request) {
        Auths.requireAdmin(request);
        return Result.ok(deviceService.update(id, device));
    }

    /**
     * 删除设备。
     *
     * <p>权限：管理员。设备与预约之间没有外键关联，因此不做占用校验，直接删除。</p>
     */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id, HttpServletRequest request) {
        Auths.requireAdmin(request);
        deviceService.delete(id);
        return Result.ok();
    }

    /**
     * 报修设备（学生 / 管理员都可以提交）。
     *
     * <p>权限：任何登录用户。报修人取令牌里的 userName、报修时间取服务端当前时间；
     * 状态被置为 FAULTY 并写入故障描述。已报废（SCRAPPED）或已在故障/维修流程中的设备会被拒，
     * 避免重复开工单。</p>
     */
    @PostMapping("/{id}/report")
    public Result<Void> report(@PathVariable Long id, @Valid @RequestBody DeviceReportRequest req,
                               HttpServletRequest request) {
        deviceService.report(Auths.userName(request), id, req);
        return Result.ok();
    }

    /**
     * 标记设备已修复。
     *
     * <p>权限：管理员。状态置回 NORMAL 并清空故障描述 / 报修人 / 报修时间，
     * 与「编辑时把状态改回正常」共用同一段清理逻辑。</p>
     */
    @PutMapping("/{id}/repair")
    public Result<Void> repair(@PathVariable Long id, HttpServletRequest request) {
        Auths.requireAdmin(request);
        deviceService.repair(id);
        return Result.ok();
    }
}
