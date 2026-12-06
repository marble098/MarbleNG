package com.marbleng.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * MARBLE_MAGIC_CONNECT_V286 — the two new doors, in the language they will be read in.
 *
 * The button's copy is new English, so the Persian law applies to it like any other label: a
 * translated sentence or nothing. The repository's five refusals are new *runtime* messages, and
 * they take the harder road — a whole-string entry plus the pattern for the one sentence that
 * carries a live server name, because an interpolated name must be isolated, not transliterated.
 */
class MagicConnectPersianV286Test {

    private fun isPersian(value: String): Boolean =
        value.any { it.code in 0x0600..0x06FF || it.code in 0x0750..0x077F || it.code in 0xFB50..0xFDFF }

    @Test
    fun theButtonsCopyIsPersianAndDoesNotFallBackToEnglish() {
        val copy = listOf(
            "Connect to the best",
            "Finding the best route",
            "Measures every server, then connects to the winner",
            "Finish the current measurement first",
            "Magic connect"
        )
        copy.forEach { english ->
            val persian = faTranslate(english)
            assertTrue("$english stayed English", isPersian(persian))
            assertFalse("$english did not change", persian == english)
        }
    }

    @Test
    fun everyRefusalIsAWholePersianSentence() {
        val refusals = listOf(
            "Magic connect • wait for the running measurement to finish",
            "Magic connect • MarbleNG is busy with another task",
            "Magic connect • the ranking is already running",
            "Magic connect • add a server first",
            "Magic connect • measuring the library"
        )
        refusals.forEach { english ->
            val persian = faTranslate(english)
            assertTrue("$english stayed English", isPersian(persian))
            assertFalse("$english did not change", persian == english)
            assertTrue(
                "$english lost its hyphen-free sentence: $persian",
                persian.contains("اتصال جادویی")
            )
        }
    }

    @Test
    fun theWinnerSentenceKeepsTheServerNameIsolated() {
        val translated = faTranslate("Magic connect • Berlin 01 is already the best route")
        assertTrue(translated.startsWith("اتصال جادویی"))
        assertTrue(translated.contains("Berlin 01"))
        assertTrue("the Latin name must be isolated", translated.contains("\u2068"))
        assertTrue(translated.contains("بهترین مسیر"))
    }

    @Test
    fun thePatternIsAnchoredSoItCannotSwallowALaterSentence() {
        // Only "… is already the best route" is matched. Any other Magic connect message still gets
        // its phrase translated and its Latin tail isolated, but keeps its own words.
        val other = faTranslate("Magic connect • three servers are queued")
        assertTrue("the phrase must still translate", other.startsWith("اتصال جادویی"))
        assertTrue("the live tail must still be isolated", other.contains("\u2068"))
        // The tail is isolated, so the orthography pass may insert half-spaces inside it; what must
        // not happen is the *pattern* claiming the sentence and rewriting "queued" into a verdict.
        assertFalse(other.contains("بهترین مسیر"))
    }
}
