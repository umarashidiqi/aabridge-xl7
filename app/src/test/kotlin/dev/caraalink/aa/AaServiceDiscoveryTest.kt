package dev.caraalink.aa

import dev.caraalink.aa.AaServiceDiscovery.AaResolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Headless coverage for the margin-autodetect geometry (claude/roadmap.md's
 * open per-side-vs-total question): this only tests the aspect-ratio math,
 * not which semantics AA actually gives `width_margin`/`height_margin` on
 * the wire -- that part still needs a live car (see AppSettings.aaAutoCrop).
 */
class AaServiceDiscoveryTest {

    @Test
    fun `split mode gives Android Auto only its panel's width to lay out for`() {
        assertEquals(1920, AaServiceDiscovery.splitPanelWidth(1920, 0f))
        assertEquals(1248, AaServiceDiscovery.splitPanelWidth(1920, 0.65f))
        // 1248x720 is narrower than 16:9, so AA trims width rather than height.
        val (widthMargin, heightMargin) = AaServiceDiscovery.autoMargin(AaResolution.R1920X1080, carWidth = 1248, carHeight = 720)
        assertEquals(true, widthMargin > 0)
        assertEquals(0, heightMargin)
    }

    @Test
    fun `this car (1920x720, 2point67-to-1) crops height off a 1920x1080 resolution`() {
        val (widthMargin, heightMargin) = AaServiceDiscovery.autoMargin(AaResolution.R1920X1080, carWidth = 1920, carHeight = 720)

        assertEquals(0, widthMargin)
        // desiredHeight = 1920 / (1920/720) = 720 -> margin = 1080 - 720 = 360
        assertEquals(360, heightMargin)
    }

    @Test
    fun `a resolution wider than the car crops width instead`() {
        // Contrived: a car taller for its width than any real AA resolution (aspect 1.0),
        // so a 16:9 resolution is the one that's "too wide" and needs a width crop.
        val (widthMargin, heightMargin) = AaServiceDiscovery.autoMargin(AaResolution.R1280X720, carWidth = 720, carHeight = 720)

        assertEquals(0, heightMargin)
        // desiredWidth = 720 * (720/720) = 720 -> margin = 1280 - 720 = 560
        assertEquals(560, widthMargin)
    }

    @Test
    fun `an exact aspect match needs no crop`() {
        val (widthMargin, heightMargin) = AaServiceDiscovery.autoMargin(AaResolution.R1280X720, carWidth = 1280, carHeight = 720)

        assertEquals(0, widthMargin)
        assertEquals(0, heightMargin)
    }

    @Test
    fun `phone-plays-audio mode declares only a 16 kHz mono system sink, so AA keeps music on the phone`() {
        val response = AaProtobuf.parse(AaServiceDiscovery.build(AaServiceDiscovery.Config(phoneMediaAudio = true)))
        val audioService = response.filter { it.number == 1 }.map { AaProtobuf.parse(it.bytes!!) }
            .first { svc -> svc.first { it.number == 1 }.varint == AaServiceDiscovery.CHANNEL_MEDIA_SINK_MEDIA_AUDIO.toLong() }
        val sink = AaProtobuf.parse(audioService.first { it.number == 3 }.bytes!!)
        val audioConfig = AaProtobuf.parse(sink.first { it.number == 3 }.bytes!!)

        assertEquals(AaServiceDiscovery.AUDIO_STREAM_SYSTEM.toLong(), sink.first { it.number == 2 }.varint)
        assertEquals(16_000L to 1L, audioConfig.first { it.number == 1 }.varint to audioConfig.first { it.number == 3 }.varint)
    }

    @Test
    fun `unknown car dimensions (no car connected yet) means no crop`() {
        val (widthMargin, heightMargin) = AaServiceDiscovery.autoMargin(AaResolution.R1920X1080, carWidth = 0, carHeight = 0)

        assertEquals(0, widthMargin)
        assertEquals(0, heightMargin)
    }

    @Test
    fun `a 1024x600 panel (Suzuki XL7) gets 720p, not 1080p`() {
        assertEquals(AaResolution.R1280X720, AaServiceDiscovery.panelFitResolution(1024, 600, portrait = false))
    }

    @Test
    fun `an 800x480 panel gets 800x480`() {
        assertEquals(AaResolution.R800X480, AaServiceDiscovery.panelFitResolution(800, 480, portrait = false))
    }

    @Test
    fun `a 1920x720 ultrawide still needs 1080p to cover its width`() {
        assertEquals(AaResolution.R1920X1080, AaServiceDiscovery.panelFitResolution(1920, 720, portrait = false))
    }

    @Test
    fun `a portrait 600x1024 panel gets 720x1280`() {
        assertEquals(AaResolution.R720X1280, AaServiceDiscovery.panelFitResolution(600, 1024, portrait = true))
    }

    @Test
    fun `an unknown panel picks nothing`() {
        assertEquals(null, AaServiceDiscovery.panelFitResolution(0, 0, portrait = false))
    }

    @Test
    fun `developer head unit mode introduces itself as Google's Desktop Head Unit`() {
        val dhu = String(AaServiceDiscovery.build(AaServiceDiscovery.Config(devHeadUnit = true)), Charsets.ISO_8859_1)
        val plain = String(AaServiceDiscovery.build(AaServiceDiscovery.Config()), Charsets.ISO_8859_1)
        assertEquals(true, dhu.contains("Desktop Head Unit"))
        assertEquals(false, plain.contains("Desktop Head Unit"))
    }

    @Test
    fun `the chosen name is what Android Auto is told`() {
        val sdr = String(AaServiceDiscovery.build(AaServiceDiscovery.Config(displayName = "Mobil Ayah")), Charsets.UTF_8)
        assertEquals(true, sdr.contains("Mobil Ayah"))
    }

    /** Channel ids of every Service in a ServiceDiscoveryResponse, with the Service field each carries. */
    private fun services(sdr: ByteArray): Map<Int, List<Int>> =
        AaProtobuf.parse(sdr).filter { it.number == 1 }.associate { ch ->
            val fields = AaProtobuf.parse(ch.bytes!!)
            fields.first { it.number == 1 }.varint.toInt() to fields.filter { it.number != 1 }.map { it.number }
        }

    @Test
    fun `navigation status is only registered when asked for`() {
        val off = services(AaServiceDiscovery.build(AaServiceDiscovery.Config()))
        assertEquals(false, off.containsKey(AaServiceDiscovery.CHANNEL_NAVIGATION_STATUS))

        val on = services(AaServiceDiscovery.build(AaServiceDiscovery.Config(navStatus = true)))
        assertEquals(listOf(8), on[AaServiceDiscovery.CHANNEL_NAVIGATION_STATUS])
        // Media playback status stays registered either way.
        assertEquals(listOf(9), off[AaServiceDiscovery.CHANNEL_MEDIA_PLAYBACK_STATUS])
    }

    @Test
    fun `navigation status asks for road names, not images`() {
        val sdr = AaServiceDiscovery.build(AaServiceDiscovery.Config(navStatus = true))
        val nav = AaProtobuf.parse(sdr).filter { it.number == 1 }.map { AaProtobuf.parse(it.bytes!!) }
            .first { f -> f.first { it.number == 1 }.varint.toInt() == AaServiceDiscovery.CHANNEL_NAVIGATION_STATUS }
        val service = AaProtobuf.parse(nav.first { it.number == 8 }.bytes!!)
        assertEquals(2L, service.first { it.number == 2 }.varint) // type = ENUM
        assertEquals(true, service.first { it.number == 1 }.varint > 0) // minimum_interval_ms
        assertEquals(null, service.firstOrNull { it.number == 3 }) // no image_options
    }

    @Test
    fun fullScreenAppsKeepsAndroidAutoUnderItsWidescreenRatio() {
        for ((carWidth, carHeight) in listOf(1024 to 600, 1920 to 720, 0 to 0)) {
            val res = AaResolution.R1280X720
            val (widthMargin, heightMargin) = AaServiceDiscovery.fullAppsMargin(res, carWidth, carHeight)
            val aspect = (res.width - widthMargin).toFloat() / (res.height - heightMargin)
            assertTrue("$carWidth x $carHeight -> $aspect", aspect <= 1.67f)
        }
        // A panel already narrower keeps its own shape.
        assertEquals(AaServiceDiscovery.autoMargin(AaResolution.R1280X720, 800, 600), AaServiceDiscovery.fullAppsMargin(AaResolution.R1280X720, 800, 600))
    }
}
