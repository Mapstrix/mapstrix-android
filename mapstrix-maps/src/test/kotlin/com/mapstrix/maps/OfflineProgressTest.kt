package com.mapstrix.maps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class OfflineProgressTest {
    private fun part(completed: Long, required: Long, size: Long = 0, tiles: Long = 0, precise: Boolean = true) =
        PartStatus(completed, required, size, tiles, precise, complete = completed == required)

    @Test fun stylesThatHaveNotStartedCountAsTheLargestKnownOne() {
        val p = combine(listOf(part(50, 100), null))
        assertEquals(50, p.completedResourceCount)
        assertEquals(200, p.requiredResourceCount)
    }

    @Test fun progressDoesNotGoBackwardsWhenTheNextStyleStarts() {
        assertEquals(200, combine(listOf(part(100, 100), null)).requiredResourceCount)
        assertEquals(200, combine(listOf(part(100, 100), part(1, 2, precise = false))).requiredResourceCount)
    }

    @Test fun sharedTilesCountOnceInTheSize() {
        val p = combine(listOf(part(10, 10, 1_100, 1_000), part(10, 10, 1_200, 1_000)))
        assertEquals(1_300, p.completedResourceSize)
    }

    @Test fun nothingKnownYet() {
        val p = combine(listOf(null, null))
        assertEquals(0, p.requiredResourceCount)
        assertFalse(p.isRequiredResourceCountPrecise)
    }
}
