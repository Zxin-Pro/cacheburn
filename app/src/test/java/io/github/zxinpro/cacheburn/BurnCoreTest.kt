package io.github.zxinpro.cacheburn

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PrefixFactoryTest {

    @Test
    fun prefixIsDeterministic() {
        val a = PrefixFactory.build(4000)
        val b = PrefixFactory.build(4000)
        assertEquals(a, b)
        assertTrue(a.length >= 4000)
    }

    @Test
    fun differentSizesDiffer() {
        assertNotEquals(PrefixFactory.build(4000), PrefixFactory.build(6000))
    }

    @Test
    fun estimateTokensIsPositive() {
        assertTrue(PrefixFactory.estimateTokens("你好 hello world") > 0)
    }
}

class BurnStatsTest {

    @Test
    fun zeroSafe() {
        val s = BurnStats()
        assertEquals(0f, s.cacheRate, 0.0001f)
        assertEquals(0f, s.successRate, 0.0001f)
        assertEquals(0f, s.tokensPerSec, 0.0001f)
    }

    @Test
    fun ratesComputed() {
        val s = BurnStats(
            ok = 3,
            err = 1,
            promptTokens = 1000,
            cachedTokens = 950,
            completionTokens = 20,
            elapsedMs = 2000,
        )
        assertEquals(0.95f, s.cacheRate, 0.0001f)
        assertEquals(0.75f, s.successRate, 0.0001f)
        assertEquals(4L, s.requests)
        assertEquals(1020L, s.totalTokens)
        assertEquals(2f, s.requestsPerSec, 0.0001f)
        assertEquals(510f, s.tokensPerSec, 0.0001f)
    }

    @Test
    fun costEstimate() {
        val c = BurnConfig(priceInput = 0.15f, priceCacheHit = 0.075f, priceOutput = 0.60f)
        // 1M prompt with 900k cached + 1M completion -> 0.1M*0.15 + 0.9M*0.075 + 1M*0.6 = 0.6825 USD
        val cost = estimateCostUsd(1_000_000, 900_000, 1_000_000, c)
        assertEquals(0.6825, cost, 0.0001)
        val full = estimateFullCostUsd(1_000_000, 1_000_000, c)
        assertEquals(0.75, full, 0.0001)
    }
}
