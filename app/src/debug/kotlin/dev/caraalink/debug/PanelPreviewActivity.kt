package dev.caraalink.debug

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.os.Bundle
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import dev.caraalink.aa.AaMediaStatus
import dev.caraalink.aa.AaProtobuf
import dev.caraalink.aa.Maneuver
import dev.caraalink.aa.NextTurn
import dev.caraalink.aa.NowPlaying
import dev.caraalink.car.DriveStats
import dev.caraalink.connection.ConnectionStateHolder
import dev.caraalink.settings.AppSettings
import dev.caraalink.video.PanelMedia
import dev.caraalink.video.PanelNav
import dev.caraalink.video.SidePanel
import dev.caraalink.video.SplitLayout
import java.io.ByteArrayOutputStream

/** Temporary: the split panel with sample data at a car screen's density, for a screenshot. */
class PanelPreviewActivity : Activity() {
    // The app's chosen language, as on the phone screens, so a screenshot matches them.
    override fun attachBaseContext(newBase: android.content.Context) =
        super.attachBaseContext(dev.caraalink.LocaleWrap.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val now = System.currentTimeMillis()
        AppSettings.setPanelPrayer(this, true)
        AppSettings.setLastWebUrl(this, null)
        DriveStats.reset(now - 47 * 60_000)
        DriveStats.onFix(-6.2000, 106.8166, 15f, 5f, now - 100_000)
        DriveStats.onFix(-6.2120, 106.8166, 16.9f, 5f, now + 120_000)
        // The info pill under the prayer time: the weather, or a BMKG warning with "alert".
        dev.caraalink.car.PanelInfo.weather = dev.caraalink.car.Weather.Now(29.4, dev.caraalink.car.Weather.Sky.CLOUDY, now)
        dev.caraalink.car.PanelInfo.alert = if (intent.getBooleanExtra("alert", false)) {
            dev.caraalink.car.WeatherAlert("x", "Hujan lebat disertai petir", "Hujan Lebat", now, now + 2 * 3_600_000L, emptyList())
        } else null
        if (!intent.getBooleanExtra("noCover", false)) {
            PanelMedia.onMessage(AaMediaStatus.MSG_METADATA, AaProtobuf.Writer()
                .string(1, "Tanpa Pesan Terakhir").string(2, "Seventeen").string(3, "Album")
                .bytes(4, cover()).int(6, 255).build())
            PanelMedia.onMessage(AaMediaStatus.MSG_STATUS, AaProtobuf.Writer().int(1, 2).int(3, 102).build())
        }
        if (!intent.getBooleanExtra("noNav", false)) {
            // A route of 4.5 km so far, so the bar shows how much is done.
            PanelNav.onMessage(0, ByteArray(0), NextTurn(null, null, remainingMeters = 4500))
        }
        ConnectionStateHolder.update {
            it.copy(nowPlaying = NowPlaying("Tanpa Pesan Terakhir", "Seventeen", playing = true), nextTurn = if (intent.getBooleanExtra("noNav", false)) null else NextTurn("Jl. Bambang Byson", "300 m", Maneuver.RIGHT, arriveInSec = 2820, remainingMeters = 1300))
        }

        // A car screen: about 1280x720 dp-wise, Android Auto on the left, the panel on the right.
        val car = createConfigurationContext(Configuration(resources.configuration).apply { densityDpi = intent.getIntExtra("dpi", 240) })
        val panelShare = intent.getIntExtra("panel", 40) / 100f
        setContentView(SplitLayout(this, 1f - panelShare, 0.3f, 0.8f, 24, panelOnRight = true, onRatioChanged = {}, onCollapse = {}).apply {
            val split = this
            setBackgroundColor(Color.BLACK)
            addView(TextView(this@PanelPreviewActivity).apply {
                text = "Android Auto"
                textSize = 22f
                setTextColor(Color.parseColor("#55606A"))
                gravity = Gravity.CENTER
                setBackgroundColor(Color.parseColor("#1B2228"))
            })
            addView(SidePanel(car, onCinema = { split.panelMaximized = it }) { _, _ -> })
        })
    }

    /** A sample cover: warm sunset gradient with a soft sun. */
    private fun cover(): ByteArray {
        val b = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        c.drawRect(0f, 0f, 300f, 300f, Paint().apply { shader = LinearGradient(0f, 0f, 0f, 300f, Color.parseColor("#F97316"), Color.parseColor("#7C2D92"), Shader.TileMode.CLAMP) })
        c.drawCircle(150f, 170f, 80f, Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = RadialGradient(150f, 170f, 80f, Color.parseColor("#FDE68A"), Color.parseColor("#FB923C"), Shader.TileMode.CLAMP) })
        c.drawRect(0f, 220f, 300f, 300f, Paint().apply { color = Color.parseColor("#3B0F4A") })
        return ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
    }
}
