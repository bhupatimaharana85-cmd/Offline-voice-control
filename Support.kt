package com.example.offlinevoice

import android.content.Context
import android.content.res.AssetManager
import java.io.File

/** Only setting stored: the wake word, in private app storage. */
object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("prefs", Context.MODE_PRIVATE)
    fun wakeWord(c: Context): String = sp(c).getString("wake", "hey assistant") ?: "hey assistant"
    fun setWakeWord(c: Context, w: String) {
        val clean = w.lowercase().replace(Regex("[^a-z ]"), " ").trim().replace(Regex("\\s+"), " ")
        if (clean.isNotEmpty()) sp(c).edit().putString("wake", clean).apply()
    }
}

/** Copies the bundled Vosk model from assets to private storage once. */
object ModelStore {
    private const val DIR = "model-en-us"
    fun ensure(ctx: Context): File {
        val dst = File(ctx.filesDir, DIR)
        val ready = File(dst, ".ready")
        if (!ready.exists()) {
            dst.deleteRecursively()
            copy(ctx.assets, DIR, dst)
            require(File(dst, "am").isDirectory) { "Speech model missing - see README step 2" }
            ready.createNewFile()
        }
        return dst
    }
    private fun copy(am: AssetManager, path: String, dst: File) {
        val kids = am.list(path) ?: emptyArray()
        if (kids.isEmpty()) {
            dst.parentFile?.mkdirs()
            am.open(path).use { i -> dst.outputStream().use { o -> i.copyTo(o) } }
        } else {
            dst.mkdirs()
            kids.forEach { copy(am, "$path/$it", File(dst, it)) }
        }
    }
}

/** Typo / mis-hearing tolerant matching ("whats up" -> WhatsApp). */
object Fuzzy {
    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }
    fun score(query: String, label: String): Double {
        val q = norm(query); val l = norm(label)
        if (q.isEmpty() || l.isEmpty()) return 0.0
        if (q == l) return 1.0
        if (minOf(q.length, l.length) >= 3 && (l.contains(q) || q.contains(l))) return 0.9
        return 1.0 - lev(q, l).toDouble() / maxOf(q.length, l.length)
    }
    private fun lev(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1); cur[0] = i
            for (j in 1..b.length)
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }
}

/** Spoken numbers -> ints ("twenty five" -> 25). */
object Numbers {
    private val units = listOf("zero","one","two","three","four","five","six","seven","eight","nine","ten",
        "eleven","twelve","thirteen","fourteen","fifteen","sixteen","seventeen","eighteen","nineteen")
    private val tens = mapOf("twenty" to 20, "thirty" to 30, "forty" to 40, "fifty" to 50,
        "sixty" to 60, "seventy" to 70, "eighty" to 80, "ninety" to 90)

    fun all(text: String): List<Int> {
        val out = mutableListOf<Int>()
        var afterTens = false
        for (w in text.split(" ")) {
            val u = units.indexOf(w)
            when {
                w.toIntOrNull() != null -> { out += w.toInt(); afterTens = false }
                tens.containsKey(w) -> { out += tens.getValue(w); afterTens = true }
                u in 1..9 && afterTens -> { out[out.lastIndex] = out.last() + u; afterTens = false }
                u >= 0 -> { out += u; afterTens = false }
                w == "oh" -> { out += 0; afterTens = false }
                w == "hundred" && out.isNotEmpty() -> { out[out.lastIndex] = out.last() * 100; afterTens = false }
                else -> afterTens = false
            }
        }
        return out
    }

    /** "nine eight seven ..." -> "987..." or null if not purely digits. */
    fun spokenDigits(text: String): String? {
        val sb = StringBuilder()
        for (tok in text.split(" ").filter { it.isNotBlank() }) {
            val u = units.indexOf(tok)
            when {
                u in 0..9 -> sb.append(u)
                tok == "oh" -> sb.append('0')
                tok.all { it.isDigit() } -> sb.append(tok)
                else -> return null
            }
        }
        return if (sb.length >= 3) sb.toString() else null
    }
}
