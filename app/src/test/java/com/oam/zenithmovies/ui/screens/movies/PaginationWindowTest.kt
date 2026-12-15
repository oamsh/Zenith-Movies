package com.oam.zenithmovies.ui.screens.movies

import org.junit.Assert.assertEquals
import org.junit.Test

class PaginationWindowTest {

    @Test
    fun `unlimited pagination slides past page 10 smoothly when maxPages is null`() {
        assertEquals(1..5, computePaginationWindow(currentPage = 1, maxPages = null))
        assertEquals(1..5, computePaginationWindow(currentPage = 2, maxPages = null))
        assertEquals(8..12, computePaginationWindow(currentPage = 10, maxPages = null))
        assertEquals(9..13, computePaginationWindow(currentPage = 11, maxPages = null))
        assertEquals(23..27, computePaginationWindow(currentPage = 25, maxPages = null))
    }

    @Test
    fun `bounded pagination clamps cleanly when catalog reaches final page`() {
        assertEquals(10..14, computePaginationWindow(currentPage = 14, maxPages = 14))
        assertEquals(10..14, computePaginationWindow(currentPage = 13, maxPages = 14))
        assertEquals(1..3, computePaginationWindow(currentPage = 2, maxPages = 3))
        assertEquals(1..1, computePaginationWindow(currentPage = 1, maxPages = 1))
    }
}
