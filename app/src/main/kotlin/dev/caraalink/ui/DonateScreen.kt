package dev.caraalink.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import dev.caraalink.R
import dev.caraalink.donation.Donation
import dev.caraalink.ui.theme.Dash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale

private const val AUTO_CHECK_MS = 10_000L
/** While a QR is open the payment lands any second, so ask more often. */
private const val QRIS_CHECK_MS = 4_000L

private enum class PayWay { QRIS, SAWERIA }

/**
 * Shown instead of Home once the trial is over, or from Settings → Dukung. The driver picks QRIS
 * (BorderPay, nothing to type) or Saweria (the phone's code in the message); the card below holds that
 * way's steps and button. A status card says whether a payment has landed, checked every few seconds,
 * so the app opens by itself after either lands.
 */
@Composable
fun DonateScreen(onBack: (() -> Unit)?, onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val code = remember { Donation.deviceCode(context) }
    var way by rememberSaveable { mutableStateOf(PayWay.QRIS) }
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

    // Both webhooks land within seconds; keep asking while this screen is in front.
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
        scope.launch {
            val result = withContext(Dispatchers.IO) { Donation.createQris(context, amount) }
            making = false
            when (result) {
                is Donation.QrisResult.Ready -> { status = null; choosingAmount = false; qris = result.qris }
                Donation.QrisResult.AlreadyUnlocked -> { status = null; choosingAmount = false; check(quiet = false) }
                is Donation.QrisResult.Failed -> {
                    qris = null
                    // On top of the amount dialog, where the buyer is looking; the status card is behind it.
                    Toast.makeText(context, context.getString(R.string.donate_qris_failed, result.message), Toast.LENGTH_LONG).show()
                    status = context.getString(R.string.donate_qris_failed, result.message)
                }
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .dashGlow(Dash.GlowAccent)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        DonateHeader(onBack)
        Spacer(Modifier.height(18.dp))
        Text(
            stringResource(R.string.donate_title),
            color = Dash.Text,
            style = MaterialTheme.typography.headlineMedium.copy(fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
        )
        Spacer(Modifier.height(6.dp))
        // "Trial is over" only when it is: opened by choice during the trial, the page says how long is left.
        val daysLeft = remember { Donation.daysLeft(context) }
        val body = when {
            onBack == null || daysLeft == 0 -> stringResource(R.string.donate_body, Donation.TRIAL_DAYS)
            daysLeft == null -> stringResource(R.string.donate_body_before, Donation.TRIAL_DAYS)
            else -> pluralStringResource(R.plurals.donate_body_trial, daysLeft, daysLeft)
        }
        Text(body, color = Dash.HomeMuted, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 21.sp))
        Spacer(Modifier.height(14.dp))
        FactChips(minimum = if (way == PayWay.QRIS) QRIS_MIN else Donation.SAWERIA_MIN)

        Spacer(Modifier.height(22.dp))
        Text(stringResource(R.string.donate_choose), color = Dash.Text, style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.Bold))
        Spacer(Modifier.height(10.dp))
        EqualHeightPair(gap = 12.dp) {
            WayCard(
                title = stringResource(R.string.donate_way_qris),
                sub = stringResource(R.string.donate_way_qris_sub),
                badge = stringResource(R.string.donate_way_qris_badge),
                selected = way == PayWay.QRIS,
            ) { way = PayWay.QRIS }
            WayCard(
                title = stringResource(R.string.donate_way_saweria),
                sub = stringResource(R.string.donate_way_saweria_sub),
                badge = null,
                selected = way == PayWay.SAWERIA,
            ) { way = PayWay.SAWERIA }
        }

        Spacer(Modifier.height(14.dp))
        DonateCard {
            when (way) {
                PayWay.QRIS -> {
                    StepText(1, R.string.donate_qris_step1)
                    StepText(2, R.string.donate_qris_step2)
                    StepText(3, R.string.donate_qris_step3)
                    Spacer(Modifier.height(14.dp))
                    GradientButton(stringResource(R.string.donate_qris_pay), painterResource(R.drawable.ic_qr)) { status = null; choosingAmount = true }
                    Spacer(Modifier.height(12.dp))
                    Text(
                        stringResource(R.string.donate_qris_caption),
                        color = Dash.Muted,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                PayWay.SAWERIA -> {
                    CodeChip(code, copyCode)
                    Spacer(Modifier.height(12.dp))
                    StepText(1, R.string.donate_step1)
                    StepText(2, R.string.donate_step2)
                    StepText(3, R.string.donate_step3)
                    Spacer(Modifier.height(14.dp))
                    GradientButton(stringResource(R.string.donate_open_saweria), painterResource(R.drawable.ic_open_in_new)) {
                        copyCode()
                        Donation.openSaweria(context)
                    }
                    Spacer(Modifier.height(8.dp))
                    // The one mistake donors make: no code in the message. Say what to do before they hit it.
                    Text(boldText(R.string.donate_forgot_note), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
                    DashLink(stringResource(R.string.donate_claim_short), Modifier.fillMaxWidth()) { status = null; claimOpen = true }
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        StatusCard(message = status, checking = checking) { scope.launch { check(quiet = false) } }
        Spacer(Modifier.height(4.dp))
        // This page pads its sides already, so the card lines up with the ones above.
        SupportCard(donated = true, title = stringResource(R.string.donate_help), sidePadding = 0.dp)
        Spacer(Modifier.height(16.dp))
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

/** The round back button and "AA Bridge CarbitLink • v2.0.0"; no button at the gate, where there is no back. */
@Composable
private fun DonateHeader(onBack: (() -> Unit)?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.06f))
                    .clickable(role = Role.Button, onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back), tint = Dash.Text)
            }
            Spacer(Modifier.width(12.dp))
        }
        Text(
            "${stringResource(R.string.app_name)} • v${dev.caraalink.BuildConfig.VERSION_NAME}",
            color = Dash.HomeMuted,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
        )
    }
}

/** What the driver gets, in three small checks; the minimum follows the chosen way. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FactChips(minimum: Int) {
    val rupiah = NumberFormat.getIntegerInstance(Locale("in", "ID")).format(minimum)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FactChip(stringResource(R.string.donate_fact_once))
        FactChip(stringResource(R.string.donate_fact_min, rupiah))
        FactChip(stringResource(R.string.donate_fact_accent))
    }
}

@Composable
private fun FactChip(text: String) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.05f))
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Check, contentDescription = null, tint = Dash.Emerald, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = Dash.Text, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.SemiBold))
    }
}

/**
 * Two cards side by side at half the width each, both as tall as the taller one. Intrinsic heights do
 * not see the badge wrap inside a card, so the pair is measured once loose, then again at that height.
 */
@Composable
private fun EqualHeightPair(gap: androidx.compose.ui.unit.Dp, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.SubcomposeLayout(Modifier.fillMaxWidth()) { constraints ->
        val gapPx = gap.roundToPx()
        val w = (constraints.maxWidth - gapPx) / 2
        val tallest = subcompose("probe", content)
            .maxOfOrNull { it.measure(androidx.compose.ui.unit.Constraints(minWidth = w, maxWidth = w)).height } ?: 0
        val cards = subcompose("cards", content).map { it.measure(androidx.compose.ui.unit.Constraints.fixed(w, tallest)) }
        layout(constraints.maxWidth, tallest) {
            cards.getOrNull(0)?.place(0, 0)
            cards.getOrNull(1)?.place(w + gapPx, 0)
        }
    }
}

/** One way to pay: a radio dot, the name (and a badge), a line under it; the chosen one edged and lit. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WayCard(title: String, sub: String, badge: String?, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val edge by animateColorAsState(if (selected) Dash.Emerald else Dash.CardBorder, tween(Dash.Motion.SHORT), label = "wayEdge")
    Column(
        modifier
            .clip(shape)
            .background(
                if (selected) Brush.verticalGradient(listOf(Dash.Emerald.copy(alpha = 0.12f), Color.White.copy(alpha = 0.02f)))
                else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.035f), Color.White.copy(alpha = 0.035f))),
            )
            .border(if (selected) 2.dp else 1.dp, edge, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            RadioDot(selected, Modifier.padding(top = 1.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                // The badge sits beside the name, or under it on a narrow card; never cut.
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, color = Dash.Text, style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.ExtraBold), maxLines = 1)
                    if (badge != null) {
                        Text(
                            badge,
                            color = Dash.Emerald,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .align(Alignment.CenterVertically)
                                .clip(CircleShape)
                                .background(Dash.Emerald.copy(alpha = 0.14f))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(sub, color = Dash.HomeMuted, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 18.sp))
            }
        }
    }
}

@Composable
private fun RadioDot(on: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier.size(20.dp).border(2.dp, if (on) Dash.Emerald else Dash.Muted, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (on) Box(Modifier.size(10.dp).background(Dash.Emerald, CircleShape))
    }
}

/** The quiet glass card of the Home page, holding the chosen way's steps and button. */
@Composable
private fun DonateCard(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White.copy(alpha = 0.035f))
            .border(1.dp, Dash.CardBorder, shape)
            .padding(horizontal = 16.dp, vertical = 14.dp),
    ) { content() }
}

/** The main action: the accent gradient pill with an icon before the label and a soft glow, as on Home. */
@Composable
private fun GradientButton(text: String, icon: androidx.compose.ui.graphics.painter.Painter, onClick: () -> Unit) {
    val shape = RoundedCornerShape(30.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .shadow(28.dp, shape, ambientColor = Dash.Emerald.copy(alpha = 0.35f), spotColor = Dash.Emerald.copy(alpha = 0.35f))
            .clip(shape)
            .background(Brush.horizontalGradient(listOf(Dash.Emerald, Dash.EmeraldLight)))
            .border(1.dp, Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.45f), Color.Transparent)), shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, tint = Dash.OnEmerald, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(12.dp))
        Text(text, color = Dash.OnEmerald, style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.ExtraBold), textAlign = TextAlign.Center)
    }
}

/** The phone's code and its copy button in one chip, for Saweria's message: a tap anywhere copies it. */
@Composable
private fun CodeChip(code: String, onCopy: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(stringResource(R.string.donate_code_label), color = Dash.Muted, style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(Dash.Accent.copy(alpha = 0.08f))
                .border(1.dp, Dash.Accent.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                .clickable(onClickLabel = stringResource(R.string.donate_copy), onClick = onCopy)
                .padding(start = 18.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(code, color = Dash.Accent, style = MaterialTheme.typography.titleLarge, fontFamily = FontFamily.Monospace)
            Spacer(Modifier.width(12.dp))
            Text(
                stringResource(R.string.donate_copy_short).uppercase(),
                color = Dash.OnAccent,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Dash.Accent).padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
    }
}

/**
 * Whether a payment has landed: a grey dot and the automatic check while nothing has, the last message
 * (checking, not yet, failed) in amber once the driver asked or something went wrong.
 */
@Composable
private fun StatusCard(message: String?, checking: Boolean, onCheck: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White.copy(alpha = 0.035f))
            .border(1.dp, Dash.CardBorder, shape)
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(10.dp).background(if (message != null) Dash.Amber else Dash.Muted.copy(alpha = 0.6f), CircleShape))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.donate_status_none), color = Dash.Text, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, fontWeight = FontWeight.Bold))
            Text(
                message ?: stringResource(R.string.donate_status_auto, (AUTO_CHECK_MS / 1000).toInt()),
                color = if (message != null) Dash.Amber else Dash.HomeMuted,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp, lineHeight = 17.sp),
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            stringResource(R.string.donate_check_now),
            color = if (checking) Dash.Muted else Dash.Text,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.5.sp, fontWeight = FontWeight.Bold),
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .clip(CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                .clickable(enabled = !checking, role = Role.Button, onClick = onCheck)
                .padding(horizontal = 14.dp, vertical = 9.dp),
        )
    }
}

/** One step, its number in a small accent circle. */
@Composable
private fun StepText(n: Int, res: Int) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(26.dp).background(Dash.Emerald.copy(alpha = 0.14f), CircleShape), contentAlignment = Alignment.Center) {
            Text(n.toString(), color = Dash.Emerald, style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, fontWeight = FontWeight.Bold))
        }
        Spacer(Modifier.width(12.dp))
        Text(boldText(res), color = Dash.Text, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 15.sp, lineHeight = 21.sp))
    }
}

/** A string resource with its <b> parts in bold (stringResource drops them). */
@Composable
private fun boldText(res: Int): androidx.compose.ui.text.AnnotatedString {
    val text = LocalContext.current.resources.getText(res)
    return androidx.compose.ui.text.buildAnnotatedString {
        append(text.toString())
        (text as? android.text.Spanned)?.let { spanned ->
            for (span in spanned.getSpans(0, spanned.length, android.text.style.StyleSpan::class.java)) {
                if (span.style == android.graphics.Typeface.BOLD) addStyle(
                    androidx.compose.ui.text.SpanStyle(fontWeight = FontWeight.Bold, color = Dash.Text),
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
