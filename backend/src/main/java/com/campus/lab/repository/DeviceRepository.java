package com.campus.lab.repository;

import com.campus.lab.entity.Device;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

/**
 * 设备表访问入口。
 *
 * 聚合类查询返回 {@code Object[]} 而不是造 DTO：JPQL 的列投影在接口上没法直接映射成 record，
 * 用数组最省事；调用方按约定下标取值（[labId, status, count] / [status, count]），
 * 改 select 顺序时必须同步改调用方，这一点没有编译期保护。
 */
public interface DeviceRepository extends JpaRepository<Device, Long> {

    /**
     * 按实验室取设备清单。
     * 注意：当前设备列表是在内存里过滤的（要支持跨表搜实验室名），本方法暂未被调用。
     */
    List<Device> findByLabId(Long labId);

    /** 某实验室的设备数量，删除实验室前用来拦「还有设备挂着」的情况。 */
    long countByLabId(Long labId);

    /**
     * 批量聚合设备数量：按 (实验室, 状态) 分组，一次查询替代「每实验室 3 次 count」的 N+1。
     * 返回 [labId, status, count]。
     *
     * 走 idx_device_lab；只传本次要展示的实验室 id（列表页是全部、详情页就一个），
     * 而不是把整张 device 表拉出来在内存里分组。
     */
    @Query("select d.labId, d.status, count(d) from Device d where d.labId in :labIds group by d.labId, d.status")
    List<Object[]> countGroupedByLabAndStatus(@Param("labIds") Collection<Long> labIds);

    /**
     * 全局设备状态分布聚合，返回 [status, count]，替代多次 countByStatus。
     *
     * 在数据库侧 group by，只返回几行（状态种类有限），比把设备实体全查进内存再统计省得多；
     * 走 idx_device_status。
     */
    @Query("select d.status, count(d) from Device d group by d.status")
    List<Object[]> countGroupedByStatus();
}
