package com.campus.lab.repository;

import com.campus.lab.entity.Reservation;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Mapper
public interface ReservationRepository {
    record ApprovedEnd(LocalDate date, String endTime) {}

    Optional<Reservation> findById(Long id);

    long count();

    long queuePosition(Long id);

    int insert(Reservation value);

    int update(Reservation value);

    List<Reservation> findByLabIdAndDateAndStatusIn(
            @Param("labId") Long labId,
            @Param("date") LocalDate date,
            @Param("statuses") Collection<String> statuses);

    List<Reservation> findByLabIdInAndDateAndStatusIn(
            @Param("labIds") Collection<Long> labIds,
            @Param("date") LocalDate date,
            @Param("statuses") Collection<String> statuses);

    List<Reservation> findByLabIdAndDateOrderByIdAsc(
            @Param("labId") Long labId,
            @Param("date") LocalDate date);

    List<Reservation> findByLabIdAndDateGreaterThanEqualAndStatusIn(
            @Param("labId") Long labId,
            @Param("date") LocalDate date,
            @Param("statuses") Collection<String> statuses);

    List<Reservation> findByLabIdAndDateBetweenAndStatusIn(
            @Param("labId") Long labId,
            @Param("start") LocalDate start,
            @Param("end") LocalDate end,
            @Param("statuses") Collection<String> statuses);

    List<Reservation> findByUserIdOrderByDateDescStartTimeDesc(Long userId);

    List<Reservation> findAllByOrderByDateDescStartTimeDesc();

    List<Reservation> findByDateBetweenOrderByDateAsc(
            @Param("start") LocalDate start,
            @Param("end") LocalDate end);

    List<Reservation> findByDate(LocalDate date);

    long countByStatus(String status);

    long countByLabId(Long labId);

    long countByUserId(Long userId);

    List<String> findAllAttachmentKeys();

    List<StatusTotal> countGroupedByStatus();

    List<ApprovedEnd> findApprovedDateAndEndTime();

    Optional<Reservation> findByIdForUpdate(Long id);

    void lockSlot(@Param("labId") Long labId, @Param("date") LocalDate date,
                  @Param("start") String start);

    boolean overlaps(@Param("labId") Long labId, @Param("date") LocalDate date,
                     @Param("start") String start, @Param("end") String end,
                     @Param("excludeId") Long excludeId);

    boolean hasApplication(@Param("labId") Long labId, @Param("date") LocalDate date,
                           @Param("start") String start, @Param("end") String end,
                           @Param("userId") Long userId);

    Optional<Reservation> firstWaiting(@Param("labId") Long labId, @Param("date") LocalDate date,
                                       @Param("start") String start);

    int expireWaiting(@Param("today") LocalDate today, @Param("time") String time);
}
