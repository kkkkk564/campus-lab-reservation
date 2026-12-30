package com.campus.lab.repository;

import com.campus.lab.entity.Lab;
import org.apache.ibatis.annotations.Mapper;

import java.util.List;
import java.util.Optional;

@Mapper
public interface LabRepository {
    Optional<Lab> findById(Long id);

    long count();

    int insert(Lab value);

    int update(Lab value);

    boolean existsById(Long id);

    int deleteById(Long id);

    List<Lab> findAll();

    Optional<Lab> findByIdForShare(Long id);

    Optional<Lab> findByIdForUpdate(Long id);
}
