package dev.caraalink.store

import android.content.Context
import androidx.compose.runtime.Composable
import dev.caraalink.ui.PlayUnlockScreen

/** The Play build: Play does the updating, and a one-time Play purchase unlocks it. */
object StoreFlavor {
    fun checkForUpdatesIfDue(context: Context) {}
    fun checkForUpdatesNow(context: Context) {}

    fun init(context: Context) = PlayUnlock.init(context)

    fun isUnlocked(context: Context): Boolean = PlayUnlock.isUnlocked(context)

    @Composable
    fun UnlockScreen(onUnlocked: () -> Unit) = PlayUnlockScreen(onUnlocked)
}
