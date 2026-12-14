package dev.caraalink.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.caraalink.R
import dev.caraalink.donation.Donation
import dev.caraalink.ui.theme.Dash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val AUTO_CHECK_MS = 10_000L

/**
 * Shown instead of Home once the free opens are used up. It explains, hands over the phone's code,
 * opens Saweria, and checks every few seconds so the app opens by itself after the donation lands.
 */
@Composable
fun DonateScreen(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val code = remember { Donation.deviceCode(context) }
    var status by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val copyCode = {
        context.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText(context.getString(R.string.donate_code_label), code))
        Toast.makeText(context, R.string.donate_code_copied, Toast.LENGTH_SHORT).show()
    }
    var claimOpen by remember { mutableStateOf(false) }
    var claimEmail by remember { mutableStateOf("") }
    var claimAmount by remember { mutableStateOf("") }

    suspend fun check(quiet: Boolean, ask: () -> Donation.Check = { Donation.checkWithServer(context) }) {
        if (checking) return
        checking = true
        if (!quiet) status = context.getString(R.string.donate_checking)
        val result = withContext(Dispatchers.IO) { ask() }
        checking = false
        when (result) {
            Donation.Check.Unlocked -> {
                Toast.makeText(context, R.string.donate_thanks, Toast.LENGTH_LONG).show()
                onUnlocked()
            }
            is Donation.Check.NotYet -> if (!quiet) status = result.message.ifBlank { context.getString(R.string.donate_not_yet) }
            is Donation.Check.Failed -> if (!quiet) status = context.getString(R.string.donate_failed, result.message)
        }
    }

    // Saweria's webhook lands within seconds; keep asking while this screen is in front.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                check(quiet = true)
                delay(AUTO_CHECK_MS)
            }
        }
    }

    Column(
        Modifier.fillMaxSize().dashGlow(Dash.GlowAccent).systemBarsPadding().verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        BrandBar(Modifier.fillMaxWidth())
        Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(12.dp))
            Text(stringResource(R.string.donate_title), style = MaterialTheme.typography.headlineMedium, color = Dash.Text, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.donate_body, Donation.TRIAL_DAYS),
                style = MaterialTheme.typography.bodyLarge,
                color = Dash.Muted,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(24.dp))
            Text(stringResource(R.string.donate_code_label), color = Dash.Muted, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                code,
                color = Dash.Accent,
                style = MaterialTheme.typography.headlineMedium,
                fontFamily = FontFamily.Monospace,
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(Dash.Accent.copy(alpha = 0.08f))
                    .border(1.dp, Dash.Accent.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                    .clickable { copyCode() }
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            )
            Spacer(Modifier.height(4.dp))
            DashLink(stringResource(R.string.donate_copy)) { copyCode() }
            Spacer(Modifier.height(16.dp))
            StepText(R.string.donate_step1)
            StepText(R.string.donate_step2)
            StepText(R.string.donate_step3)
            Spacer(Modifier.height(24.dp))
            GlowButton(stringResource(R.string.donate_open_saweria), {
                copyCode()
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Donation.SAWERIA_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            })
            Spacer(Modifier.height(8.dp))
            DashLink(stringResource(R.string.donate_check)) { scope.launch { check(quiet = false) } }
            DashLink(stringResource(R.string.donate_claim_open)) { claimOpen = !claimOpen }
            if (claimOpen) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.donate_claim_hint),
                    color = Dash.Muted,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
                ClaimField(claimEmail, { claimEmail = it }, R.string.donate_claim_email, KeyboardType.Email)
                Spacer(Modifier.height(8.dp))
                ClaimField(claimAmount, { claimAmount = it.filter(Char::isDigit) }, R.string.donate_claim_amount, KeyboardType.Number)
                Spacer(Modifier.height(12.dp))
                GlowButton(stringResource(R.string.donate_claim_send), {
                    if (claimEmail.isNotBlank() && claimAmount.isNotBlank()) {
                        scope.launch { check(quiet = false) { Donation.claim(context, claimEmail, claimAmount) } }
                    }
                })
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

@Composable
private fun StepText(res: Int) {
    Text(
        stringResource(res),
        color = Dash.Text,
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}

@Composable
private fun ClaimField(value: String, onChange: (String) -> Unit, label: Int, type: KeyboardType) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = type),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Dash.Accent,
            unfocusedBorderColor = Dash.Accent.copy(alpha = 0.35f),
            focusedTextColor = Dash.Text,
            unfocusedTextColor = Dash.Text,
            focusedLabelColor = Dash.Accent,
            unfocusedLabelColor = Dash.Muted,
            cursorColor = Dash.Accent,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}
