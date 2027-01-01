// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.data.Json
import com.yesd3v.yieldmusic.data.Lang
import com.yesd3v.yieldmusic.data.fill
import com.yesd3v.yieldmusic.data.tf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class LangTest {
    private val files = File("src/main/assets/languages")
    private fun words(name: String) = Json.parse(File(files, name).readBytes()).map

    @Test fun wordsChangeWithTheNumber() {
        for ((n, word) in listOf("1" to "песня", "2" to "песни", "4" to "песни", "5" to "песен", "0" to "песен", "11" to "песен", "12" to "песен", "21" to "песня", "111" to "песен", "1\u202f001" to "песня", "1.5" to "песни", "1.2M" to "песен", "−3" to "песни"))
            assertEquals("$n $word", fill("{0} {0:песня|песни|песен}", 0, n))
        assertEquals("2 songs", fill("{0} songs", 0, "2"))
    }

    /** Every language has the same texts, and whatever is put in, nothing of the forms is left to be seen. */
    @Test fun everyLanguageIsWhole() {
        val all = Lang.all.map { it.first }.filter { it != "en" }
        for (pre in listOf("", "android-")) {
            val keys = words("$pre${all[0]}.json").keys
            for (c in all) {
                val w = words("$pre$c.json")
                assertEquals("$pre$c", keys, w.keys)
                for ((k, v) in w) {
                    val done = (0..4).fold(v as String) { s, i -> fill(s, i, "7") }
                    assertTrue("$c: $k: $done", done.none { it in "{}|" })
                }
            }
        }
    }

    @Test fun itIsSaidInRussian() {
        Lang.file = { File("src/main/assets", it).readBytes() }
        Lang.set("ru")
        assertEquals("21 песня", tf("{0} songs", 21))
        assertEquals("Пауза через 3 минуты", tf("Pauses in {0} minutes", 3))
        Lang.set("en")
        assertEquals("21 songs", tf("{0} songs", 21))
    }
}
