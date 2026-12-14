package dev.caraalink.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The release notes from docs/ read into versions, sections and points. */
class ChangelogTest {

    @Test
    fun headingsPointsAndWrappedLines() {
        val r = Changelog.parse(
            "1.19.1",
            """
            # AA Bridge CarbitLink 1.19.1

            ## Suara lebih bersih
            - Lewat hotspot, gambar dikirim lewat **Wi-Fi** dan
              suara lewat **Bluetooth**.
            - Masih kresek? Pakai kabel.

            ## Dari 1.19.0
            Mode cinema YouTube
            dan lewati iklan.
            """.trimIndent(),
        )

        assertEquals("AA Bridge CarbitLink 1.19.1", r.title)
        assertEquals(listOf("Suara lebih bersih", "Dari 1.19.0"), r.sections.map { it.heading })
        assertEquals(
            Changelog.Block(true, "Lewat hotspot, gambar dikirim lewat **Wi-Fi** dan suara lewat **Bluetooth**."),
            r.sections[0].blocks[0],
        )
        assertEquals(2, r.sections[0].blocks.size)
        assertEquals(Changelog.Block(false, "Mode cinema YouTube dan lewati iklan."), r.sections[1].blocks.single())
    }

    @Test
    fun versionsCompareAsNumbers() {
        assertTrue(Changelog.compare("1.19.1", Changelog.parts("1.9.0")) > 0)
        assertTrue(Changelog.compare("1.13.0", listOf(1, 13, 0)) == 0)
        assertTrue(Changelog.compare("1.12.9", listOf(1, 13, 0)) < 0)
    }
}
