// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What Yield says in other languages. The English text is the key; texts a language doesn't have stay English. */
object Lang {
    val all = listOf("en" to "English", "de" to "Deutsch", "es" to "Español", "fr" to "Français", "it" to "Italiano", "pt" to "Português (Brasil)")
    var words by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var code = "en"
        private set
    /** Reads a file that came with the app. */
    var file: (String) -> ByteArray? = { null }

    /** "windows" is whatever the system speaks (the name every Yield saves it by). */
    fun set(wanted: String) {
        val c = (if (wanted == "windows") java.util.Locale.getDefault().language else wanted).takeIf { w -> all.any { it.first == w } } ?: "en"
        if (c == code && (c == "en" || words.isNotEmpty())) return
        code = c
        fun read(name: String): Map<String, String> = runCatching { Json.parse(file(name)!!).map.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap() }.getOrDefault(emptyMap())
        words = if (c == "en") emptyMap() else read("languages/$c.json") + read("languages/android-$c.json")
    }
}

fun t(text: String): String = Lang.words[text] ?: text
/** With the things in their places: "{0}", "{1}"... */
fun tf(text: String, vararg things: Any?): String = things.foldIndexed(t(text)) { i, s, v -> s.replace("{$i}", v.toString()) }
