package com.example

import com.example.map.ViewportTileBounds
import com.example.map.ViewportTilePlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ViewportTilePlannerTest {

    @Test
    fun visibleTilesCenterOut_ordersCenterTileFirstAndIncludesEntireGrid() {
        val bounds = ViewportTileBounds(
            zoom = 16,
            minTx = 100,
            maxTx = 102,
            minTy = 200,
            maxTy = 202
        )

        val tiles = ViewportTilePlanner.visibleTilesCenterOut(bounds)
        assertEquals(9, tiles.size)
        // Exact center tile (101, 201) must be scheduled first
        assertEquals(101, tiles.first().x)
        assertEquals(201, tiles.first().y)
        assertEquals(9, tiles.map { it.cacheKey }.toSet().size)
    }

    @Test
    fun prefetchRingTiles_surroundsViewportWithoutDuplicatingVisibleTiles() {
        val bounds = ViewportTileBounds(
            zoom = 15,
            minTx = 50,
            maxTx = 51,
            minTy = 80,
            maxTy = 81
        )

        val visible = ViewportTilePlanner.visibleTilesCenterOut(bounds).map { it.cacheKey }.toSet()
        val ring = ViewportTilePlanner.prefetchRingTiles(bounds)

        // 4x4 outer box (16) minus 2x2 inner visible box (4) = 12 ring tiles
        assertEquals(12, ring.size)
        assertTrue(ring.none { it.cacheKey in visible })
    }

    @Test
    fun visibleAndPrefetch_clampSafelyAtWorldEdges() {
        val bounds = ViewportTileBounds(
            zoom = 2, // 4x4 world: valid coords 0..3
            minTx = 0,
            maxTx = 1,
            minTy = 0,
            maxTy = 1
        )

        val ring = ViewportTilePlanner.prefetchRingTiles(bounds)
        assertTrue(ring.all { it.x in 0..3 && it.y in 0..3 })
        // 3x3 clamped outer (0..2, 0..2) minus 2x2 inner (0..1, 0..1) = 5 tiles
        assertEquals(5, ring.size)
    }
}
