package cafe.jiahui.terminallauncher.search

import org.junit.Assert.assertTrue
import org.junit.Test

class AppSearcherRankTest {

    @Test
    fun zeroUsageRanksByRelevance() {
        // exact (0) beats prefix (1) beats contains (2) when nobody has usage data
        assertTrue(AppSearcher.rankKey(0, 0) < AppSearcher.rankKey(1, 0))
        assertTrue(AppSearcher.rankKey(1, 0) < AppSearcher.rankKey(2, 0))
    }

    @Test
    fun frequentItemCanOvertakeOneMatchStep() {
        // a contains match (2) used enough times beats a never-used prefix match (1)
        val frequentContains = AppSearcher.rankKey(2, 64)
        val rarePrefix = AppSearcher.rankKey(1, 0)
        assertTrue(frequentContains < rarePrefix)
    }

    @Test
    fun moderateUsageDoesNotOvertakeExactMatch() {
        // a moderately used contains match stays below an exact match
        val moderateContains = AppSearcher.rankKey(2, 15)
        val exact = AppSearcher.rankKey(0, 0)
        assertTrue(moderateContains > exact)
    }

    @Test
    fun usageBonusIsCapped() {
        // even an extremely popular item cannot rank below score 0 - 2.5 = -2.5,
        // so very weak matches (score >= 3) stay below strong ones
        val weakPinyinHugeUsage = AppSearcher.rankKey(6, Long.MAX_VALUE / 2)
        val exactNoUsage = AppSearcher.rankKey(0, 0)
        assertTrue(weakPinyinHugeUsage > exactNoUsage)
    }

    @Test
    fun usageBonusIsMonotonic() {
        val score = 2
        var prev = AppSearcher.rankKey(score, 0)
        var freq = 1L
        while (freq < 10_000) {
            val key = AppSearcher.rankKey(score, freq)
            assertTrue(key <= prev)
            prev = key
            freq *= 2
        }
    }
}
