package com.campus.lab.repository;

import com.campus.lab.entity.Announcement;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;
import java.util.Optional;

@Mapper
public interface AnnouncementRepository {
    Optional<Announcement> findById(Long id);

    long count();

    int insert(Announcement value);

    int update(Announcement value);

    boolean existsById(Long id);

    int deleteById(Long id);

    List<Announcement> findAllByOrderByPinnedDescCreatedAtDesc();
}
