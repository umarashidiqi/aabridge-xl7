package dev.caraalink.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Face
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Person
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.BuildConfig
import dev.caraalink.R
import dev.caraalink.donation.Donation
import dev.caraalink.ui.theme.Dash

const val SUPPORT_EMAIL = "umar.namaku@gmail.com"
const val SUPPORT_DISCORD_NAME = "umarasik"
const val SUPPORT_DISCORD_ID = "593383394919055384"
const val SUPPORT_FACEBOOK_NAME = "umarashidiqi"
const val SUPPORT_FACEBOOK_URL = "https://www.facebook.com/$SUPPORT_FACEBOOK_NAME"
const val SUPPORT_WHATSAPP = "6285186168391"
const val SUPPORT_WHATSAPP_NAME = "+62 851-8616-8391"

/**
 * Where to get help: WhatsApp and email, prefilled with the phone's code so a donation or a bug can be
 * found, then Discord and Facebook. Shown in Settings, on the donation page and under the FAQ.
 * [donated]: opened from the donation page, so the WhatsApp message says the donation was made.
 * [title] replaces "Butuh bantuan?" with the amber help mark (the donation page's "Ada kendala?");
 * [sidePadding] is 0 on a page that pads its own sides.
 */
@Composable
fun SupportCard(
    modifier: Modifier = Modifier,
    initiallyOpen: Boolean = false,
    donated: Boolean = false,
    title: String? = null,
    sidePadding: androidx.compose.ui.unit.Dp = 16.dp,
) {
    val context = LocalContext.current
    // Folded to one quiet line by default; the contacts are a tap away, not in the way.
    var open by rememberSaveable { mutableStateOf(initiallyOpen) }
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = sidePadding, vertical = 8.dp)
            .clip(shape)
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, shape)
            .clickable { open = !open }
            .padding(horizontal = 16.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (title != null) {
                Icon(androidx.compose.ui.res.painterResource(R.drawable.ic_help), contentDescription = null, tint = Dash.Amber, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(12.dp))
                Text(title, color = Dash.Text, style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold), modifier = Modifier.weight(1f))
            } else {
                Icon(Icons.Rounded.Email, contentDescription = null, tint = Dash.Muted, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.support_title), color = Dash.Muted, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            }
            Icon(
                if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = Dash.Muted,
            )
        }
        AnimatedVisibility(open) {
          Column {
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.support_hint), color = Dash.Muted, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(12.dp))
        ContactRow(androidx.compose.ui.res.painterResource(R.drawable.ic_chat), stringResource(R.string.support_whatsapp), SUPPORT_WHATSAPP_NAME) { openSupportWhatsApp(context, donated) }
        Spacer(Modifier.height(8.dp))
        ContactRow(Icons.Rounded.Email, stringResource(R.string.support_email), SUPPORT_EMAIL) { openSupportEmail(context) }
        Spacer(Modifier.height(8.dp))
        ContactRow(Icons.Rounded.Face, stringResource(R.string.support_discord), SUPPORT_DISCORD_NAME) { openSupportDiscord(context) }
        Spacer(Modifier.height(8.dp))
        ContactRow(Icons.Rounded.Person, stringResource(R.string.support_facebook), SUPPORT_FACEBOOK_NAME) { openSupportFacebook(context) }
          }
        }
    }
}

/** An email to the maker, with the version and this phone's code already in it; the address copied without a mail app. */
fun openSupportEmail(context: android.content.Context) {
    val code = Donation.deviceCode(context)
    val body = context.getString(R.string.support_email_body, BuildConfig.VERSION_NAME, code, android.os.Build.MODEL, android.os.Build.VERSION.RELEASE)
    val mail = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:$SUPPORT_EMAIL"))
        .putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.support_email_subject, code))
        .putExtra(Intent.EXTRA_TEXT, body)
    runCatching { context.startActivity(Intent.createChooser(mail, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        .onFailure { copy(context, SUPPORT_EMAIL) }
}

/**
 * A WhatsApp chat with the maker, the message already holding this phone's code (and, from the donation
 * page, that the donation was made), so it can be matched without asking. wa.me opens the app, or the
 * browser without it; the number is copied when neither can.
 */
fun openSupportWhatsApp(context: android.content.Context, donated: Boolean) {
    val code = Donation.deviceCode(context)
    val text = context.getString(if (donated) R.string.support_wa_donated else R.string.support_wa_help, code) + "\n\n" +
        context.getString(R.string.support_wa_footer, BuildConfig.VERSION_NAME, android.os.Build.MODEL, android.os.Build.VERSION.RELEASE)
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(whatsAppUrl(SUPPORT_WHATSAPP, text))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { copy(context, SUPPORT_WHATSAPP_NAME) }
}

/** wa.me link to [number] with [text] typed in; spaces as %20, since WhatsApp shows a "+" literally. */
fun whatsAppUrl(number: String, text: String): String =
    "https://wa.me/$number?text=" + java.net.URLEncoder.encode(text, "UTF-8").replace("+", "%20")

/** The maker on Discord: the name copied first, since the profile link needs the app or a signed-in browser. */
fun openSupportDiscord(context: android.content.Context) {
    copy(context, SUPPORT_DISCORD_NAME)
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse("https://discord.com/users/$SUPPORT_DISCORD_ID")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** The maker on Facebook: the app takes the link when installed, the browser otherwise. */
fun openSupportFacebook(context: android.content.Context) {
    runCatching {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SUPPORT_FACEBOOK_URL)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.onFailure { copy(context, SUPPORT_FACEBOOK_URL) }
}

private fun copy(context: android.content.Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(text, text))
    Toast.makeText(context, context.getString(R.string.support_copied, text), Toast.LENGTH_SHORT).show()
}

@Composable
private fun ContactRow(icon: ImageVector, label: String, value: String, onClick: () -> Unit) =
    ContactRow(androidx.compose.ui.graphics.vector.rememberVectorPainter(icon), label, value, onClick)

@Composable
private fun ContactRow(icon: androidx.compose.ui.graphics.painter.Painter, label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Dash.Accent.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Dash.Accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Dash.Accent, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text(label, color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
            Text(value, color = Dash.Text, style = MaterialTheme.typography.titleSmall)
        }
    }
}
