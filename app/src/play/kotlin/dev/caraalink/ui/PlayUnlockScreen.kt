package dev.caraalink.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.android.billingclient.api.ProductDetails
import dev.caraalink.R
import dev.caraalink.donation.Donation
import dev.caraalink.store.PlayUnlock
import dev.caraalink.ui.theme.Dash

/**
 * Shown instead of Home once the free trial is over, in the Play build. One purchase through Google
 * Play opens the app for good; a pending payment (minimarket, phone credit) opens it once Play says
 * the money arrived.
 */
@Composable
fun PlayUnlockScreen(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val state by PlayUnlock.state.collectAsState()
    var details by remember { mutableStateOf<ProductDetails?>(null) }
    var status by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(state) { if (state == PlayUnlock.State.UNLOCKED) onUnlocked() }

    // Back from Play's sheet or from paying elsewhere: ask Play again, and fetch the price.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            PlayUnlock.refresh()
            if (details == null) details = PlayUnlock.productDetails()
        }
    }

    Column(
        Modifier.fillMaxSize().dashGlow(Dash.GlowAccent).systemBarsPadding().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BrandBar(Modifier.fillMaxWidth())
        Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.unlock_title), style = MaterialTheme.typography.headlineMedium, color = Dash.Text, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.unlock_body, Donation.TRIAL_DAYS),
                style = MaterialTheme.typography.bodyLarge,
                color = Dash.Muted,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            if (state == PlayUnlock.State.PENDING) {
                Text(stringResource(R.string.unlock_pending), color = Dash.Amber, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
            }
            val product = details
            val price = product?.oneTimePurchaseOfferDetails?.formattedPrice
            GlowButton(
                if (price != null) stringResource(R.string.unlock_buy_price, price) else stringResource(R.string.unlock_buy),
                {
                    val activity = context.findActivity()
                    status = when {
                        product == null || activity == null -> context.getString(R.string.unlock_unavailable)
                        PlayUnlock.buy(activity, product) -> null
                        else -> context.getString(R.string.unlock_unavailable)
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
            DashLink(stringResource(R.string.unlock_restore)) {
                status = context.getString(R.string.unlock_checking)
                PlayUnlock.refresh()
            }
            status?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = Dash.Amber, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            }
            Spacer(Modifier.height(16.dp))
        }
        SupportCard()
        Spacer(Modifier.height(24.dp))
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
