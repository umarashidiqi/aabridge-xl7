package dev.caraalink.store

import android.content.Context
import androidx.compose.runtime.Composable
import dev.caraalink.donation.Donation
import dev.caraalink.ui.DonateScreen
import dev.caraalink.update.UpdateChecker

/** The GitHub APK: updates from GitHub Releases, unlocked by a Saweria donation. */
object StoreFlavor {
    fun checkForUpdatesIfDue(context: Context) = UpdateChecker.checkIfDue(context)
    fun checkForUpdatesNow(context: Context) = UpdateChecker.checkNow(context, manual = true)

    /** Nothing to set up: the donation token is checked offline. */
    fun init(context: Context) {}

    fun isUnlocked(context: Context): Boolean = Donation.hasDonationToken(context)

    @Composable
    fun UnlockScreen(onUnlocked: () -> Unit) = DonateScreen(onUnlocked)
}
