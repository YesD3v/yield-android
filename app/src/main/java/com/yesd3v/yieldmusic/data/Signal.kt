// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

/**
 * Whether there's internet, put together from what Android tells and from what really happened.
 *
 * Android tells of every change of the signal, on a weak Wi-Fi several times a second. That used to count as "the internet is back" each time: a page
 * that couldn't be loaded was asked for again and again, and the log was full of nothing else. Now a connection that just let everything down counts
 * as none until Android has been through it itself, until something does answer, or until it has rested for a while.
 */
class Signal(private val now: () -> Long) {
    private var there = false
    private var blocked = false
    private var internet = true
    /** Android itself has reached the internet through it. */
    private var proven = false
    private var restsUntil = 0L
    private var rest = 0L
    private var said = ""

    /** Android has told anything at all. */
    @get:Synchronized var heard = false
        private set

    @get:Synchronized val on get() = there && !blocked && internet && (proven || now() >= restsUntil)

    @Synchronized fun available() { heard = true; there = true; internet = true; proven = false; restsUntil = 0; rest = 0 }
    @Synchronized fun can(internet: Boolean, proven: Boolean) { heard = true; there = true; this.internet = internet; this.proven = proven; if (proven) { restsUntil = 0; rest = 0 } }
    @Synchronized fun blocked(yes: Boolean) { heard = true; blocked = yes }
    @Synchronized fun lost() { heard = true; there = false; proven = false }

    /** Nothing answered. How long it rests before it's tried again (0: Android says the connection is fine, so it wasn't that). */
    @Synchronized fun letDown(proven: Boolean): Long {
        this.proven = proven
        if (proven) return 0
        if (now() < restsUntil) return restsUntil - now()
        rest = (rest * 2).coerceIn(SHORT, LONG)
        restsUntil = now() + rest
        return rest
    }

    /** Something answered: it works, whatever Android thinks of it. */
    @Synchronized fun answered() { restsUntil = 0; rest = 0 }

    /** A line for the log, if anything is different from the last one. */
    @Synchronized fun news(): String? {
        val line = "network: ${if (on) "on" else "off"} (there $there, blocked $blocked, proven $proven)"
        return line.takeIf { it != said }?.also { said = it }
    }

    companion object { const val SHORT = 15_000L; const val LONG = 120_000L }
}
