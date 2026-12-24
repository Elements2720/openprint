package org.openprint.core.layout

import org.openprint.core.model.DuplexMode
import org.openprint.core.model.PageFilter
import org.openprint.core.model.PrintSettings

/**
 * Pure Kotlin page selection & sheet imposition planner.
 * 0-indexed page indices internally; 1-indexed human input strings ("1-3, 5, 8-").
 */
object LayoutPlanner {

    data class PageRangeResult(
        val pagesZeroBased: List<Int>,
        val errorMessage: String? = null
    ) {
        val isValid: Boolean get() = errorMessage == null
    }

    /**
     * One physical face to be printed (may contain 1, 2, or 4 source pages for N-up;
     * null slot means intentional blank padding, e.g. blank back on manual duplex).
     */
    data class PlannedSheetFace(
        val sheetIndex: Int,
        val isBackSide: Boolean,
        val sourcePageIndices: List<Int?> // size 1, 2, or 4; null = blank page/slot
    )

    data class PrintPlan(
        val frontPassFaces: List<PlannedSheetFace>,
        val backPassFaces: List<PlannedSheetFace>, // non-empty only for manual duplex
        val totalSourcePagesUsed: Int,
        val totalPhysicalSheets: Int,
        val requiresManualFlip: Boolean
    )

    fun parsePageRange(spec: String, totalPages: Int): PageRangeResult {
        if (totalPages <= 0) {
            return PageRangeResult(emptyList(), "Document has no pages")
        }
        val trimmed = spec.trim()
        if (trimmed.isEmpty()) {
            return PageRangeResult((0 until totalPages).toList())
        }

        val result = linkedSetOf<Int>()
        val parts = trimmed.split(",")
        for (rawPart in parts) {
            val token = rawPart.trim()
            if (token.isEmpty()) {
                return PageRangeResult(emptyList(), "Empty segment in page range: '$spec'")
            }
            if (token.contains("-")) {
                val bounds = token.split("-")
                if (bounds.size != 2) {
                    return PageRangeResult(emptyList(), "Invalid range token: '$token'")
                }
                val startStr = bounds[0].trim()
                val endStr = bounds[1].trim()
                if (startStr.isEmpty() && endStr.isEmpty()) {
                    return PageRangeResult(emptyList(), "Invalid open range '-'")
                }
                val start = if (startStr.isEmpty()) 1 else startStr.toIntOrNull()
                    ?: return PageRangeResult(emptyList(), "Invalid start page: '$startStr'")
                val end = if (endStr.isEmpty()) totalPages else endStr.toIntOrNull()
                    ?: return PageRangeResult(emptyList(), "Invalid end page: '$endStr'")

                if (start < 1 || end < 1 || start > totalPages || end > totalPages) {
                    return PageRangeResult(emptyList(), "Range $start-$end out of bounds (1-$totalPages)")
                }
                if (start > end) {
                    return PageRangeResult(emptyList(), "Start page $start > end page $end")
                }
                for (p in start..end) {
                    result += (p - 1)
                }
            } else {
                val page = token.toIntOrNull()
                    ?: return PageRangeResult(emptyList(), "Invalid page number: '$token'")
                if (page < 1 || page > totalPages) {
                    return PageRangeResult(emptyList(), "Page $page out of bounds (1-$totalPages)")
                }
                result += (page - 1)
            }
        }
        return PageRangeResult(result.toList())
    }

    fun plan(totalPages: Int, settings: PrintSettings): PrintPlan {
        val parsed = parsePageRange(settings.pageRangeSpec, totalPages)
        require(parsed.isValid) { parsed.errorMessage ?: "Invalid page range" }

        // 1) Filter odd/even (1-based page numbers)
        var pages = when (settings.pageFilter) {
            PageFilter.ALL -> parsed.pagesZeroBased
            PageFilter.ODD_ONLY -> parsed.pagesZeroBased.filter { (it + 1) % 2 == 1 }
            PageFilter.EVEN_ONLY -> parsed.pagesZeroBased.filter { (it + 1) % 2 == 0 }
        }

        // 2) Reverse if requested (for single-sided or hardware duplex)
        if (settings.reverseOrder && !settings.duplexMode.isManualDuplex) {
            pages = pages.reversed()
        }

        if (pages.isEmpty()) {
            return PrintPlan(emptyList(), emptyList(), 0, 0, false)
        }

        // 3) Group into N-up faces (1, 2, or 4 pages per face)
        val nUp = settings.pagesPerSheet.coerceIn(1, 4).let { if (it == 3) 2 else it }
        val rawFaces: List<List<Int?>> = pages.chunked(nUp).map { chunk ->
            if (chunk.size == nUp) chunk else chunk + List(nUp - chunk.size) { null }
        }

        // 4) Handle copies (for manual duplex, pair faces properly per copy)
        val safeCopies = settings.copies.coerceIn(1, 99)

        if (settings.duplexMode.isManualDuplex) {
            // Pad to even number of faces per copy so each copy finishes cleanly on a full sheet
            val paddedFaces = if (rawFaces.size % 2 == 1) {
                rawFaces + listOf(List(nUp) { null })
            } else {
                rawFaces
            }

            val allFaces = if (settings.collate) {
                List(safeCopies) { paddedFaces }.flatten()
            } else {
                paddedFaces.chunked(2).flatMap { sheetPair ->
                    List(safeCopies) { sheetPair }.flatten()
                }
            }

            val fronts = mutableListOf<PlannedSheetFace>()
            val backs = mutableListOf<PlannedSheetFace>()
            var sheetIdx = 0
            for (i in allFaces.indices step 2) {
                fronts += PlannedSheetFace(sheetIdx, isBackSide = false, sourcePageIndices = allFaces[i])
                backs += PlannedSheetFace(sheetIdx, isBackSide = true, sourcePageIndices = allFaces[i + 1])
                sheetIdx++
            }
            // Reverse back stack order by default so flipping the printed stack matches page order
            val orderedBacks = backs.reversed()
            return PrintPlan(
                frontPassFaces = fronts,
                backPassFaces = orderedBacks,
                totalSourcePagesUsed = pages.size,
                totalPhysicalSheets = fronts.size,
                requiresManualFlip = backs.any { face -> face.sourcePageIndices.any { it != null } }
            )
        }

        // Single-sided or hardware duplex (let printer handle copies when possible, or unroll in plan)
        val faces = rawFaces.mapIndexed { idx, slots ->
            PlannedSheetFace(
                sheetIndex = if (settings.duplexMode.isHardwareDuplex) idx / 2 else idx,
                isBackSide = settings.duplexMode.isHardwareDuplex && (idx % 2 == 1),
                sourcePageIndices = slots
            )
        }
        val physicalSheets = if (settings.duplexMode.isHardwareDuplex) {
            (faces.size + 1) / 2
        } else {
            faces.size
        }

        return PrintPlan(
            frontPassFaces = faces,
            backPassFaces = emptyList(),
            totalSourcePagesUsed = pages.size,
            totalPhysicalSheets = physicalSheets * safeCopies,
            requiresManualFlip = false
        )
    }

    /**
     * Splits a large list of 0-based pages into safe batches for PDF Direct Print
     * so printers with limited RAM Disk (e.g. Ricoh SP 4510DN 512MB) never reject large PDFs.
     */
    fun planPdfBatches(
        pagesZeroBased: List<Int>,
        maxPagesPerBatch: Int,
        isDuplex: Boolean
    ): List<List<Int>> {
        if (pagesZeroBased.isEmpty()) return emptyList()
        var batchSize = maxPagesPerBatch.coerceAtLeast(2)
        // Always keep duplex batches an even number of pages so batches don't break front/back pairing!
        if (isDuplex && batchSize % 2 == 1) {
            batchSize += 1
        }
        return pagesZeroBased.chunked(batchSize)
    }
}
