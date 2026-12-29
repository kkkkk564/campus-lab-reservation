package com.campus.lab.repository;

import com.campus.lab.entity.Announcement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/**
 * 公告表访问入口。
 *
 * 排序口径固定在方法名里：先按 pinned 倒序（true 在前），再按创建时间倒序。
 * 表数据量小，全表取回后在内存分页（PageResult），没有分页查询。
 */
public interface AnnouncementRepository extends JpaRepository<Announcement, Long> {

    /** 置顶优先 + 最新在前；前端公告列表与后台管理共用同一个顺序。 */
    List<Announcement> findAllByOrderByPinnedDescCreatedAtDesc();
}
