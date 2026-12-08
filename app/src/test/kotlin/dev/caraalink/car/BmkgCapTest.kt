package dev.caraalink.car

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.OffsetDateTime

class BmkgCapTest {

    private val feed = """<?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0" xmlns:atom="http://www.w3.org/2005/Atom"><channel>
          <title>Peringatan Dini Cuaca BMKG</title>
          <link>https://cuaca.bmkg.go.id/data/public/cap/nowcast/id/rss.xml</link>
          <item><title>Hujan Lebat disertai Petir di Jambi</title>
            <link>https://cuaca.bmkg.go.id/data/public/cap/nowcast/id/CJI20261203004_alert.xml</link></item>
          <item><title>Hujan Sedang di Jawa Barat</title>
            <link>https://cuaca.bmkg.go.id/data/public/cap/nowcast/id/CJB20261203001_alert.xml</link></item>
        </channel></rss>"""

    // Trimmed from a real alert, 3 Dec 2026.
    private val alert = """<?xml version="1.0" ?>
        <alert xmlns="urn:oasis:names:tc:emergency:cap:1.2">
          <identifier>2.49.0.1.360.0.2026.12.03.13.15.004</identifier>
          <info>
            <event>Hujan Lebat dan Petir</event>
            <effective>2026-12-03T20:28:00+07:00</effective>
            <expires>2026-12-03T22:28:00+07:00</expires>
            <headline>Hujan Lebat disertai Petir di Jambi</headline>
            <area>
              <areaDesc>Jambi</areaDesc>
              <polygon>-2.20,101.55 -2.20,101.75 -2.40,101.75 -2.40,101.55 -2.20,101.55</polygon>
            </area>
          </info>
        </alert>"""

    @Test
    fun theFeedListsOnlyItsAlerts() {
        assertEquals(
            listOf(
                "https://cuaca.bmkg.go.id/data/public/cap/nowcast/id/CJI20261203004_alert.xml",
                "https://cuaca.bmkg.go.id/data/public/cap/nowcast/id/CJB20261203001_alert.xml",
            ),
            BmkgCap.parseFeedLinks(feed),
        )
    }

    @Test
    fun anAlertKeepsItsHeadlineTimesAndArea() {
        val a = BmkgCap.parseAlert(alert)
        assertNotNull(a)
        a!!
        assertEquals("2.49.0.1.360.0.2026.12.03.13.15.004", a.id)
        assertEquals("Hujan Lebat disertai Petir di Jambi", a.headline)
        val start = OffsetDateTime.parse("2026-12-03T20:28:00+07:00").toInstant().toEpochMilli()
        assertTrue(a.activeAt(start + 60_000))
        assertFalse(a.activeAt(start + 3 * 3_600_000))
        assertEquals(5, a.polygons.single().size)
    }

    @Test
    fun anAlertWithoutAnAreaIsDropped() {
        assertNull(BmkgCap.parseAlert(alert.replace(Regex("<area>.*</area>", RegexOption.DOT_MATCHES_ALL), "")))
    }

    @Test
    fun insideNearAndFarFromTheArea() {
        val area = BmkgCap.parseAlert(alert)!!.polygons.single()
        assertTrue(BmkgCap.inside(area, -2.30, 101.65))
        assertFalse(BmkgCap.inside(area, -2.30, 101.80))
        // ~5.5 km east of the edge: near enough to warn.
        assertTrue(BmkgCap.near(area, -2.30, 101.80))
        // ~50 km away: not.
        assertFalse(BmkgCap.near(area, -2.30, 102.20))
    }
}
