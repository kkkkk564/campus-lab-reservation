package com.campus.lab.controller;

import com.campus.lab.common.Result;
import com.campus.lab.service.FileStorageService;
import com.campus.lab.util.Auths;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * 通用附件上传（目前用于预约时的「导师同意书」）。
 * 需要登录令牌：/api/** 全部经过 JwtInterceptor。
 */
@RestController
@RequestMapping("/api/uploads")
public class FileController {

    private final FileStorageService fileStorageService;

    public FileController(FileStorageService fileStorageService) {
        this.fileStorageService = fileStorageService;
    }

    /**
     * 上传附件，返回 {key,name,size}；key 在提交预约时一并带上。
     * 文件归属当前登录用户（key 带用户前缀），别人拿到 key 也无法挂到自己的预约上。
     *
     * <p>服务端的三道限制（都在 FileStorageService#save 里）：</p>
     * <ul>
     *   <li>类型白名单：扩展名只能是 jpg/jpeg/png/gif/bmp/webp/doc/docx/pdf；</li>
     *   <li>大小上限 10MB（Spring 的 multipart 上限也在同一量级，超限时由
     *       GlobalExceptionHandler 在进入本方法前就返回「附件大小不能超过 10MB」）；</li>
     *   <li>magic bytes 校验：扩展名可随意改，必须再看文件头确认真实类型，
     *       内容与扩展名不符直接拒绝。</li>
     * </ul>
     *
     * <p>返回体：key 为磁盘名 {@code u<ownerId>_<32位hex>.<ext>}，name 是清洗后的原始文件名
     * （去掉路径、控制字符，最长 120，空则回落为「导师同意书」），size 为字节数。</p>
     */
    @PostMapping
    public Result<FileStorageService.StoredFile> upload(@RequestParam("file") MultipartFile file,
                                                        HttpServletRequest request) {
        return Result.ok(fileStorageService.save(file, Auths.userId(request)));
    }
}
