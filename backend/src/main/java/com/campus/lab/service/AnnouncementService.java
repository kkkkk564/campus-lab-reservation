package com.campus.lab.service;

import com.campus.lab.common.BizException;
import com.campus.lab.dto.PageResult;
import com.campus.lab.entity.Announcement;
import com.campus.lab.repository.AnnouncementRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * 公告：置顶优先、同权重按发布时间倒序的列表，以及增删改。
 *
 * 排序交给 {@link AnnouncementRepository#findAllByOrderByPinnedDescCreatedAtDesc()} 在 SQL 侧完成，
 * 再由 {@link PageResult} 在「已排好序的全量结果」上切片：顺序先定、后分页，翻页才不会串位。
 *
 * 无缓存：公告不在大屏统计口径内，读多写少但量级很小，直接查库更简单，也少一处失效点。
 * 权限边界由控制器把守——读接口所有登录用户可用，写接口 {@code Auths.requireAdmin}。
 */
@Service
public class AnnouncementService {

    private final AnnouncementRepository announcementRepository;

    public AnnouncementService(AnnouncementRepository announcementRepository) {
        this.announcementRepository = announcementRepository;
    }

    /** 公告分页：置顶在前，其余按发布时间倒序；page/size 由 PageResult 夹到合法范围。 */
    public PageResult<Announcement> list(int page, int size) {
        return PageResult.of(announcementRepository.findAllByOrderByPinnedDescCreatedAtDesc(), page, size);
    }

    /**
     * 发布公告。
     *
     * 以下字段由服务端接管，不信客户端：
     * id 强制置空（否则带上一个已存在的 id 提交就成了覆盖别人的公告）；
     * publisher 取当前登录用户的姓名（令牌里的，防伪造发布人）；
     * createdAt 用服务器当前时间（客户端时间不可信，也保证排序稳定）。
     * pinned 为 null 一律按 false 处理，避免库里出现 NULL 导致排序行为不确定。
     *
     * 副作用：写 announcement 表；不在统计口径内，无需清 stats 缓存。
     */
    @Transactional
    public Announcement create(String publisher, Announcement body) {
        validate(body);
        body.setId(null);
        body.setPublisher(publisher);
        body.setPinned(Boolean.TRUE.equals(body.getPinned()));
        body.setCreatedAt(java.time.LocalDateTime.now());
        announcementRepository.insert(body);
        return body;
    }

    /**
     * 编辑公告：只允许改标题、内容、置顶。
     *
     * publisher 与 createdAt 刻意不覆盖：谁在什么时候发布的属于既成事实，
     * 若允许修改，编辑一次公告就会把时间刷新到今天，排序逻辑随之被悄悄篡改。
     *
     * 副作用：写 announcement 表。
     */
    @Transactional
    public Announcement update(Long id, Announcement body) {
        Announcement a = announcementRepository.findById(id)
                .orElseThrow(() -> new BizException("公告不存在"));
        validate(body);
        a.setTitle(body.getTitle());
        a.setContent(body.getContent());
        a.setPinned(Boolean.TRUE.equals(body.getPinned()));
        announcementRepository.update(a);
        return a;
    }

    /** 标题与内容长度在服务端兜底：实体直收时 Bean Validation 不会生效，超长会撞数据库报 500。 */
    private void validate(Announcement body) {
        String title = body.getTitle();
        if (title == null || title.isBlank()) {
            throw new BizException("公告标题不能为空");
        }
        if (title.length() > 150) {
            throw new BizException("公告标题最长 150 个字符");
        }
        if (body.getContent() != null && body.getContent().length() > 2000) {
            throw new BizException("公告内容最长 2000 个字符");
        }
    }

    /**
     * 删除公告：物理删除，先确认存在再删。
     * 不存在时报 400 而不是静默成功，前端才能提示「可能已被他人删除」。
     *
     * 副作用：写 announcement 表。
     */
    @Transactional
    public void delete(Long id) {
        if (!announcementRepository.existsById(id)) {
            throw new BizException("公告不存在");
        }
        announcementRepository.deleteById(id);
    }
}
