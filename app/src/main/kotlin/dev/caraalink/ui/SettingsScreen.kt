package dev.caraalink.ui

import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import dev.caraalink.BuildConfig
import dev.caraalink.donation.Donation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import dev.caraalink.service.ConnectWidget
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import dev.caraalink.R
import dev.caraalink.settings.SettingsActivity
import dev.caraalink.update.UpdateChecker

/**
 * The back arrow and the title every sub-page starts with, Advanced settings (a View screen) included.
 * A page that is a tab of the bottom bar passes [onBack] null: just the title, in line with the cards.
 */
@Composable
fun SubScreenHeader(title: String, onBack: (() -> Unit)?) {
    Row(Modifier.padding(horizontal = 8.dp, vertical = 8.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back), tint = Dash.Accent)
            }
            Spacer(Modifier.width(4.dp))
        } else {
            Spacer(Modifier.width(20.dp))
        }
        Text(title.uppercase(), color = Dash.Accent, style = MaterialTheme.typography.labelMedium)
    }
}

/**
 * Page with a back arrow and a title; Settings, Help and About share it. A page that brings its own
 * lazy list passes [scroll] false, since a lazy list cannot sit inside a scrolling column.
 */
@Composable
fun SubScreen(title: String, onBack: (() -> Unit)?, scroll: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxSize().dashGlow(Dash.GlowIdle), color = Color.Transparent, contentColor = Dash.Text) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            SubScreenHeader(title, onBack)
            // Rows stay a readable width on a wide (landscape) screen instead of running edge to edge.
            Column(
                Modifier.weight(1f).fillMaxWidth().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 640.dp)
                    .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier),
                content = content,
            )
        }
    }
}

@Composable
fun SettingsScreen(
    onBack: (() -> Unit)?,
    onGuide: (Guide) -> Unit,
    onAbout: () -> Unit,
    onCustomize: () -> Unit,
    onTripBook: () -> Unit,
    onLogs: () -> Unit,
    onChangelog: () -> Unit,
    onRunSetup: () -> Unit,
    onDonate: () -> Unit,
) {
    val context = LocalContext.current
    SubScreen(stringResource(R.string.settings), onBack) {
        StatusCard(onDonate)
        GroupLabel(R.string.settings_group_guides)
        DashGroup {
            SettingsRow(painterResource(R.drawable.ic_wifi), stringResource(R.string.guide_connect), stringResource(R.string.guide_connect_hint)) {
                onGuide(Guide.CONNECT)
            }
            SettingsRow(painterResource(R.drawable.ic_grid), stringResource(R.string.guide_apps), stringResource(R.string.guide_apps_hint)) {
                onGuide(Guide.APPS)
            }
            SettingsRow(rememberVectorPainter(Icons.Rounded.PlayArrow), stringResource(R.string.guide_fermata), stringResource(R.string.guide_fermata_hint)) {
                onGuide(Guide.FERMATA)
            }
            SettingsRow(painterResource(R.drawable.ic_radio), stringResource(R.string.guide_radio), stringResource(R.string.guide_radio_hint)) {
                onGuide(Guide.RADIO)
            }
            SettingsRow(painterResource(R.drawable.ic_help), stringResource(R.string.guide_faq), stringResource(R.string.guide_faq_hint)) {
                onGuide(Guide.FAQ)
            }
        }
        SupportCard()
        GroupLabel(R.string.settings_group_custom)
        DashGroup {
            SettingsRow(painterResource(R.drawable.ic_car), stringResource(R.string.look_title), stringResource(R.string.look_row_hint), onClick = onCustomize)
            SettingsRow(painterResource(R.drawable.ic_route), stringResource(R.string.tripbook_title), stringResource(R.string.tripbook_row_hint), onClick = onTripBook)
            var festiveOn by remember { mutableStateOf(AppSettings.festiveTheme(context)) }
            SettingsRow(
                rememberVectorPainter(Icons.Rounded.Star),
                stringResource(R.string.settings_festive),
                stringResource(if (festiveOn) R.string.settings_festive_on else R.string.settings_festive_off),
            ) {
                festiveOn = !festiveOn
                AppSettings.setFestiveTheme(context, festiveOn)
                ConnectWidget.refresh(context)
            }
            SettingsRow(painterResource(R.drawable.ic_tune), stringResource(R.string.settings_advanced), stringResource(R.string.settings_advanced_hint)) {
                context.startActivity(Intent(context, SettingsActivity::class.java))
            }
        }
        var langDialog by remember { mutableStateOf(false) }
        var autoOn by remember { mutableStateOf(AppSettings.autoConnect(context)) }
        GroupLabel(R.string.settings_group_app)
        DashGroup {
            val autoName = AppSettings.autoConnectName(context)
            SettingsRow(
                painterResource(R.drawable.ic_car),
                if (autoOn && autoName != null) stringResource(R.string.settings_autoconnect_on, autoName) else stringResource(R.string.settings_autoconnect),
                stringResource(R.string.settings_autoconnect_hint),
            ) {
                if (autoOn) {
                    dev.caraalink.settings.disableAutoConnect(context)
                    autoOn = false
                } else if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.TIRAMISU) {
                    android.widget.Toast.makeText(context, context.getString(R.string.autoconnect_need_13), android.widget.Toast.LENGTH_LONG).show()
                } else {
                    context.startActivity(Intent(context, dev.caraalink.settings.CompanionSetupActivity::class.java))
                }
            }
            SettingsRow(painterResource(R.drawable.ic_language), stringResource(R.string.settings_language), stringResource(R.string.settings_language_hint)) {
                langDialog = true
            }
            SettingsRow(painterResource(R.drawable.ic_share), stringResource(R.string.settings_share), stringResource(R.string.settings_share_hint)) {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_TEXT, context.getString(R.string.share_text))
                context.startActivity(Intent.createChooser(send, context.getString(R.string.settings_share)))
            }
            SettingsRow(rememberVectorPainter(Icons.Rounded.Refresh), stringResource(R.string.settings_updates), stringResource(R.string.settings_updates_hint)) {
                UpdateChecker.checkNow(context, manual = true)
            }
            SettingsRow(painterResource(R.drawable.ic_star), stringResource(R.string.changelog_title), stringResource(R.string.changelog_hint), onClick = onChangelog)
            SettingsRow(rememberVectorPainter(Icons.Rounded.Build), stringResource(R.string.help_setup_again), stringResource(R.string.settings_setup_hint)) {
                AppSettings.setSetupComplete(context, false)
                AppSettings.setDevModeConfirmed(context, false)
                onRunSetup()
            }
            SettingsRow(rememberVectorPainter(Icons.AutoMirrored.Rounded.List), stringResource(R.string.settings_logs), stringResource(R.string.settings_logs_hint), onClick = onLogs)
            SettingsRow(rememberVectorPainter(Icons.Rounded.Info), stringResource(R.string.settings_about), stringResource(R.string.settings_about_hint), onClick = onAbout)
        }
        if (langDialog) LanguageDialog(onDismiss = { langDialog = false })
        Byline(Modifier.padding(horizontal = 24.dp, vertical = 16.dp))
    }
}

/** The app at a glance: version, and where this phone stands with the donation. */
@Composable
private fun StatusCard(onDonate: () -> Unit) {
    val context = LocalContext.current
    val donor = Donation.isUnlocked(context)
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(shape)
            .background(Brush.linearGradient(listOf(Dash.GlowAccent, Dash.Tile)))
            .border(1.dp, Dash.Accent.copy(alpha = 0.35f), shape)
            .padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(CircleShape).background(Dash.Accent.copy(alpha = 0.15f)), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_car), contentDescription = null, tint = Dash.Accent, modifier = Modifier.size(28.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            // "AA Bridge CarbitLink" wrapped beside the Support button; the wordmark and a line under it, as on Home.
            Text(stringResource(R.string.home_brand), color = Dash.Text, style = MaterialTheme.typography.titleMedium, maxLines = 1)
            Text(
                "CarbitLink · v${BuildConfig.VERSION_NAME} · ${AppSettings.carName(LocalContext.current)}",
                color = Dash.Muted,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            // Only donors see a line here; the trial is left unsaid, the Dukung button is enough.
            if (donor) Text(stringResource(R.string.settings_status_donor), color = Dash.Accent, style = MaterialTheme.typography.bodyMedium)
        }
        if (!donor && Donation.enabled) {
            Text(
                stringResource(R.string.settings_support),
                color = Dash.OnAmber,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Dash.Amber)
                    .clickable(onClick = onDonate)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        } else if (donor && Donation.enabled) {
            // For a donor who wants to give again, say after an update that mattered: an offer, not a debt.
            Text(
                stringResource(R.string.settings_donate_again),
                color = Dash.Accent,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, Dash.Accent.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
                    .clickable {
                        android.widget.Toast.makeText(context, R.string.donate_again_thanks, android.widget.Toast.LENGTH_SHORT).show()
                        Donation.openSaweria(context)
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun GroupLabel(text: Int) {
    Text(
        stringResource(text).uppercase(),
        color = Dash.Muted,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(start = 28.dp, top = 16.dp, bottom = 4.dp),
    )
}

/** A dashboard tile holding a few rows. */
@Composable
private fun DashGroup(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(shape).background(Dash.Tile).border(1.dp, Dash.TileBorder, shape),
        content = content,
    )
}

/** Icon in a tinted badge, title, a line of what is inside, and a chevron. */
@Composable
private fun SettingsRow(icon: Painter, label: String, supporting: String? = null, onClick: () -> Unit) {
    // Each label reads in its own script's direction but stays on the list's side.
    val side = if (LocalLayoutDirection.current == LayoutDirection.Ltr) TextAlign.Left else TextAlign.Right
    val own = TextStyle(textDirection = TextDirection.Content, textAlign = side)
    // A plain row, not ListItem: ListItem moves the icon and the chevron to the top once the hint wraps
    // to a second line, which most of these do. Here both stay centred on the text, however long.
    Row(
        Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Dash.Accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = Dash.Accent, modifier = Modifier.size(22.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = Dash.Text, style = MaterialTheme.typography.bodyLarge.merge(own), fontWeight = FontWeight.SemiBold)
            supporting?.let { Text(it, color = Dash.Muted, style = MaterialTheme.typography.bodyMedium.merge(own)) }
        }
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Dash.Muted)
    }
}

/** Picks the UI language; a change is saved and the screen is rebuilt in the new language. */
@Composable
private fun LanguageDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val current = AppSettings.appLang(context)
    val options = listOf("system" to R.string.lang_system, "in" to R.string.lang_in, "en" to R.string.lang_en)
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.whats_new_ok)) } },
        title = { Text(stringResource(R.string.settings_language)) },
        text = {
            Column {
                options.forEach { (tag, label) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (tag != current) {
                                    AppSettings.setAppLang(context, tag)
                                    (context as? android.app.Activity)?.recreate()
                                }
                                onDismiss()
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = tag == current, onClick = null)
                        Spacer(Modifier.width(12.dp))
                        Text(stringResource(label))
                    }
                }
            }
        },
    )
}
