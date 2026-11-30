package dev.ninetwofive.claimmarket.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class PaginationTest {

    @Test
    void countsPages() {
        assertEquals(1, Pagination.pageCount(0, 45));
        assertEquals(1, Pagination.pageCount(45, 45));
        assertEquals(2, Pagination.pageCount(46, 45));
        assertEquals(47_721_859, Pagination.pageCount(Integer.MAX_VALUE, 45));
    }

    @Test
    void clampsToExistingPages() {
        assertEquals(0, Pagination.clamp(3, 0, 45));
        assertEquals(1, Pagination.clamp(5, 90, 45));
        assertEquals(0, Pagination.clamp(-1, 90, 45));
        assertEquals(2, Pagination.clamp(2, 91, 45));
    }

    @Test
    void offsets() {
        assertEquals(90, Pagination.offset(2, 45));
        assertThrows(IllegalArgumentException.class, () -> Pagination.offset(-1, 45));
    }
}
