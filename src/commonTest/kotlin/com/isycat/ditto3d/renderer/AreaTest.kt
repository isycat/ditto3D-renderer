package com.isycat.ditto3d.renderer

import kotlin.test.Test
import kotlin.test.assertEquals

class AreaTest {
    @Test
    fun aHalvedAreaCoversEveryTexelItTouches() {
        assertEquals(Area(1, 2, 2, 1), Area(3, 4, 2, 2).halved(width = 8, height = 8))
        assertEquals(Area(3, 0, 1, 1), Area(6, 0, 1, 1).halved(width = 4, height = 1))
    }

    @Test
    fun theLastTexelOfAnOddSizeStaysInside() {
        assertEquals(Area(1, 1, 1, 1), Area(4, 4, 1, 1).halved(width = 2, height = 2))
    }

    @Test
    fun aSumCoversBothAreas() {
        assertEquals(Area(1, 2, 9, 8), Area(1, 5, 2, 5) + Area(4, 2, 6, 1))
    }

    @Test
    fun areasAreJoinedOnlyWhereThatAddsLittle() {
        val far = listOf(Area(0, 0, 90, 90), Area(900, 900, 90, 90))
        assertEquals(far, far.joined())
        assertEquals(listOf(Area(0, 0, 200, 90)), listOf(Area(0, 0, 90, 90), Area(100, 0, 100, 90)).joined())
        assertEquals(listOf(Area(0, 0, 60, 60)), listOf(Area(0, 0, 1, 1), Area(59, 59, 1, 1)).joined())
    }
}
