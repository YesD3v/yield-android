// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.data.LyricsFinder
import org.junit.Assert.assertEquals
import org.junit.Test

class TranslateTest {
    /** Like the real one: what's empty at the start of a text is dropped. */
    private val loud = { text: String -> text.trimStart('\n').uppercase() }

    @Test fun breaksKeepEveryLineInItsPlace() =
        assertEquals(listOf("", "ONE", "", "TWO", "THREE", ""), LyricsFinder.inPlace(listOf("", "one", " ", "two ", "three", ""), loud))

    @Test fun manyLinesAreAskedInParts() {
        val asked = ArrayList<Int>()
        val lines = List(95) { if (it % 40 == 0) "" else "line $it" }
        val got = LyricsFinder.inPlace(lines) { asked += it.count { c -> c == '\n' } + 1; loud(it) }
        assertEquals(lines.map { it.uppercase() }, got)
        assertEquals(listOf(40, 40, 12), asked)
    }

    @Test fun linesThatMergeAreAskedAgainInHalves() {
        val got = LyricsFinder.inPlace(listOf("a", "b", "c", "d")) { if (it.count { c -> c == '\n' } == 3) it.replaceFirst('\n', ' ') else loud(it) }
        assertEquals(listOf("A", "B", "C", "D"), got)
    }

    @Test fun nothingToAsk() = assertEquals(listOf("", ""), LyricsFinder.inPlace(listOf("", "")) { error("asked") })
}
