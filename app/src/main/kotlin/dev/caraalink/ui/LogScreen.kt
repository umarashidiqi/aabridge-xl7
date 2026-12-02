package dev.caraalink.ui

import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.R
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.diagnostics.PerfStats
import dev.caraalink.diagnostics.SessionSummary
import dev.caraalink.ui.theme.Dash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAIL_LINES = 500

/** Which lines the viewer shows; [ALL] first, the order of the filter row. */
enum class LogFilter { ALL, PROBLEMS, ANDROID_AUTO, CAR }

private val problemWords = Regex("fail|error|exception|fatal|timeout|refus|reject", RegexOption.IGNORE_CASE)
/** ART's start-up chatter, mirrored from logcat; it says "failed" but is no fault of ours. */
private val noise = Regex("failed lock verification")

/** Lines look like `2026-12-02T10:11:12.345  [aa-session] text`. */
fun LogFilter.matches(line: String): Boolean = when (this) {
    LogFilter.ALL -> true
    LogFilter.PROBLEMS -> problemWords.containsMatchIn(line) && !noise.containsMatchIn(line)
    LogFilter.ANDROID_AUTO -> line.contains("[aa-")
    LogFilter.CAR -> line.contains("[car-") || line.contains("[wireless]") || line.contains("[phone]")
}

/** One line on how the last car session went, or null before the first one. */
fun sessionLine(context: Context, s: SessionSummary?): String? {
    s ?: return null
    val ago = DateUtils.getRelativeTimeSpanString(s.endedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
    return context.getString(R.string.last_session_line, ago, (s.durationMs / 60_000).toInt(), s.aaFps, s.aaReconnects)
}

/** The app's own log, newest first, with the head unit's ids hidden; share, save or clear it. */
@Composable
fun LogScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val logger = remember { DiagnosticLogger(context, "app") }
    var lines by remember { mutableStateOf<List<String>?>(null) }
    var filter by remember { mutableIntStateOf(0) }
    var reload by remember { mutableIntStateOf(0) }
    LaunchedEffect(reload) { lines = withContext(Dispatchers.IO) { logger.tail(TAIL_LINES) } }
    SubScreen(stringResource(R.string.logs_title), onBack) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            val summary = PerfStats.lastSession(context)
            if (summary != null) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Dash.Tile)
                        .border(1.dp, Dash.TileBorder, RoundedCornerShape(16.dp)).padding(14.dp),
                ) {
                    Text(stringResource(R.string.last_session_title), color = Dash.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(4.dp))
                    Text(sessionLine(context, summary) ?: "", color = Dash.Text, fontSize = 14.sp)
                    if (summary.aaDecoderMisses > 0 || summary.mirrorFramesDropped > 0) {
                        Text(
                            stringResource(R.string.last_session_drops, summary.aaDecoderMisses, summary.mirrorFramesDropped),
                            color = Dash.Muted, fontSize = 13.sp,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
            ChoiceRow(
                listOf(
                    stringResource(R.string.logs_all),
                    stringResource(R.string.logs_problems),
                    stringResource(R.string.logs_aa),
                    stringResource(R.string.logs_car),
                ),
                selected = filter,
                onSelect = { filter = it },
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                DashLink(stringResource(R.string.logs_refresh)) { reload++ }
                DashLink(stringResource(R.string.logs_share)) {
                    scope.launch {
                        runCatching { withContext(Dispatchers.IO) { logger.shareAllLogsIntent() } }
                            .onSuccess { context.startActivity(Intent.createChooser(it, null)) }
                            .onFailure { Toast.makeText(context, it.toString(), Toast.LENGTH_LONG).show() }
                    }
                }
                DashLink(stringResource(R.string.logs_save)) {
                    scope.launch {
                        val name = withContext(Dispatchers.IO) { logger.saveToDownloads(logger.latestLogFile()) }
                        val msg = if (name != null) context.getString(R.string.logs_saved, name) else context.getString(R.string.logs_save_failed)
                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    }
                }
                DashLink(stringResource(R.string.logs_clear)) {
                    scope.launch {
                        withContext(Dispatchers.IO) { DiagnosticLogger.clearAll(context) }
                        reload++
                    }
                }
            }
            val shown = lines?.filter { LogFilter.entries[filter].matches(it) }
            val text = when {
                shown == null -> stringResource(R.string.logs_loading)
                shown.isEmpty() -> stringResource(R.string.logs_empty)
                // Drop the date: the viewer is for today's drive, the shared file keeps it.
                else -> shown.joinToString("\n") { it.substringAfter('T') }
            }
            SelectionContainer {
                Text(
                    text,
                    color = Dash.Text,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Dash.Tile).padding(10.dp),
                )
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
