package dev.caraalink.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.caraalink.R
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.settings.SettingsActivity
import dev.caraalink.ui.theme.Dash
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight

/** The guides reachable from Settings. */
enum class Guide { CONNECT, APPS, FERMATA, RADIO, FAQ }

private const val FERMATA_RELEASES = "https://github.com/AndreyPavlenko/Fermata/releases/latest"

@Composable
fun GuideScreen(guide: Guide, onBack: () -> Unit) {
    val context = LocalContext.current
    val title = when (guide) {
        Guide.CONNECT -> R.string.guide_connect
        Guide.APPS -> R.string.guide_apps
        Guide.FERMATA -> R.string.guide_fermata
        Guide.RADIO -> R.string.guide_radio
        Guide.FAQ -> R.string.guide_faq
    }
    SubScreen(stringResource(title), onBack, large = true) {
        when (guide) {
            Guide.CONNECT -> {
                StepSection(R.string.guide_once, R.array.guide_once_steps) {
                    GlowButton(stringResource(R.string.guide_open_aa), { AndroidAutoServer.openSettings(context) })
                }
                StepSection(R.string.guide_usb, R.array.guide_usb_steps)
                StepSection(R.string.guide_drive, R.array.guide_drive_steps)
                StepSection(R.string.guide_phone_mode, R.array.guide_phone_steps)
            }
            Guide.APPS -> {
                Tile { Text(stringResource(R.string.guide_apps_intro), color = Dash.Text, style = MaterialTheme.typography.bodyLarge) }
                StepSection(R.string.guide_apps_setup, R.array.guide_apps_setup_steps) {
                    Shot(R.drawable.guide_apps_setup, R.string.guide_apps_setup_caption)
                }
                StepSection(R.string.guide_apps_drive, R.array.guide_apps_drive_steps) {
                    Shot(R.drawable.guide_apps_home, R.string.guide_apps_home_caption)
                }
                StepSection(R.string.guide_apps_screen, R.array.guide_apps_screen_steps, before = {
                    Shot(R.drawable.guide_apps_dashboard, R.string.guide_apps_screen_caption)
                    Spacer(Modifier.height(12.dp))
                })
                StepSection(R.string.guide_apps_two, R.array.guide_apps_two_steps) {
                    Shot(R.drawable.guide_apps_small, R.string.guide_apps_two_caption)
                }
                StepSection(R.string.guide_apps_radio, R.array.guide_apps_radio_steps)
                StepSection(R.string.guide_apps_restart, R.array.guide_apps_restart_steps)
                Notice(R.string.guide_apps_safety)
            }
            Guide.FERMATA -> {
                Notice(R.string.guide_fermata_safety)
                StepSection(R.string.guide_youtube_panel, R.array.guide_youtube_panel_steps)
                Notice(R.string.guide_fermata_other)
                StepSection(R.string.guide_fermata_install, R.array.guide_fermata_install_steps) {
                    GlowButton(stringResource(R.string.guide_open_fermata), {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(FERMATA_RELEASES)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    })
                }
                StepSection(R.string.guide_fermata_allow, R.array.guide_fermata_allow_steps) {
                    GlowButton(stringResource(R.string.guide_open_aa), { AndroidAutoServer.openSettings(context) })
                    Spacer(Modifier.height(8.dp))
                    GlowButton(stringResource(R.string.guide_open_advanced), {
                        context.startActivity(Intent(context, SettingsActivity::class.java))
                    })
                }
                StepSection(R.string.guide_fermata_play, R.array.guide_fermata_play_steps)
            }
            Guide.RADIO -> {
                StepSection(R.string.guide_radio_allow, R.array.guide_radio_allow_steps) {
                    GlowButton(stringResource(R.string.guide_open_aa), { AndroidAutoServer.openSettings(context) })
                }
                StepSection(R.string.guide_radio_play, R.array.guide_radio_play_steps)
            }
            Guide.FAQ -> {
                val questions = stringArrayResource(R.array.faq_questions)
                val answers = stringArrayResource(R.array.faq_answers)
                var open by rememberSaveable { mutableIntStateOf(-1) }
                val callsQuestion = stringResource(R.string.faq_calls_question)
                Tile {
                    questions.forEachIndexed { i, q ->
                        FaqItem(q, answers.getOrElse(i) { "" }, open == i, onToggle = { open = if (open == i) -1 else i }) {
                            // Apps cannot switch the call profile off themselves, so take the driver there.
                            if (q == callsQuestion) {
                                GlowButton(stringResource(R.string.faq_open_bluetooth), {
                                    context.startActivity(Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS))
                                })
                            }
                        }
                    }
                }
            }
        }
        if (guide == Guide.FAQ) SupportCard()
        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) { SendLogsLink() }
    }
}

@Composable
private fun Tile(content: @Composable ColumnScope.() -> Unit) {
    // The same glass card as Settings and Advanced.
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(shape)
            .background(Dash.CardFill)
            .border(1.dp, Dash.CardBorder, shape)
            .padding(16.dp),
        content = content,
    )
}

/** A titled list of numbered steps, with optional buttons under it. */
@Composable
private fun StepSection(
    title: Int,
    steps: Int,
    before: (@Composable ColumnScope.() -> Unit)? = null,
    actions: (@Composable ColumnScope.() -> Unit)? = null,
) {
    Tile {
        Text(stringResource(title), color = Dash.Text, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
        Spacer(Modifier.height(12.dp))
        before?.invoke(this)
        stringArrayResource(steps).forEachIndexed { i, step ->
            Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.Top) {
                Box(
                    Modifier.size(26.dp).clip(CircleShape).background(Dash.Emerald.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${i + 1}", color = Dash.Emerald, style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.width(12.dp))
                Text(step, color = Dash.Text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            }
        }
        if (actions != null) {
            Spacer(Modifier.height(4.dp))
            actions()
        }
    }
}

/** A screenshot from the phone or the car, full width with rounded corners, and a line under it. */
@Composable
private fun Shot(image: Int, caption: Int) {
    val shape = RoundedCornerShape(12.dp)
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(image),
        contentDescription = stringResource(caption),
        contentScale = androidx.compose.ui.layout.ContentScale.FillWidth,
        modifier = Modifier.fillMaxWidth().clip(shape).border(1.dp, Dash.CardBorder, shape),
    )
    Spacer(Modifier.height(6.dp))
    Text(stringResource(caption), color = Dash.HomeMuted, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Notice(text: Int) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 8.dp)
            .clip(shape)
            .background(Dash.Amber.copy(alpha = 0.10f))
            .border(1.dp, Dash.Amber.copy(alpha = 0.45f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.Warning, contentDescription = null, tint = Dash.Amber)
        Text(stringResource(text), color = Color(0xFFFDE68A), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun FaqItem(question: String, answer: String, open: Boolean, onToggle: () -> Unit, action: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onToggle).padding(vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                question,
                color = if (open) Dash.Accent else Dash.Text,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = Dash.Muted,
            )
        }
        AnimatedVisibility(open) {
            Column {
                Text(answer, color = Dash.Muted, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(top = 8.dp))
                action()
            }
        }
    }
}
