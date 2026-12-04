package dev.caraalink.video

import org.junit.Assert.assertEquals
import org.junit.Test

/** What the car keyboard types is spliced into JavaScript, so it must never break out of the string. */
class WebPanelTest {

    @Test
    fun plainTextIsQuotedAsIs() {
        assertEquals("\"dewa 19\"", WebPanel.jsString("dewa 19"))
    }

    @Test
    fun quotesBackslashesAndNewlinesAreEscaped() {
        assertEquals("\"a\\\"b\\\\c\\nd\"", WebPanel.jsString("a\"b\\c\nd"))
    }

    @Test
    fun lineSeparatorsAndControlCharactersCannotEndTheStatement() {
        assertEquals("\"\\u2028\\u0001\"", WebPanel.jsString(" \u0001"))
    }
}
