// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.play.Heard
import com.yesd3v.yieldmusic.play.downmix
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackEfficiencyTest {
    @After
    fun resetHeard() {
        Heard.demand(-1_000_000)
        Heard.autoDemand = true
        Heard.on = false
    }

    @Test
    fun surroundDownmixUsesTheSameChannelLayout() {
        val quad = floatArrayOf(1f, 2f, 3f, 4f)
        val quadMix = downmix(4) { quad[it] }
        assertEquals((1f + 3f * 0.707f) * 0.6f, quadMix.first, 0.0001f)
        assertEquals((2f + 4f * 0.707f) * 0.6f, quadMix.second, 0.0001f)

        val surround = floatArrayOf(1f, 2f, 3f, 50f, 4f, 5f)
        val surroundMix = downmix(6) { surround[it] }
        val mid = 3f * 0.707f
        assertEquals((1f + mid + 4f * 0.707f) * 0.6f, surroundMix.first, 0.0001f)
        assertEquals((2f + mid + 5f * 0.707f) * 0.6f, surroundMix.second, 0.0001f)
    }

    @Test
    fun heardDemandGatesTapWhenAutoDemandIsOff() {
        Heard.autoDemand = false
        Heard.on = true
        assertFalse(Heard.want)

        Heard.demand(1)
        assertTrue(Heard.want)

        Heard.demand(-1)
        assertFalse(Heard.want)

        Heard.autoDemand = true
        assertTrue(Heard.want)

        Heard.on = false
        assertFalse(Heard.want)
    }
}
