package dev.caraalink.ui

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import dev.caraalink.R
import dev.caraalink.donation.Donation
import dev.caraalink.ui.theme.Dash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.NumberFormat
import java.util.Locale

/**
 * "Donasi lagi" for a phone that is already unlocked: QRIS (the amount, then the QR) or Saweria. The phone
 * stays unlocked whatever happens here; a paid QR only brings the thank-you and closes.
 */
@Composable
fun DonateAgainFlow(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var choosingAmount by remember { mutableStateOf(false) }
    var qris by remember { mutableStateOf<Donation.Qris?>(null) }
    var making by remember { mutableStateOf(false) }

    fun make(amount: Int) {
        if (making) return
        making = true
        scope.launch {
            val result = withContext(Dispatchers.IO) { Donation.createQris(context, amount, again = true) }
            making = false
            when (result) {
                is Donation.QrisResult.Ready -> qris = result.qris
                is Donation.QrisResult.Failed ->
                    Toast.makeText(context, context.getString(R.string.donate_qris_failed, result.message), Toast.LENGTH_LONG).show()
                // Only a Worker from before "again" answers this; say so rather than nothing.
                Donation.QrisResult.AlreadyUnlocked ->
                    Toast.makeText(context, context.getString(R.string.donate_qris_failed, context.getString(R.string.donate_again_unsupported)), Toast.LENGTH_LONG).show()
            }
        }
    }

    val current = qris
    if (current != null) {
        LaunchedEffect(current.reference) {
            while (true) {
                delay(4_000)
                if (withContext(Dispatchers.IO) { Donation.qrisPaid(current.reference) } == true) {
                    Toast.makeText(context, R.string.donate_again_thanks, Toast.LENGTH_LONG).show()
                    onClose()
                    break
                }
            }
        }
        QrisDialog(current, onRenew = { make(current.amount) }, onDismiss = onClose, again = true)
    } else if (choosingAmount) {
        QrisAmountDialog(onPick = ::make, onDismiss = onClose, busy = making)
    } else {
        AlertDialog(
            onDismissRequest = onClose,
            containerColor = Dash.Tile,
            titleContentColor = Dash.Text,
            textContentColor = Dash.Muted,
            title = { Text(stringResource(R.string.donate_again_title), style = MaterialTheme.typography.titleMedium) },
            text = {
                Column {
                    Text(stringResource(R.string.donate_again_body), style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(16.dp))
                    GlowButton(stringResource(R.string.donate_qris_pay), { choosingAmount = true })
                    Spacer(Modifier.height(8.dp))
                    DashLink(stringResource(R.string.donate_open_saweria), Modifier.fillMaxWidth()) {
                        Toast.makeText(context, R.string.donate_again_thanks, Toast.LENGTH_SHORT).show()
                        Donation.openSaweria(context)
                        onClose()
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = onClose) { Text(stringResource(R.string.donate_qris_close), color = Dash.Muted) }
            },
        )
    }
}

/** The amounts offered first; any other is typed. */
private val PRESETS = listOf(10_000, 25_000, 50_000, 100_000)

/** The least a typed amount may be; the Worker's QRIS_MIN_AMOUNT holds the same floor. */
const val QRIS_MIN = 10_000

private fun rupiah(amount: Int): String = NumberFormat.getIntegerInstance(Locale("in", "ID")).format(amount)

/**
 * The amount before the QR is made: a preset (Rp 25.000 to begin with) or one typed by hand, which
 * clears the preset. A typed amount below [QRIS_MIN] cannot be sent; the Worker checks the same floor and
 * the QRIS ceiling.
 * [busy] while the QR is being made: the button says so and does not send a second request.
 */
@Composable
fun QrisAmountDialog(onPick: (Int) -> Unit, onDismiss: () -> Unit, busy: Boolean = false) {
    var preset by remember { mutableStateOf<Int?>(25_000) }
    var typed by remember { mutableStateOf("") }
    val typedAmount = typed.toIntOrNull()
    val tooLow = typedAmount != null && typedAmount < QRIS_MIN
    val amount = if (typed.isEmpty()) preset else typedAmount?.takeIf { !tooLow }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Dash.Tile,
        titleContentColor = Dash.Text,
        textContentColor = Dash.Muted,
        title = { Text(stringResource(R.string.donate_qris_choose), style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                PRESETS.chunked(2).forEach { pair ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pair.forEach { value ->
                            val on = typed.isEmpty() && preset == value
                            Box(
                                Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (on) Dash.Accent.copy(alpha = 0.18f) else androidx.compose.ui.graphics.Color.Transparent)
                                    .border(1.dp, if (on) Dash.Accent else Dash.Accent.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                                    .clickable(role = Role.RadioButton) { preset = value; typed = "" },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    stringResource(R.string.donate_qris_amount, rupiah(value)),
                                    color = if (on) Dash.Accent else Dash.Text,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = typed,
                    onValueChange = { typed = it.filter(Char::isDigit).take(8) },
                    label = { Text(stringResource(R.string.donate_qris_other)) },
                    singleLine = true,
                    isError = tooLow,
                    supportingText = if (tooLow) {
                        { Text(stringResource(R.string.donate_qris_min, rupiah(QRIS_MIN)), color = Dash.Amber) }
                    } else null,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Dash.Accent,
                        unfocusedBorderColor = Dash.Accent.copy(alpha = 0.35f),
                        focusedTextColor = Dash.Text,
                        unfocusedTextColor = Dash.Text,
                        focusedLabelColor = Dash.Accent,
                        unfocusedLabelColor = Dash.Muted,
                        cursorColor = Dash.Accent,
                        errorBorderColor = Dash.Amber,
                        errorLabelColor = Dash.Amber,
                        errorTextColor = Dash.Text,
                        errorCursorColor = Dash.Amber,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Text(stringResource(R.string.donate_qris_other_hint, rupiah(QRIS_MIN)), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = { amount?.let(onPick) }, enabled = amount != null && !busy) {
                Text(
                    when {
                        busy -> stringResource(R.string.donate_qris_creating)
                        amount != null -> stringResource(R.string.donate_qris_make, rupiah(amount))
                        else -> stringResource(R.string.donate_qris_pay)
                    },
                    color = if (amount != null && !busy) Dash.Accent else Dash.Muted,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.donate_qris_close), color = Dash.Muted) }
        },
    )
}

/**
 * The QRIS to pay, its amount and how long it stays valid. Most buyers pay from this same phone, where a
 * QR on screen cannot be scanned, so the QR saves to the gallery for the e-wallet's "scan from gallery".
 * The donate screen keeps checking meanwhile and closes this once the payment lands.
 */
@Composable
fun QrisDialog(qris: Donation.Qris, onRenew: () -> Unit, onDismiss: () -> Unit, again: Boolean = false) {
    val context = LocalContext.current
    val bitmap = remember(qris.qr) { qrBitmap(qris.qr) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(qris.reference) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1_000)
        }
    }
    val leftMs = qris.expiresAtMs?.minus(now)
    val expired = leftMs != null && leftMs <= 0

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Dash.Tile,
        titleContentColor = Dash.Text,
        textContentColor = Dash.Muted,
        title = { Text(stringResource(R.string.donate_qris_title), style = MaterialTheme.typography.titleMedium) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(R.string.donate_qris_amount, rupiah(qris.amount)),
                    color = Dash.Accent,
                    style = MaterialTheme.typography.headlineSmall,
                )
                Spacer(Modifier.height(12.dp))
                // Always dark on white with a quiet zone, whatever the theme, or scanners miss it.
                Box(
                    Modifier.clip(RoundedCornerShape(12.dp)).background(androidx.compose.ui.graphics.Color.White).padding(12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        bitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.donate_qris_title),
                        filterQuality = FilterQuality.None,
                        alpha = if (expired) 0.15f else 1f,
                        modifier = Modifier.size(220.dp),
                    )
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    when {
                        expired -> stringResource(R.string.donate_qris_expired)
                        leftMs != null -> stringResource(R.string.donate_qris_valid, clock(leftMs))
                        else -> ""
                    },
                    color = if (expired) Dash.Amber else Dash.Muted,
                    style = MaterialTheme.typography.labelMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                Text(stringResource(if (again) R.string.donate_qris_same_phone_again else R.string.donate_qris_same_phone), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                qris.payUrl?.takeIf { !expired }?.let { url ->
                    DashLink(stringResource(R.string.donate_qris_page), Modifier.fillMaxWidth()) {
                        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                    }
                }
            }
        },
        confirmButton = {
            if (expired) {
                TextButton(onClick = onRenew) { Text(stringResource(R.string.donate_qris_new), color = Dash.Accent) }
            } else {
                TextButton(onClick = {
                    val saved = saveToGallery(context, bitmap, qris.reference)
                    Toast.makeText(context, if (saved) R.string.donate_qris_saved else R.string.donate_qris_save_failed, Toast.LENGTH_LONG).show()
                }) { Text(stringResource(R.string.donate_qris_save), color = Dash.Accent) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.donate_qris_close), color = Dash.Muted) }
        },
    )
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}

/** One pixel per module plus a 4-module quiet zone; drawn unfiltered, so it stays sharp at any size. */
private fun qrBitmap(text: String, scale: Int = 8): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0, mapOf(EncodeHintType.MARGIN to 4))
    val w = matrix.width * scale
    val h = matrix.height * scale
    val pixels = IntArray(w * h) { i -> if (matrix[(i % w) / scale, (i / w) / scale]) Color.BLACK else Color.WHITE }
    return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
}

/** Pictures/AA Bridge through MediaStore: no storage permission on Android 10+, which is all this app runs on. */
private fun saveToGallery(context: Context, bitmap: Bitmap, reference: String): Boolean = runCatching {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "QRIS-$reference.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/AA Bridge")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) } ?: return false
    resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
    true
}.getOrDefault(false)
