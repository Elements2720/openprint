package org.openprint.core.layout

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.openprint.core.model.DuplexMode
import org.openprint.core.model.PageFilter
import org.openprint.core.model.PrintSettings

class LayoutPlannerTest {

    @Test
    fun `parses valid page ranges and rejects invalid tokens`() {
        val res = LayoutPlanner.parsePageRange("1-3, 5, 8-", totalPages = 10)
        assertTrue(res.isValid)
        assertEquals(listOf(0, 1, 2, 4, 7, 8, 9), res.pagesZeroBased)

        val bad = LayoutPlanner.parsePageRange("1-15", totalPages = 10)
        assertFalse(bad.isValid)

        val inverted = LayoutPlanner.parsePageRange("5-2", totalPages = 10)
        assertFalse(inverted.isValid)
    }

    @Test
    fun `plans N-up 2-per-sheet with odd filter`() {
        val plan = LayoutPlanner.plan(
            totalPages = 10,
            settings = PrintSettings(pageFilter = PageFilter.ODD_ONLY, pagesPerSheet = 2)
        )
        // Odd pages (1-based): 1, 3, 5, 7, 9 -> 0-based: 0, 2, 4, 6, 8 -> 3 faces: [0,2], [4,6], [8,null]
        assertEquals(5, plan.totalSourcePagesUsed)
        assertEquals(3, plan.frontPassFaces.size)
        assertEquals(listOf(0, 2), plan.frontPassFaces[0].sourcePageIndices)
        assertEquals(listOf(4, 6), plan.frontPassFaces[1].sourcePageIndices)
        assertEquals(listOf(8, null), plan.frontPassFaces[2].sourcePageIndices)
    }

    @Test
    fun `plans manual duplex with blank padding on odd total pages and reversed back stack`() {
        val plan = LayoutPlanner.plan(
            totalPages = 5,
            settings = PrintSettings(duplexMode = DuplexMode.MANUAL_LONG_EDGE)
        )
        assertTrue(plan.requiresManualFlip)
        assertEquals(3, plan.totalPhysicalSheets)
        // Fronts: pages 1, 3, 5 (0, 2, 4)
        assertEquals(listOf(listOf(0), listOf(2), listOf(4)), plan.frontPassFaces.map { it.sourcePageIndices })
        // Backs reversed for stack reload: [blank (sheet 2), page 4 (sheet 1), page 2 (sheet 0)]
        assertEquals(listOf(listOf(null), listOf(3), listOf(1)), plan.backPassFaces.map { it.sourcePageIndices })
    }

    @Test
    fun `pdf batch splitting preserves even batch size for hardware duplex`() {
        val pages = (0 until 25).toList()
        val batches = LayoutPlanner.planPdfBatches(pages, maxPagesPerBatch = 9, isDuplex = true)
        // 9 bumped to 10 so duplex front/back stay aligned
        assertEquals(listOf(10, 10, 5), batches.map { it.size })
    }
}
