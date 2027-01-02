// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic

import com.yesd3v.yieldmusic.data.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdatesTest {
    private val from = "https://github.com/YesD3v/yield-android/releases/download/"
    private fun release(tag: String, change: MutableMap<String, Any?>.(MutableMap<String, Any?>) -> Unit = {}): Map<String, Any?> {
        val file = mutableMapOf<String, Any?>("name" to "Yield.apk", "size" to 100L, "digest" to "sha256:" + "a".repeat(64), "browser_download_url" to "$from$tag/Yield.apk")
        return mutableMapOf<String, Any?>("tag_name" to tag, "name" to "Yield ${tag.drop(1)} — something new", "published_at" to "2026-12-24T10:00:00Z", "draft" to false, "prerelease" to false,
            "body" to "Download it.\n\n## New in this build\n- **$tag** has news\n\nSHA-256: `abc`", "assets" to listOf(file)).apply { change(file) }
    }
    private fun pick(all: List<Any?>, mine: String) = Updates.pick(Json.parse(Json.write(all).encodeToByteArray()), mine, from)

    @Test fun versionsAreNumbers() {
        assertTrue(Updates.newer("v2026.12.19.2", "2026.12.19"))
        assertTrue(Updates.newer("2026.12.19", "2026.12.9"))
        assertTrue(Updates.newer("2027.1.1", "2026.12.31.4"))
        assertFalse(Updates.newer("v2026.12.19", "2026.12.19"))
        assertFalse(Updates.newer("2026.12.18", "2026.12.19"))
        assertFalse(Updates.newer("v2026.12.24", "2026.12.24 dev"))
        assertTrue(Updates.newer("v2026.12.24.2", "2026.12.24 dev"))
    }

    @Test fun theNewestReleaseIsPicked() {
        val all = listOf(release("v2026.12.20"), release("v2026.12.21"), release("v2026.12.19"), release("v2026.12.1"))
        val i = pick(all, "2026.12.19")!!
        assertEquals(listOf("v2026.12.21", "Yield 2026.12.21", "something new", 2), listOf(i.tag, i.title, i.tagline, i.behind))
        assertTrue("v2026.12.20" in i.notes && "SHA-256" !in i.notes && "Download it" !in i.notes)
        assertNull(pick(all, "2026.12.21"))
        assertNull(pick(emptyList(), "2026.12.21"))
    }

    @Test fun onlyFilesThatCanBeTrustedCount() {
        fun with(change: MutableMap<String, Any?>.(MutableMap<String, Any?>) -> Unit) = pick(listOf(release("v2027.1.1", change)), "2026.12.19")
        assertNotNull(with {})
        assertNotNull("any apk will do", with { it["name"] = "yield-2027.1.1.apk" })
        assertNull(with { it["digest"] = null })
        assertNull(with { it["digest"] = "sha256:1234" })
        assertNull(with { it["browser_download_url"] = "https://github.com/someone/else/releases/download/v1/x.apk" })
        assertNull(with { it["name"] = "Yield.exe" })
        assertNull(with { this["draft"] = true })
        assertNull(with { this["prerelease"] = true })
    }

    @Test fun actionsAreScopedToApplicationId() {
        assertEquals("${BuildConfig.APPLICATION_ID}.UPDATE", UpdateReceiver.SAID)
        assertEquals("${BuildConfig.APPLICATION_ID}.LIBRARY", HandOver.ACTION)
    }

    @Test fun autoUpdateIsGatedToOfficialRelease() {
        assertTrue(Updates.shouldAuto("com.yesd3v.yield", "release", false))
        assertFalse(Updates.shouldAuto("com.yesd3v.yield.dev", "release", false))
        assertFalse(Updates.shouldAuto("com.yesd3v.yield", "dev", false))
        assertFalse(Updates.shouldAuto("com.yesd3v.yield", "release", true))
    }
}
