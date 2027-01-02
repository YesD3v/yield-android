// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import androidx.compose.ui.layout.LayoutCoordinates
import com.yesd3v.yieldmusic.data.Line
import com.yesd3v.yieldmusic.ui.Flight
import com.yesd3v.yieldmusic.ui.Row
import com.yesd3v.yieldmusic.ui.cachedLines
import com.yesd3v.yieldmusic.ui.linesOf
import com.yesd3v.yieldmusic.ui.rowsAt
import com.yesd3v.yieldmusic.ui.rowsInRange
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Pure helpers behind the UI's per-frame work. */
class UiPerformanceTest {
    @Before fun clear() {
        linesOf.clear()
        Flight.spots.clear()
    }

    @After fun clean() {
        linesOf.clear()
        Flight.spots.clear()
    }

    @Test fun rowsAtFindsTheTouchedRowIncludingItsTouchMargin() {
        val rows = listOf(row(0f, 10f), row(30f, 10f), row(60f, 10f))
        assertEquals(-1, rowsAt(rows, -7f))
        assertEquals(0, rowsAt(rows, -6f))
        assertEquals(0, rowsAt(rows, 0f))
        assertEquals(0, rowsAt(rows, 16f))
        assertEquals(-1, rowsAt(rows, 20f))
        assertEquals(1, rowsAt(rows, 24f))
        assertEquals(1, rowsAt(rows, 46f))
        assertEquals(-1, rowsAt(rows, 50f))
        assertEquals(2, rowsAt(rows, 54f))
        assertEquals(2, rowsAt(rows, 76f))
        assertEquals(-1, rowsAt(rows, 76.1f))
        assertEquals(-1, rowsAt(emptyList(), 10f))
    }

    @Test fun rowsInRangeReturnsOnlyRowsNearTheViewport() {
        val rows = listOf(row(0f, 10f), row(100f, 10f), row(200f, 10f), row(300f, 10f))
        assertEquals(0..1, rowsInRange(rows, -35f, 135f))
        assertEquals(1..2, rowsInRange(rows, 65f, 235f))
        assertEquals(2..2, rowsInRange(rows, 115f, 285f))
        // A row ending exactly at lo is out; one starting exactly at hi is out.
        assertEquals(1..1, rowsInRange(rows, 30f, 200f))
        assertEquals(1..1, rowsInRange(rows, 10f, 180f))
        assertEquals(0..-1, rowsInRange(emptyList(), 0f, 100f))
    }

    @Test fun linesCacheKeepsTheMostRecentlyUsedTwoHundred() {
        var made = 0
        for (i in 0 until 200) cachedLines("k$i") { made++; "v$i" }
        assertEquals(200, linesOf.size)
        assertEquals(200, made)

        // A hit refreshes k0, so inserting k200 evicts k1 instead.
        assertEquals("v0", cachedLines("k0") { made++; "rebuilt" })
        assertEquals(200, made)
        assertEquals("v200", cachedLines("k200") { made++; "v200" })
        assertEquals(200, linesOf.size)
        assertTrue(linesOf.containsKey("k0"))
        assertFalse(linesOf.containsKey("k1"))
        assertEquals("v0", cachedLines("k0") { made++; "unused" })
        assertEquals(201, made)
        assertEquals("again", cachedLines("k1") { made++; "again" })
        assertEquals(202, made)
        assertEquals(200, linesOf.size)
    }

    @Test fun flightSpotsDropOnlyTheCurrentCoordinates() {
        val first = coordinates(true)
        val second = coordinates(true)
        Flight.put("card", first, 8f, false)
        assertSame(first, Flight.spots["card"]?.at)

        // A stale disposable doesn't remove the newer spot for the same key.
        Flight.put("card", second, 8f, false)
        Flight.drop("card", first)
        assertTrue(Flight.spots.containsKey("card"))
        Flight.drop("card", null)
        assertFalse(Flight.spots.containsKey("card"))

        Flight.put("card", first, 8f, false)
        Flight.drop("card", first)
        assertFalse(Flight.spots.containsKey("card"))
    }

    @Test fun flightSpotsSweepDetachedEntriesWhenMapGrows() {
        val dead = coordinates(false)
        val live = coordinates(true)
        for (i in 0..64) Flight.put("dead-$i", dead, 4f, false)
        assertEquals(65, Flight.spots.size)

        Flight.put("live", live, 8f, false)
        assertEquals(setOf("live"), Flight.spots.keys)
    }

    private fun row(y: Float, h: Float) = Row(Line(null, text = "line"), y, h, null, 0f, null, 0f, null, 0f)

    private fun coordinates(attached: Boolean): LayoutCoordinates {
        val handler = InvocationHandler { proxy, method, args ->
            when (method.name) {
                "isAttached" -> attached
                "toString" -> "Coordinates(attached=$attached)"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.get(0)
                else -> null
            }
        }
        return Proxy.newProxyInstance(LayoutCoordinates::class.java.classLoader, arrayOf(LayoutCoordinates::class.java), handler) as LayoutCoordinates
    }
}
