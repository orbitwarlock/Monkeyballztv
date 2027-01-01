package com.cineo.core.model

import org.junit.Assert.assertEquals
import org.junit.Test

class ReleaseSelectionTest {
    private val movie = VodItem("a", "1", "p", "Playlist", MediaKind.MOVIE, "Film", "Film", languageCode = "EN")

    @Test fun keepsOrderAndCountsWhenPreferredSourceArrivesLater() {
        val spanish = movie.copy(id = "es", languageCode = "ES", qualityTag = "4K")
        val other = movie.copy(id = "other", cleanTitle = "Another Film", sourceCount = 8)
        val items = listOf(spanish, other, movie, movie.copy(id = "tie"))
        assertEquals(listOf(movie.copy(sourceCount = 3), other), groupByRelease(items, LanguagePreference.EN_THEN_ES))
        assertEquals("es", groupByRelease(items, LanguagePreference.ES_THEN_EN).first().id)
    }

    @Test fun ranksQualityThenRatingThenRecency() {
        val best = movie.copy(id = "best", qualityTag = "4K", rating = 8.0, addedAt = 5)
        val items = listOf(movie.copy(rating = 10.0), best.copy(rating = 7.0, addedAt = 8),
            best.copy(addedAt = 3), best)
        assertEquals(best.copy(sourceCount = 4), groupByRelease(items, LanguagePreference.ALL).single())
    }
}
