package com.campus.lab.common;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReservationWindowTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 10, 27);

    @Test
    void windowCoversTodayPlusThirteenDays() {
        assertEquals(LocalDate.of(2026, 11, 9), ReservationWindow.latest(TODAY, 14));
        assertTrue(ReservationWindow.contains(TODAY, TODAY, 14));
        assertTrue(ReservationWindow.contains(TODAY.plusDays(13), TODAY, 14));
    }

    @Test
    void datesOutsideWindowAreRejected() {
        assertFalse(ReservationWindow.contains(TODAY.minusDays(1), TODAY, 14));
        assertFalse(ReservationWindow.contains(TODAY.plusDays(14), TODAY, 14));
        assertFalse(ReservationWindow.contains(null, TODAY, 14));
    }

    @Test
    void oneDayWindowOnlyAllowsToday() {
        assertEquals(TODAY, ReservationWindow.latest(TODAY, 1));
        assertTrue(ReservationWindow.contains(TODAY, TODAY, 1));
        assertFalse(ReservationWindow.contains(TODAY.plusDays(1), TODAY, 1));
    }

    @Test
    void descriptionMentionsLatestDate() {
        String text = ReservationWindow.description(TODAY, 14);
        assertTrue(text.contains("14"));
        assertTrue(text.contains("2026-11-09"));
    }
}
