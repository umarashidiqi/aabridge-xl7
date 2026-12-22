package dev.caraalink.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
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
/** While a QR is open the payment lands any second, so ask more often. */
private const val QRIS_CHECK_MS = 4_000L

/**
 * Shown instead of Home once the free opens are used up. It offers a QRIS payment (BorderPay, nothing to
 * type) or a Saweria donation with the phone's code, and checks every few seconds so the app opens by
 * itself after either lands.
 */
@Composable
fun DonateScreen(onBack: (() -> Unit)?, onUnlocked: () -> Unit) {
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
    var qris by remember { mutableStateOf<Donation.Qris?>(null) }
    var choosingAmount by remember { mutableStateOf(false) }
    /** The amount of the last QR, so "New QR" after it lapses asks for the same. */
    var lastAmount by remember { mutableStateOf<Int?>(null) }

    suspend fun check(quiet: Boolean, ask: () -> Donation.Check = { Donation.checkWithServer(context) }) {
        if (checking) return
        checking = true
        if (!quiet) status = context.getString(R.string.donate_checking)
        val result = withContext(Dispatchers.IO) { ask() }
        checking = false
        when (result) {
            Donation.Check.Unlocked -> {
                qris = null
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
                delay(if (qris != null) QRIS_CHECK_MS else AUTO_CHECK_MS)
            }
        }
    }

    var making by remember { mutableStateOf(false) }
    fun makeQris(amount: Int) {
        if (making) return
        making = true
        lastAmount = amount
        status = context.getString(R.string.donate_qris_creating)
        scope.launch {
            val result = withContext(Dispatchers.IO) { Donation.createQris(context, amount) }
            making = false
            when (result) {
                is Donation.QrisResult.Ready -> { status = null; choosingAmount = false; qris = result.qris }
                Donation.QrisResult.AlreadyUnlocked -> { status = null; choosingAmount = false; check(quiet = false) }
                is Donation.QrisResult.Failed -> {
                    qris = null
                    // On top of the amount dialog, where the buyer is looking; the status line is behind it.
                    Toast.makeText(context, context.getString(R.string.donate_qris_failed, result.message), Toast.LENGTH_LONG).show()
                    status = context.getString(R.string.donate_qris_failed, result.message)
                }
            }
        }
    }

    // One screen: the parts spread over the height on an ordinary phone, and only a very short one
    // (or a large font) scrolls.
    BoxWithConstraints(Modifier.fillMaxSize().dashGlow(Dash.GlowAccent).systemBarsPadding()) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = maxHeight).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // The back arrow as on the Settings pages, beside the wordmark; none at the gate.
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) {
                    IconButton(onClick = onBack, modifier = Modifier.padding(start = 8.dp)) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back), tint = Dash.Accent)
                    }
                }
                BrandBar(Modifier.weight(1f).offset(x = if (onBack != null) (-12).dp else 0.dp))
            }
            Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.donate_title), style = MaterialTheme.typography.headlineSmall, color = Dash.Text, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.donate_body, Donation.TRIAL_DAYS),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Dash.Muted,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(20.dp))
                GlowButton(stringResource(R.string.donate_qris_pay), { status = null; choosingAmount = true })
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.donate_qris_caption), color = Dash.Muted, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                Spacer(Modifier.height(20.dp))
                Text(stringResource(R.string.donate_saweria_or).uppercase(), color = Dash.Muted, style = MaterialTheme.typography.labelSmall)
                Spacer(Modifier.height(12.dp))
                Text(stringResource(R.string.donate_code_label), color = Dash.Muted, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                // The code and its copy button in one chip: a tap anywhere copies it.
                Row(
                    Modifier
                        .clip(RoundedCornerShape(14.dp))
                        .background(Dash.Accent.copy(alpha = 0.08f))
                        .border(1.dp, Dash.Accent.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                        .clickable(onClickLabel = stringResource(R.string.donate_copy)) { copyCode() }
                        .padding(start = 20.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(code, color = Dash.Accent, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        stringResource(R.string.donate_copy_short).uppercase(),
                        color = Dash.OnAccent,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Dash.Accent).padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            Column(Modifier.padding(horizontal = 24.dp)) {
                StepText(1, R.string.donate_step1)
                StepText(2, R.string.donate_step2)
                StepText(3, R.string.donate_step3)
                Spacer(Modifier.height(6.dp))
                // The one mistake donors make: no code in the message. Say what to do before they hit it.
                Text(boldText(R.string.donate_forgot_note), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
            }
            Column(Modifier.padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                SaweriaButton(stringResource(R.string.donate_open_saweria)) {
                    copyCode()
                    Donation.openSaweria(context)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                    DashLink(stringResource(R.string.donate_check)) { scope.launch { check(quiet = false) } }
                    DashLink(stringResource(R.string.donate_claim_short)) { status = null; claimOpen = true }
                }
                if (!claimOpen) status?.let {
                    Text(it, color = Dash.Amber, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                }
            }
            SupportCard(Modifier.padding(bottom = 8.dp), donated = true)
        }
    }

    qris?.let { q -> QrisDialog(q, onRenew = { makeQris(lastAmount ?: q.amount) }, onDismiss = { qris = null }) }
    if (choosingAmount) {
        QrisAmountDialog(
            onPick = ::makeQris,
            onDismiss = { choosingAmount = false },
            busy = making,
        )
    }

    if (claimOpen) {
        AlertDialog(
            onDismissRequest = { claimOpen = false },
            containerColor = Dash.Tile,
            titleContentColor = Dash.Text,
            textContentColor = Dash.Muted,
            title = { Text(stringResource(R.string.donate_claim_open), style = MaterialTheme.typography.titleMedium) },
            text = {
                Column {
                    Text(stringResource(R.string.donate_claim_hint), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(12.dp))
                    ClaimField(claimEmail, { claimEmail = it }, R.string.donate_claim_email, KeyboardType.Email)
                    Spacer(Modifier.height(8.dp))
                    ClaimField(claimAmount, { claimAmount = it.filter(Char::isDigit) }, R.string.donate_claim_amount, KeyboardType.Number)
                    status?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = Dash.Amber, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        if (claimEmail.isNotBlank() && claimAmount.isNotBlank()) {
                            scope.launch { check(quiet = false) { Donation.claim(context, claimEmail, claimAmount) } }
                        }
                    },
                    enabled = !checking,
                ) { Text(stringResource(R.string.donate_claim_send), color = Dash.Accent) }
            },
            dismissButton = {
                TextButton(onClick = { claimOpen = false }) { Text(stringResource(android.R.string.cancel), color = Dash.Muted) }
            },
        )
    }
}

/** Saweria under the QRIS button: outlined, so the one solid button stays the main way. */
@Composable
private fun SaweriaButton(text: String, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(MaterialTheme.shapes.medium)
            .border(1.dp, Dash.Accent.copy(alpha = 0.5f), MaterialTheme.shapes.medium)
            .clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Dash.Accent, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center)
    }
}

/** One step, its number in a small accent circle. */
@Composable
private fun StepText(n: Int, res: Int) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(24.dp).background(Dash.Accent.copy(alpha = 0.16f), CircleShape), contentAlignment = Alignment.Center) {
            Text(n.toString(), color = Dash.Accent, style = MaterialTheme.typography.labelMedium)
        }
        Spacer(Modifier.width(12.dp))
        Text(boldText(res), color = Dash.Text, style = MaterialTheme.typography.bodyMedium)
    }
}

/** A string resource with its <b> parts in bold (stringResource drops them). */
@Composable
private fun boldText(res: Int): androidx.compose.ui.text.AnnotatedString {
    val text = androidx.compose.ui.platform.LocalContext.current.resources.getText(res)
    return androidx.compose.ui.text.buildAnnotatedString {
        append(text.toString())
        (text as? android.text.Spanned)?.let { spanned ->
            for (span in spanned.getSpans(0, spanned.length, android.text.style.StyleSpan::class.java)) {
                if (span.style == android.graphics.Typeface.BOLD) addStyle(
                    androidx.compose.ui.text.SpanStyle(fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, color = Dash.Text),
                    spanned.getSpanStart(span), spanned.getSpanEnd(span),
                )
            }
        }
    }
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
