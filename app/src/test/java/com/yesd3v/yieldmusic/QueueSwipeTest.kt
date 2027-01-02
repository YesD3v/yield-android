// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.ui.queueSwipeOffset
import org.junit.Assert.assertEquals
import org.junit.Test

/** Bounds for swipe-to-queue drag resistance and cap. */
class QueueSwipeTest {
    @Test fun negativeOrZeroDragStaysAtZero() {
        assertEquals(0f, queueSwipeOffset(-40f, 80f, 114f), 0.001f)
        assertEquals(0f, queueSwipeOffset(0f, 80f, 114f), 0.001f)
    }

    @Test fun dragUpToThresholdTracksFingerOneToOne() {
        assertEquals(40f, queueSwipeOffset(40f, 80f, 114f), 0.001f)
        assertEquals(80f, queueSwipeOffset(80f, 80f, 114f), 0.001f)
    }

    @Test fun dragPastThresholdAppliesResistanceAndCapsAtMax() {
        assertEquals(91f, queueSwipeOffset(130f, 80f, 114f), 0.001f)
        assertEquals(114f, queueSwipeOffset(500f, 80f, 114f), 0.001f)
    }
}
