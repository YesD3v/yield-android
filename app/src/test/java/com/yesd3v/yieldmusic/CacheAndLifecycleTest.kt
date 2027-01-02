// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.data.Page
import com.yesd3v.yieldmusic.data.Store
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Lifecycle and navigation stack trimming tests. */
class CacheAndLifecycleTest {
    @get:Rule val folder = TemporaryFolder()

    @Before fun open() {
        Store.open(folder.newFolder("data"), folder.newFolder("local"))
    }

    @Test fun yieldTrimStackCapsDepthAndClearsOldPages() {
        val stack = MutableList(20) { i ->
            Open(View.NamedArtist("A$i")).apply {
                name = "A$i"
                page = Page(title = "A$i")
                asked += "q$i"
                loading = i == 4 // index 4 in original -> index 0 after dropping first 4
            }
        }
        Yield.trimStack(stack)
        assertEquals(16, stack.size)
        assertEquals("A4", stack.first().name)
        assertNotNull(stack[0].page) // loading entry kept
        assertNull(stack[1].page) // older settled entry cleared
        assertTrue(stack[1].asked.isEmpty())
        for (i in 12..15) {
            assertNotNull(stack[i].page) // last 4 kept
            assertTrue(stack[i].asked.isNotEmpty())
        }
    }
}
