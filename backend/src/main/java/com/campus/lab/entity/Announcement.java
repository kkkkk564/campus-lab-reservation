package com.campus.lab.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * 系统公告（表 announcement）：管理员发布，所有登录用户可见。
 *
 * 没有额外索引：公告数量少，列表用 findAll 后按「置顶 + 时间倒序」全表排序即可，
 * 加索引的收益还不如省下的写入开销。排序口径写在 Repository 方法名里
 * （findAllByOrderByPinnedDescCreatedAtDesc），不要在这里再叠 @OrderBy。
 */
@Entity
@Table(name = "announcement")
public class Announcement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** 标题，≤150 字符，必填。 */
    @Column(nullable = false, length = 150)
    private String title;

    /** 正文，最长 2000 字符；纯文本，前端用 white-space: pre-wrap 保留换行，不解析 HTML。 */
    @Column(length = 2000)
    private String content;

    /** 发布人姓名（Auths.userName 写入），不是用户 id。 */
    private String publisher;

    /** 是否置顶：列表排序的第一关键字，置顶的排在最前。 */
    private Boolean pinned = false;

    /** 发布时间，实体默认值写入；列表按它倒序（最新的在前）。 */
    private LocalDateTime createdAt = LocalDateTime.now();

    public Announcement() {
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getPublisher() {
        return publisher;
    }

    public void setPublisher(String publisher) {
        this.publisher = publisher;
    }

    public Boolean getPinned() {
        return pinned;
    }

    public void setPinned(Boolean pinned) {
        this.pinned = pinned;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
