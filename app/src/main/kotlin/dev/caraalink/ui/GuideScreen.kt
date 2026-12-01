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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.R
import dev.caraalink.aa.AndroidAutoServer
import dev.caraalink.settings.SettingsActivity
import dev.caraalink.ui.theme.Dash

/** The three guides reachable from Settings. */
enum class Guide { CONNECT, FERMATA, GEARSLIP, FAQ }

private const val FERMATA_RELEASES = "https://github.com/AndreyPavlenko/Fermata/releases/latest"

@Composable
fun GuideScreen(guide: Guide, onBack: () -> Unit) {
    val context = LocalContext.current
    val title = when (guide) {
        Guide.CONNECT -> R.string.guide_connect
        Guide.FERMATA -> R.string.guide_fermata
        Guide.GEARSLIP -> R.string.guide_gearslip
        Guide.FAQ -> R.string.guide_faq
    }
    SubScreen(stringResource(title), onBack) {
        when (guide) {
            Guide.CONNECT -> {
                StepSection(R.string.guide_once, R.array.guide_once_steps) {
                    GlowButton(stringResource(R.string.guide_open_aa), { AndroidAutoServer.openSettings(context) })
                }
                StepSection(R.string.guide_drive, R.array.guide_drive_steps)
                StepSection(R.string.guide_phone_mode, R.array.guide_phone_steps)
            }
            Guide.FERMATA -> {
                Notice(R.string.guide_fermata_safety)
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
            Guide.GEARSLIP -> {
                StepSection(R.string.guide_gearslip_setup, R.array.guide_gearslip_steps) {
                    GlowButton(stringResource(R.string.look_source_download), {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AndroidAutoServer.GEARSLIP_DOWNLOAD)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    })
                }
                StepSection(R.string.guide_gearslip_tips_title, R.array.guide_gearslip_tips)
            }
            Guide.FAQ -> {
                val questions = stringArrayResource(R.array.faq_questions)
                val answers = stringArrayResource(R.array.faq_answers)
                var open by rememberSaveable { mutableIntStateOf(-1) }
                Tile {
                    questions.forEachIndexed { i, q ->
                        FaqItem(q, answers.getOrElse(i) { "" }, open == i) { open = if (open == i) -1 else i }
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
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(shape)
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, shape)
            .padding(16.dp),
        content = content,
    )
}

/** A titled list of numbered steps, with optional buttons under it. */
@Composable
private fun StepSection(title: Int, steps: Int, actions: (@Composable ColumnScope.() -> Unit)? = null) {
    Tile {
        Text(stringResource(title), color = Dash.Teal, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
        Spacer(Modifier.height(12.dp))
        stringArrayResource(steps).forEachIndexed { i, step ->
            Row(Modifier.padding(bottom = 12.dp), verticalAlignment = Alignment.Top) {
                Box(
                    Modifier.size(26.dp).clip(CircleShape).background(Dash.Teal.copy(alpha = 0.15f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("${i + 1}", color = Dash.Teal, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.width(12.dp))
                Text(step, color = Dash.Text, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.weight(1f))
            }
        }
        if (actions != null) {
            Spacer(Modifier.height(4.dp))
            actions()
        }
    }
}

@Composable
private fun Notice(text: Int) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(shape)
            .background(Dash.GlowAmber)
            .border(1.dp, Dash.Amber.copy(alpha = 0.4f), shape)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.Warning, contentDescription = null, tint = Dash.Amber)
        Text(stringResource(text), color = Dash.Amber, fontSize = 14.sp)
    }
}

@Composable
private fun FaqItem(question: String, answer: String, open: Boolean, onToggle: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = onToggle).padding(vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                question,
                color = if (open) Dash.Teal else Dash.Text,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Icon(
                if (open) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                contentDescription = null,
                tint = Dash.Muted,
            )
        }
        AnimatedVisibility(open) {
            Text(answer, color = Dash.Muted, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(top = 8.dp))
        }
    }
}
