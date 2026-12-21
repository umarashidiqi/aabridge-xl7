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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.sp
import androidx.lifecycle.repeatOnLifecycle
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

/** The redesign's top bar: a round back button and the page's name, big and bold. */
@Composable
internal fun LargeHeader(title: String, onBack: () -> Unit) {
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).background(Dash.CardFill).border(1.dp, Dash.CardBorder, CircleShape)
                .clickable(role = Role.Button, onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back), tint = Dash.Text)
        }
        Spacer(Modifier.width(14.dp))
        Text(
            title,
            color = Dash.Text,
            // One line: "Cara menyambung ke mobil" took two at headline size.
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * Page with a back arrow and a title; Settings, Help and About share it. A page that brings its own
 * lazy list passes [scroll] false, since a lazy list cannot sit inside a scrolling column.
 */
@Composable
fun SubScreen(
    title: String,
    onBack: (() -> Unit)?,
    scroll: Boolean = true,
    /** The redesigned pages (Advanced, the guides): Home's green backdrop and [LargeHeader]. */
    large: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val backdrop = if (large) Modifier.homeBackdrop() else Modifier.dashGlow(Dash.GlowIdle)
    Surface(Modifier.fillMaxSize().then(backdrop), color = Color.Transparent, contentColor = Dash.Text) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            if (large && onBack != null) LargeHeader(title, onBack) else SubScreenHeader(title, onBack)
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
    var langDialog by remember { mutableStateOf(false) }
    // Read again each time the tab comes back: the system's pairing dialog decides auto-connect, not this switch.
    var autoOn by remember { mutableStateOf(AppSettings.autoConnect(context)) }
    val lifecycle = androidx.compose.ui.platform.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) { autoOn = AppSettings.autoConnect(context) }
    }
    var festiveOn by remember { mutableStateOf(AppSettings.festiveTheme(context)) }
    Box(Modifier.fillMaxSize().homeBackdrop()) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding().wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            // A big title, as the reference; the back arrow only where this page is opened from elsewhere.
            Row(Modifier.fillMaxWidth().padding(start = if (onBack != null) 8.dp else 22.dp, end = 22.dp, top = 22.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onBack != null) IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.back), tint = Dash.Text)
                }
                Text(
                    stringResource(R.string.settings),
                    color = Dash.Text,
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.5).sp),
                )
            }
            StatusCard(onDonate)

            SettingsSection(R.string.settings_sec_connect, R.string.settings_sec_connect_sub)
            SettingsGroup {
                val autoName = AppSettings.autoConnectName(context)
                SettingsRow(
                    painterResource(R.drawable.ic_bluetooth), TINT_CONNECT,
                    if (autoOn && autoName != null) stringResource(R.string.settings_autoconnect_on, autoName) else stringResource(R.string.settings_autoconnect),
                    stringResource(R.string.settings_autoconnect_switch_hint),
                    Trailing.Switch(autoOn),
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
                Divider()
                SettingsRow(painterResource(R.drawable.ic_book), TINT_CONNECT, stringResource(R.string.guide_connect), stringResource(R.string.guide_connect_hint)) {
                    onGuide(Guide.CONNECT)
                }
                Divider()
                SettingsRow(painterResource(R.drawable.ic_tune), TINT_CONNECT, stringResource(R.string.settings_advanced), stringResource(R.string.settings_advanced_hint)) {
                    context.startActivity(Intent(context, SettingsActivity::class.java))
                }
            }

            SettingsSection(R.string.settings_sec_look, R.string.settings_sec_look_sub)
            SettingsGroup {
                SettingsRow(painterResource(R.drawable.ic_car), TINT_LOOK, stringResource(R.string.look_title), stringResource(R.string.look_row_hint), onClick = onCustomize)
                Divider()
                SettingsRow(
                    rememberVectorPainter(Icons.Rounded.Star), TINT_LOOK,
                    stringResource(R.string.settings_festive), stringResource(R.string.settings_festive_switch_hint),
                    Trailing.Switch(festiveOn),
                ) {
                    festiveOn = !festiveOn
                    AppSettings.setFestiveTheme(context, festiveOn)
                    ConnectWidget.refresh(context)
                }
                Divider()
                val lang = when (AppSettings.appLang(context)) {
                    "in" -> R.string.lang_in
                    "en" -> R.string.lang_en
                    else -> R.string.lang_system
                }
                SettingsRow(painterResource(R.drawable.ic_language), TINT_LOOK, stringResource(R.string.settings_language), null, Trailing.Value(stringResource(lang))) {
                    langDialog = true
                }
            }

            SettingsSection(R.string.settings_sec_car, R.string.settings_sec_car_sub)
            SettingsGroup {
                SettingsRow(painterResource(R.drawable.ic_route), TINT_CAR, stringResource(R.string.tripbook_title), stringResource(R.string.tripbook_row_hint), onClick = onTripBook)
                Divider()
                SettingsRow(painterResource(R.drawable.ic_grid), TINT_CAR, stringResource(R.string.guide_apps), stringResource(R.string.guide_apps_hint)) {
                    onGuide(Guide.APPS)
                }
                Divider()
                SettingsRow(painterResource(R.drawable.ic_site_video), TINT_CAR, stringResource(R.string.guide_fermata), stringResource(R.string.guide_fermata_hint)) {
                    onGuide(Guide.FERMATA)
                }
                Divider()
                SettingsRow(painterResource(R.drawable.ic_radio), TINT_CAR, stringResource(R.string.guide_radio), stringResource(R.string.guide_radio_hint)) {
                    onGuide(Guide.RADIO)
                }
            }

            SettingsSection(R.string.settings_sec_help, R.string.settings_sec_help_sub)
            SettingsGroup {
                SettingsRow(painterResource(R.drawable.ic_help), TINT_HELP, stringResource(R.string.guide_faq), stringResource(R.string.guide_faq_hint)) {
                    onGuide(Guide.FAQ)
                }
                Divider()
                SettingsRow(rememberVectorPainter(Icons.AutoMirrored.Rounded.List), TINT_HELP, stringResource(R.string.settings_logs), stringResource(R.string.settings_logs_hint), onClick = onLogs)
                Divider()
                SettingsRow(painterResource(R.drawable.ic_refresh), TINT_HELP, stringResource(R.string.help_setup_again), stringResource(R.string.settings_setup_hint)) {
                    AppSettings.setSetupComplete(context, false)
                    AppSettings.setDevModeConfirmed(context, false)
                    onRunSetup()
                }
                Divider()
                ContactRow()
            }

            SettingsSection(R.string.settings_sec_about, R.string.settings_sec_about_sub)
            SettingsGroup {
                SettingsRow(painterResource(R.drawable.ic_download), TINT_ABOUT, stringResource(R.string.settings_updates), null, Trailing.Value("v${BuildConfig.VERSION_NAME}")) {
                    UpdateChecker.checkNow(context, manual = true)
                }
                Divider()
                var autoCheck by remember { mutableStateOf(AppSettings.updateAutoCheck(context)) }
                SettingsRow(painterResource(R.drawable.ic_refresh), TINT_ABOUT, stringResource(R.string.settings_auto_update), stringResource(R.string.settings_auto_update_hint), Trailing.Switch(autoCheck)) {
                    autoCheck = !autoCheck
                    AppSettings.setUpdateAutoCheck(context, autoCheck)
                }
                Divider()
                SettingsRow(painterResource(R.drawable.ic_star), TINT_ABOUT, stringResource(R.string.changelog_title), stringResource(R.string.changelog_hint), onClick = onChangelog)
                Divider()
                SettingsRow(painterResource(R.drawable.ic_share), TINT_ABOUT, stringResource(R.string.settings_share), stringResource(R.string.settings_share_hint), Trailing.External) {
                    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, context.getString(R.string.share_text))
                    context.startActivity(Intent.createChooser(send, context.getString(R.string.settings_share)))
                }
                Divider()
                SettingsRow(rememberVectorPainter(Icons.Rounded.Info), TINT_ABOUT, stringResource(R.string.settings_about), stringResource(R.string.settings_about_hint), onClick = onAbout)
            }
            if (langDialog) LanguageDialog(onDismiss = { langDialog = false })
            Byline(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 20.dp).wrapContentWidth(Alignment.CenterHorizontally))
        }
    }
}

// The icon tiles' colour per group, as the reference: green to connect, violet for looks, blue in the car,
// amber for help, grey for the app itself. Connect follows the chosen accent.
private val TINT_CONNECT: Color @Composable get() = Dash.Emerald
private val TINT_LOOK = Color(0xFFA78BFA)
private val TINT_CAR = Color(0xFF38BDF8)
private val TINT_HELP = Color(0xFFFBBF24)
private val TINT_ABOUT = Color(0xFFC7D3CE)

/** The app at a glance: the tile and wordmark, car and version, and the donation button. */
@Composable
private fun StatusCard(onDonate: () -> Unit) {
    val context = LocalContext.current
    val donor = Donation.isUnlocked(context)
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 4.dp)
            .clip(shape)
            .background(Brush.linearGradient(listOf(Dash.Emerald.copy(alpha = 0.14f), Color.White.copy(alpha = 0.03f))))
            .border(1.dp, Dash.Emerald.copy(alpha = 0.30f), shape)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Brush.linearGradient(listOf(Dash.Accent, Dash.Teal))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(R.drawable.ic_car), contentDescription = null, tint = Dash.OnEmerald, modifier = Modifier.size(26.dp))
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.home_brand), color = Dash.Text, maxLines = 1,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
            )
            Text(
                "${AppSettings.carName(context)} • CarbitLink • v${BuildConfig.VERSION_NAME}",
                color = Dash.HomeMuted,
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // Only donors see a line here; the trial is left unsaid, the Dukung button is enough.
            if (donor) Text(stringResource(R.string.settings_status_donor), color = Dash.Emerald, style = MaterialTheme.typography.bodySmall)
        }
        if (!donor && Donation.enabled) {
            Text(
                stringResource(R.string.settings_support),
                color = Dash.OnAmber,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                modifier = Modifier
                    .padding(start = 8.dp)
                    .clip(CircleShape)
                    .background(Dash.Amber)
                    .clickable(role = Role.Button, onClick = onDonate)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            )
        } else if (donor && Donation.enabled) {
            // For a donor who wants to give again, say after an update that mattered: an offer, not a debt.
            Text(
                stringResource(R.string.settings_donate_again),
                color = Dash.Emerald,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .clip(CircleShape)
                    .border(1.dp, Dash.Emerald.copy(alpha = 0.6f), CircleShape)
                    .clickable(role = Role.Button) {
                        android.widget.Toast.makeText(context, R.string.donate_again_thanks, android.widget.Toast.LENGTH_SHORT).show()
                        Donation.openSaweria(context)
                    }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            )
        }
    }
}

/** A group's bold name and a line on what is in it. */
@Composable
internal fun SettingsSection(title: Int, subtitle: Int) {
    Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 22.dp, bottom = 8.dp)) {
        Text(stringResource(title), color = Dash.Text, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        Text(stringResource(subtitle), color = Dash.HomeMuted, style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp))
    }
}

/** A card holding a group's rows, with hairlines between them. */
@Composable
internal fun SettingsGroup(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 18.dp).clip(shape).background(Dash.CardFill).border(1.dp, Dash.CardBorder, shape),
        content = content,
    )
}

@Composable
internal fun Divider() = Box(Modifier.fillMaxWidth().padding(start = 72.dp).height(1.dp).background(Dash.CardBorder))

/** What sits at a row's end: a chevron to open a page, a switch, a value such as the language, or "opens outside". */
private sealed interface Trailing {
    data object Chevron : Trailing
    data class Switch(val on: Boolean) : Trailing
    data class Value(val text: String) : Trailing
    data object External : Trailing
}

/** Icon on a tinted tile, title, a line of what is inside, and its end ([Trailing]); a switch row flips on a tap anywhere. */
@Composable
private fun SettingsRow(icon: Painter, tint: Color, label: String, supporting: String? = null, trailing: Trailing = Trailing.Chevron, onClick: () -> Unit) {
    // Each label reads in its own script's direction but stays on the list's side.
    val side = if (LocalLayoutDirection.current == LayoutDirection.Ltr) TextAlign.Left else TextAlign.Right
    val own = TextStyle(textDirection = TextDirection.Content, textAlign = side)
    val action = if (trailing is Trailing.Switch) {
        Modifier.toggleable(value = trailing.on, role = Role.Switch, onValueChange = { onClick() })
    } else {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).then(action).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(tint.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = Dash.Text, style = MaterialTheme.typography.bodyLarge.merge(own), fontWeight = FontWeight.SemiBold)
            supporting?.let {
                Text(it, color = Dash.HomeMuted, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 18.sp).merge(own), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        when (trailing) {
            Trailing.Chevron -> Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Dash.HomeMuted)
            Trailing.External -> Icon(painterResource(R.drawable.ic_open_in_new), contentDescription = null, tint = Dash.HomeMuted, modifier = Modifier.size(18.dp))
            is Trailing.Value -> {
                Text(trailing.text, color = Dash.HomeMuted, style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Dash.HomeMuted)
            }
            is Trailing.Switch -> androidx.compose.material3.Switch(
                checked = trailing.on,
                onCheckedChange = null,
                colors = androidx.compose.material3.SwitchDefaults.colors(
                    checkedTrackColor = Dash.Emerald,
                    checkedThumbColor = Color.White,
                    uncheckedTrackColor = Color.White.copy(alpha = 0.10f),
                    uncheckedBorderColor = Dash.CardBorder,
                    uncheckedThumbColor = Dash.HomeMuted,
                ),
            )
        }
    }
}

/** Hubungi pembuat, with WhatsApp, Email, Discord and Facebook as buttons under the line. */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ContactRow() {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.Top) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(TINT_HELP.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_chat), contentDescription = null, tint = TINT_HELP, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.settings_contact), color = Dash.Text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            Text(stringResource(R.string.settings_contact_hint), color = Dash.HomeMuted, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp))
            Spacer(Modifier.height(10.dp))
            // Four chips wrap onto a second line on a narrow phone.
            androidx.compose.foundation.layout.FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf(
                    R.string.support_whatsapp to { openSupportWhatsApp(context, donated = false) },
                    R.string.support_email to { openSupportEmail(context) },
                    R.string.support_discord to { openSupportDiscord(context) },
                    R.string.support_facebook to { openSupportFacebook(context) },
                ).forEach { (label, open) ->
                    Text(
                        stringResource(label),
                        color = Dash.Text,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.06f))
                            .border(1.dp, Dash.CardBorder, CircleShape)
                            .clickable(role = Role.Button, onClick = open)
                            .heightIn(min = 40.dp)
                            .wrapContentHeight()
                            .padding(horizontal = 14.dp),
                    )
                }
            }
        }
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
