package com.campus.lab.service;

import com.campus.lab.common.BizException;
import com.campus.lab.dto.ReviewRequest;
import com.campus.lab.entity.Lab;
import com.campus.lab.entity.Reservation;
import com.campus.lab.repository.LabRepository;
import com.campus.lab.repository.ReservationRepository;
import com.campus.lab.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReservationReviewTest {
    private static final LocalDateTime START = LocalDateTime.of(2027, 1, 5, 14, 30);
    private final ReservationRepository reservations = mock(ReservationRepository.class);
    private final LabRepository labs = mock(LabRepository.class);
    private final ReservationService service = new ReservationService(
            reservations, labs, mock(UserRepository.class), mock(FileStorageService.class), 14);
    private final Reservation row = new Reservation();

    @BeforeEach
    void setUp() {
        Lab lab = new Lab();
        lab.setId(1L);
        row.setLabId(1L);
        row.setId(2L);
        row.setDate(START.toLocalDate());
        row.setStartTime("14:30");
        row.setEndTime("16:05");
        when(reservations.findById(2L)).thenReturn(Optional.of(row));
        when(labs.findByIdForShare(1L)).thenReturn(Optional.of(lab));
        when(reservations.findByIdForUpdate(2L)).thenReturn(Optional.of(row));
    }

    @Test
    void approvesBeforeStart() {
        LocalDateTime before = START.minusSeconds(1);
        try (var time = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
            time.when(LocalDateTime::now).thenReturn(before);
            service.review("admin", 2L, new ReviewRequest("approve", ""));
            assertEquals("APPROVED", row.getStatus());
            assertEquals(before, row.getReviewedAt());
            verify(reservations).update(row);
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 1, 86400})
    void blocksApprovalFromStartOnward(long seconds) {
        LocalDateTime now = START.plusSeconds(seconds);
        try (var time = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
            time.when(LocalDateTime::now).thenReturn(now);
            BizException error = assertThrows(BizException.class,
                    () -> service.review("admin", 2L, new ReviewRequest("approve", "")));
            assertEquals("预约时段已开始，无法通过审批", error.getMessage());
            assertEquals("PENDING", row.getStatus());
            assertNull(row.getReviewedAt());
            verify(reservations, never()).update(any());
        }
    }

    @Test
    void allowsRejectionAfterEnd() {
        LocalDateTime after = START.plusHours(2);
        try (var time = mockStatic(LocalDateTime.class, CALLS_REAL_METHODS)) {
            time.when(LocalDateTime::now).thenReturn(after);
            service.review("admin", 2L, new ReviewRequest("reject", "已过期"));
            assertEquals("REJECTED", row.getStatus());
            assertEquals("已过期", row.getReviewComment());
            verify(reservations).update(row);
        }
    }
}
