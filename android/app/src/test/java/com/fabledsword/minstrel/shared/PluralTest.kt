package com.fabledsword.minstrel.shared

import org.junit.jupiter.api.Test
import java.io.File
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PluralTest {
    @Test
    fun `says a count with the noun that agrees with it, in the listener's number format`() {
        val saved = Locale.getDefault()
        Locale.setDefault(Locale.US)
        try {
            assertEquals("1 track", plural(1, "track", "tracks"))
            assertEquals("0 tracks", plural(0, "track", "tracks"))
            assertEquals("12,345 tracks", plural(12_345, "track", "tracks"))
        } finally {
            Locale.setDefault(saved)
        }
    }

    // One way to say a count, so every count agrees on wording and the
    // thousands separator. A hand-written copy has a tell this guard looks for:
    //   - a branch that spells the one: `if (n == 1) "1 album" else ...`;
    //   - the number beside a choice of noun: `"${n} ${if (n == 1) ...}"`;
    //   - a choice of noun alone: `if (n == 1) "track" else "tracks"`;
    //   - a count with a fixed plural, which reads "1 tracks": `"${x.trackCount} tracks"`.
    private val handRolled =
        listOf(
            Regex("""== 1\) "1 """),
            Regex("""\$\{?([\w.]+)\}? \$\{if \(\1 == 1\)"""),
            Regex("""== 1\) "[a-z]+" else "[a-z]+s""""),
            Regex("""\$\{[\w.]+(?:Count|\.size)\} (?:tracks|albums|songs|artists|playlists|files|users)\b"""),
        )

    /** Comments describe the forbidden shape; strip them before asserting its absence. */
    private fun stripComments(s: String) = s.replace(Regex("""^\s*(//|\*|/\*).*$""", RegexOption.MULTILINE), "")

    @Test
    fun `every count in the app is said by plural()`() {
        val root = File("src/main/java")
        val sources = root.walkTopDown().filter { it.extension == "kt" }.toList()
        assertTrue(sources.size > 100, "expected the app's sources under ${root.absolutePath}")
        val offenders =
            sources
                .filter { f ->
                    val text = stripComments(f.readText())
                    handRolled.any { it.containsMatchIn(text) }
                }.map { it.relativeTo(root).path }
        assertEquals(emptyList(), offenders)
    }
}
