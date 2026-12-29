package com.campus.lab.controller;

import com.campus.lab.common.Result;
import com.campus.lab.dto.PageResult;
import com.campus.lab.entity.Announcement;
import com.campus.lab.service.AnnouncementService;
import com.campus.lab.util.Auths;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 公告接口，统一前缀 {@code /api/announcements}。
 *
 * <p>权限：浏览列表任何登录用户可用；新建 / 修改 / 删除仅管理员（方法内 requireAdmin）。
 * 发布人取令牌里的 userName，不接受客户端传入。</p>
 */
@RestController
@RequestMapping("/api/announcements")
public class AnnouncementController {

    private final AnnouncementService announcementService;

    public AnnouncementController(AnnouncementService announcementService) {
        this.announcementService = announcementService;
    }

    /**
     * 公告分页列表。
     *
     * <p>权限：任何登录用户。排序固定为「置顶优先、再按创建时间倒序」，
     * 因此置顶公告永远出现在第一页最前。page 从 1 起、size 默认 10 / 上限 100。
     * 返回的是 {@code Announcement} 实体本身（字段少，无需再包 DTO）。</p>
     */
    @GetMapping
    public Result<PageResult<Announcement>> list(@RequestParam(defaultValue = "1") int page,
                                                 @RequestParam(defaultValue = "10") int size) {
        return Result.ok(announcementService.list(page, size));
    }

    /**
     * 发布公告。
     *
     * <p>权限：管理员。publisher 强制覆盖为当前登录人姓名、createdAt 取服务端时间，
     * 请求体里带的 id / publisher / createdAt 都会被忽略；pinned 不传按 false 处理。
     * 标题必填（≤150）、内容 ≤2000 由 AnnouncementService 兜底校验。</p>
     */
    @PostMapping
    public Result<Announcement> create(@RequestBody Announcement body, HttpServletRequest request) {
        Auths.requireAdmin(request);
        return Result.ok(announcementService.create(Auths.userName(request), body));
    }

    /**
     * 修改公告。
     *
     * <p>权限：管理员。只覆盖标题、内容与置顶标记；发布人和发布时间保持原值，
     * 因此「编辑」不会改变列表里的排序位置。</p>
     */
    @PutMapping("/{id}")
    public Result<Announcement> update(@PathVariable Long id, @RequestBody Announcement body,
                                       HttpServletRequest request) {
        Auths.requireAdmin(request);
        return Result.ok(announcementService.update(id, body));
    }

    /**
     * 删除公告。
     *
     * <p>权限：管理员。公告没有下游引用，直接物理删除、不可恢复。</p>
     */
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id, HttpServletRequest request) {
        Auths.requireAdmin(request);
        announcementService.delete(id);
        return Result.ok();
    }
}
