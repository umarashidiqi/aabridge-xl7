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
        /** Dash.Teal; RemoteViews cannot take app:tint. */
        private const val TEAL = 0xFF5EEAD4.toInt()

        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, ConnectWidget::class.java))
            if (ids.isNotEmpty()) render(context, manager, ids)
        }

        private fun render(base: Context, manager: AppWidgetManager, ids: IntArray) {
            // The launcher has no idea of the app's own language choice.
            val context = LocaleWrap.wrap(base)
            val snapshot = ConnectionStateHolder.snapshot
            val active = ConnectToggle.linkActive(snapshot)
            val status = when {
                snapshot.phase == ConnectionPhase.STREAMING && snapshot.link == CarLink.USB -> R.string.widget_connected_usb
                snapshot.phase == ConnectionPhase.STREAMING -> R.string.widget_connected
                active -> R.string.widget_waiting
                else -> R.string.widget_ready
            }
            // A donation that is due opens the app, as the tile does; a receiver may not start an activity.
            val tap = if (ConnectToggle.needsApp(base)) {
                PendingIntent.getActivity(base, 0, Intent(base, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            } else {
                PendingIntent.getBroadcast(
                    base, 0,
                    Intent(base, ConnectWidget::class.java).setAction(ACTION_TOGGLE),
                    PendingIntent.FLAG_IMMUTABLE,
                )
            }
            val open = PendingIntent.getActivity(base, 1, Intent(base, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val views = RemoteViews(base.packageName, R.layout.widget_connect).apply {
                setInt(R.id.widget_icon, "setColorFilter", TEAL)
                setTextViewText(R.id.widget_status, listOfNotNull(context.getString(status), snapshot.driveLine()).joinToString("\n"))
                setTextViewText(R.id.widget_button, context.getString(if (active) R.string.home_disconnect else R.string.shortcut_connect_short))
                setInt(R.id.widget_button, "setBackgroundResource", if (active) R.drawable.widget_button_off else R.drawable.widget_button_on)
                setOnClickPendingIntent(R.id.widget_button, tap)
                setOnClickPendingIntent(R.id.widget_root, open)
            }
            manager.updateAppWidget(ids, views)
        }
    }
}
