package com.campus.lab.repository;

import com.campus.lab.entity.Device;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Mapper
public interface DeviceRepository {
    record LabStatusTotal(Long labId, String status, long total) {}

    Optional<Device> findById(Long id);

    long count();

    int insert(Device value);

    int update(Device value);

    boolean existsById(Long id);

    int deleteById(Long id);

    List<Device> findAll();

    List<Device> findByLabId(Long labId);

    long countByLabId(Long labId);

    List<LabStatusTotal> countGroupedByLabAndStatus(@Param("labIds") Collection<Long> labIds);

    List<StatusTotal> countGroupedByStatus();
}
