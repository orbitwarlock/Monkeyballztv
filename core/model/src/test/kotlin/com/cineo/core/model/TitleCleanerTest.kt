package com.cineo.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class TitleCleanerTest {
    @Test fun stripsRegionPrefixAndReadsYear() {
        val result = TitleCleaner.clean("GR - Mission: Cross 2 (2026)")
        assertEquals("Mission: Cross 2", result.title)
        assertEquals(2026, result.year)
    }

    @Test fun preservesActualMovieTitleAfterPrefix() {
        val result = TitleCleaner.clean("EN | Dune: Part Two | 2024 | FHD")
        assertEquals("Dune: Part Two", result.title)
        assertEquals(2024, result.year)
        assertEquals("1080p", result.qualityTag)
    }

    @Test fun stripsMultipleTagComponents() {
        assertEquals("Primetime Preachers", TitleCleaner.clean("AR-DOC-S - Primetime Preachers [4K]").title)
        assertEquals("The Prestige", TitleCleaner.clean("The Prestige (2006) 1080p BluRay").title)
    }

    @Test fun ranksQualityBadgesAndKeepsStableKey() {
        assertEquals("4K HDR", TitleCleaner.clean("NO | Earth [4K] [HDR]").qualityTag)
        assertEquals("Dolby Vision", TitleCleaner.clean("Earth [Dolby Vision]").qualityTag)
        assertEquals("movie:duneparttwo:2024", TitleCleaner.normalizeKey("Dune: Part Two", 2024, MediaKind.MOVIE))
    }
}
