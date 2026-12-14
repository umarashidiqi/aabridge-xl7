package dev.caraalink.service

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import dev.caraalink.LocaleWrap
import dev.caraalink.MainActivity
import dev.caraalink.R
import dev.caraalink.connection.CarLink
import dev.caraalink.connection.ConnectionPhase
import dev.caraalink.connection.ConnectionStateHolder

/**
 * Home screen widget: the link's state and one connect/disconnect button, the same toggle as the
 * Quick Settings tile. The foreground service calls [refresh] whenever the state changes.
 */
class ConnectWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = render(context, manager, ids)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_TOGGLE) {
            ConnectToggle.toggle(context)
            refresh(context)
            return
        }
        super.onReceive(context, intent)
    }

    companion object {
        private const val ACTION_TOGGLE = "dev.caraalink.action.WIDGET_TOGGLE"

        /** What the widget last showed; snapshots change many times a second, the widget rarely. */
        @Volatile private var lastShown: String? = null

        /** Redraws every placed widget when what it shows has changed. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ConnectWidget::class.java))
            if (ids.isNotEmpty()) render(context, manager, ids, onlyIfChanged = true)
        }

        /** The widget's three faces, matching Home's Ready / Connecting / Live. */
        private enum class Look(val art: WidgetArt.State, val pillText: Int) {
            READY(WidgetArt.State.READY, R.string.widget_pill_ready),
            CONNECTING(WidgetArt.State.CONNECTING, R.string.widget_pill_connecting),
            LIVE(WidgetArt.State.LIVE, R.string.widget_pill_live),
        }

        private fun render(base: Context, manager: AppWidgetManager, ids: IntArray, onlyIfChanged: Boolean = false) {
            // The launcher has no idea of the app's own language choice.
            val context = LocaleWrap.wrap(base)
            val snapshot = ConnectionStateHolder.snapshot
            val active = ConnectToggle.linkActive(snapshot)
            val streaming = snapshot.phase == ConnectionPhase.STREAMING
            val status = when {
                streaming && snapshot.link == CarLink.USB -> R.string.widget_connected_usb
                streaming -> R.string.widget_connected
                active -> R.string.widget_waiting
                else -> R.string.widget_ready
            }
            val look = when {
                streaming -> Look.LIVE
                active -> Look.CONNECTING
                else -> Look.READY
            }
            val needsApp = ConnectToggle.needsApp(base)
            // While driving the next turn or the song says more than "connected".
            val line = snapshot.driveLine() ?: context.getString(status)
            val palette = dev.caraalink.ui.theme.AccentPalette.current
            val carName = dev.caraalink.settings.AppSettings.carName(base)
            val shown = "$look|$line|$needsApp|$palette|$carName"
            if (onlyIfChanged && shown == lastShown) return
            lastShown = shown
            // A donation that is due opens the app, as the tile does; a receiver may not start an activity.
            val tap = if (needsApp) {
                PendingIntent.getActivity(base, 0, Intent(base, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            } else {
                PendingIntent.getBroadcast(
                    base, 0,
                    Intent(base, ConnectWidget::class.java).setAction(ACTION_TOGGLE),
                    PendingIntent.FLAG_IMMUTABLE,
                )
            }
            val open = PendingIntent.getActivity(base, 1, Intent(base, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            // The accent the driver chose: drawn as bitmaps, since a widget cannot tint the app's own drawables.
            val main = palette.mainArgb
            val end = palette.endArgb
            val light = palette.lightArgb
            val grey = context.getColor(R.color.caraalink_text_secondary)
            val pillColor = when (look) {
                Look.READY -> grey
                Look.CONNECTING -> end
                Look.LIVE -> light
            }
            val pillText = context.getString(look.pillText)
            val views = RemoteViews(base.packageName, R.layout.widget_connect).apply {
                setTextViewText(R.id.widget_title, carName)
                setImageViewBitmap(R.id.widget_glow, WidgetArt.glow(context, main, if (look == Look.READY) 0x14 else 0x33))
                setImageViewBitmap(R.id.widget_ring, WidgetArt.ring(context, look.art, main, end, light))
                setInt(R.id.widget_icon, "setColorFilter", if (look == Look.READY) main else end)
                setTextViewText(R.id.widget_pill, pillText)
                setTextColor(R.id.widget_pill, pillColor)
                setImageViewBitmap(R.id.widget_pill_bg, WidgetArt.pill(context, pillText, 11f, pillColor))
                setTextViewText(R.id.widget_status, line)
                // A holiday greeting under the status; refreshed every 3 hours, so it turns over near midnight.
                val greeting = festiveGreeting(base)
                setViewVisibility(R.id.widget_greeting, if (greeting == null) android.view.View.GONE else android.view.View.VISIBLE)
                setTextViewText(R.id.widget_greeting, greeting.orEmpty())
                // One round button: unlink on glass to disconnect, power on the accent gradient to connect.
                val action = context.getString(if (active) R.string.home_disconnect else R.string.shortcut_connect_short)
                setImageViewBitmap(R.id.widget_button_bg, WidgetArt.button(context, active, main, end))
                setImageViewResource(R.id.widget_button_icon, if (active) R.drawable.widget_ic_link_off else R.drawable.widget_ic_power)
                setContentDescription(R.id.widget_button, action)
                setOnClickPendingIntent(R.id.widget_button, tap)
                setOnClickPendingIntent(R.id.widget_root, open)
            }
            manager.updateAppWidget(ids, views)
        }
    }
}

/** Today's holiday greeting for the widget, or null on an ordinary day or with the theme off. */
private fun festiveGreeting(context: Context): String? {
    if (!dev.caraalink.settings.AppSettings.festiveTheme(context)) return null
    val today = java.time.LocalDate.now()
    val preview = dev.caraalink.settings.AppSettings.festivePreview(context)
    val occasion = if (preview != "auto") dev.caraalink.ui.theme.Occasion.entries.firstOrNull { it.name == preview }
    else dev.caraalink.ui.theme.Occasions.on(today)
    occasion ?: return null
    val n = occasion.number(today)
    return "${occasion.emoji} " + context.getString(occasion.greeting, n, n - 1)
}
