package com.campus.lab.common;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReservationSlotsTest {

    @Test
    void onlyFiveFixedSlotsAreAllowed() {
        assertEquals(5, ReservationSlots.all().size());

        assertTrue(ReservationSlots.find("08:15", "09:50").isPresent());
        assertTrue(ReservationSlots.find("10:10", "11:45").isPresent());
        assertTrue(ReservationSlots.find("14:30", "16:05").isPresent());
        assertTrue(ReservationSlots.find("16:25", "18:00").isPresent());
        assertTrue(ReservationSlots.find("19:30", "21:05").isPresent());
    }

    @Test
    void arbitraryOrPartialTimesAreRejected() {
        assertFalse(ReservationSlots.find("08:00", "09:00").isPresent());
        assertFalse(ReservationSlots.find("09:00", "10:20").isPresent());
        assertFalse(ReservationSlots.find("08:15", "10:10").isPresent(), "起止必须同属一个时段");
        assertFalse(ReservationSlots.find(null, "09:50").isPresent());
        assertFalse(ReservationSlots.find("08:15", null).isPresent());
    }

    @Test
    void descriptionListsAllSlots() {
        String text = ReservationSlots.description();
        for (String slot : new String[]{"08:15-09:50", "10:10-11:45", "14:30-16:05", "16:25-18:00", "19:30-21:05"}) {
            assertTrue(text.contains(slot), "错误提示应包含 " + slot);
        }
    }
}
