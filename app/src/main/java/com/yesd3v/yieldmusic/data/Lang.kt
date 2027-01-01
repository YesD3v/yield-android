// SPDX-FileCopyrightText: 2026 YesD3v
// SPDX-License-Identifier: LicenseRef-Yield-1.0

package com.yesd3v.yieldmusic.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** What Yield says in other languages. The English text is the key; texts a language doesn't have stay English. */
object Lang {
    val all = listOf("en" to "English", "de" to "Deutsch", "es" to "Español", "fr" to "Français", "it" to "Italiano", "pt" to "Português (Brasil)", "ru" to "Русский")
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
/** With the things in their places: "{0}", "{1}"... A language in which a word changes with the number before it says so:
 *  "{0} {0:песня|песни|песен}" is for 1, for 2 and for 5 of them. */
fun tf(text: String, vararg things: Any?): String = things.foldIndexed(t(text)) { i, s, v -> fill(s, i, v.toString()) }

internal fun fill(text: String, i: Int, v: String): String {
    var s = text
    val forms = "{$i:"
    while (true) {
        val at = s.indexOf(forms)
        val end = if (at < 0) -1 else s.indexOf('}', at)
        if (end < 0) return s.replace("{$i}", v)
        s = s.replaceRange(at, end + 1, s.substring(at + forms.length, end).split('|').getOrElse(form(v)) { "" })
    }
}

/** Which of the three forms goes with a number: 1 and 21 песня, 2 to 4 (and 1.5) песни, all others песен, "1.2M" too. */
private fun form(said: String): Int {
    val v = said.trimStart('-', '−', '+').filter { it != ' ' && it != '\u00a0' && it != '\u202f' }
    val n = v.toLongOrNull() ?: return if (v.toDoubleOrNull() != null) 1 else 2
    return when {
        n % 100 in 11..14 -> 2
        n % 10 == 1L -> 0
        n % 10 in 2..4 -> 1
        else -> 2
    }
}
