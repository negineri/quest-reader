package io.github.negineri.questreader.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class SpreadLayoutTest {

    private fun layout(count: Int, enabled: Boolean = true, landscape: Set<Int> = emptySet()) =
        SpreadLayout.spreads(count, enabled) { it in landscape }.map { it.toList() }

    @Test
    fun coverAloneThenPairs() {
        assertEquals(listOf(listOf(0), listOf(1, 2), listOf(3, 4), listOf(5)), layout(6))
    }

    @Test
    fun disabledIsSinglePages() {
        assertEquals(listOf(listOf(0), listOf(1), listOf(2)), layout(3, enabled = false))
    }

    @Test
    fun landscapePageStandsAloneAndRealigns() {
        // 4 が横長: 3 は相手がいないので単独、5 から組み直す
        assertEquals(
            listOf(listOf(0), listOf(1, 2), listOf(3), listOf(4), listOf(5, 6)),
            layout(7, landscape = setOf(4)),
        )
    }

    @Test
    fun emptyAndSinglePage() {
        assertEquals(emptyList<List<Int>>(), layout(0))
        assertEquals(listOf(listOf(0)), layout(1))
    }

    @Test
    fun indexOfFindsSpreadContainingPage() {
        val spreads = SpreadLayout.spreads(6, true) { false }
        assertEquals(0, SpreadLayout.indexOf(spreads, 0))
        assertEquals(1, SpreadLayout.indexOf(spreads, 2))
        assertEquals(2, SpreadLayout.indexOf(spreads, 3))
        assertEquals(0, SpreadLayout.indexOf(spreads, 99))
    }
}
