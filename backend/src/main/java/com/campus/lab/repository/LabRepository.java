package com.campus.lab.repository;

import com.campus.lab.entity.Lab;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

/**
 * 实验室表访问入口。
 *
 * 除了常规 CRUD，这里承担一个额外职责：提供「实验室行锁」，作为预约并发控制的
 * 第一把锁。约定顺序是「先锁 lab 行、再锁 reservation 行」，所有涉及时段占用的
 * 写操作都必须遵守，否则两个事务以相反顺序取锁会死锁。
 */
public interface LabRepository extends JpaRepository<Lab, Long> {

    /**
     * 悲观写锁读取实验室行（SELECT ... FOR UPDATE）。
     * 预约创建与审批均先锁此行，把同一实验室的写操作串行化，防止并发时段双占位。
     *
     * 为什么用 @Query 而不靠方法名派生：加锁读需要明确语义，且要保证锁的是「一行」，
     * 派生查询（如 findWithLockingById）在语义上更容易被后人改坏；写全 JPQL 也方便 review。
     * 调用方必须在事务内使用，否则锁随语句结束即释放，等于没加。
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select l from Lab l where l.id = :id")
    Optional<Lab> findByIdForUpdate(@Param("id") Long id);
}
