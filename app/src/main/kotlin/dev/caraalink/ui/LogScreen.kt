package dev.caraalink.ui

import android.content.Context
import android.content.Intent
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.unit.dp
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
    val shown = lines?.filter { LogFilter.entries[filter].matches(it) }
    SubScreen(stringResource(R.string.logs_title), onBack, scroll = false) {
        // One lazy list for the controls and the lines: 500 lines are only composed as they scroll in.
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = Dash.Space.md, vertical = Dash.Space.sm)) {
            val summary = PerfStats.lastSession(context)
            if (summary != null) item(key = "summary") {
                Column(
                    Modifier.fillMaxWidth().padding(bottom = Dash.Space.md).clip(MaterialTheme.shapes.large).background(Dash.Tile)
                        .border(1.dp, Dash.TileBorder, MaterialTheme.shapes.large).padding(Dash.Space.md),
                ) {
                    Text(stringResource(R.string.last_session_title), color = Dash.Accent, style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(Dash.Space.xs))
                    Text(sessionLine(context, summary) ?: "", color = Dash.Text, style = MaterialTheme.typography.bodyLarge)
                    if (summary.aaDecoderMisses > 0 || summary.mirrorFramesDropped > 0) {
                        Text(
                            stringResource(R.string.last_session_drops, summary.aaDecoderMisses, summary.mirrorFramesDropped),
                            color = Dash.Muted, style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            item(key = "filters") {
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
            }
            item(key = "actions") {
                Row(Modifier.fillMaxWidth().padding(vertical = Dash.Space.sm)) {
                    val cell = Modifier.weight(1f)
                    DashLink(stringResource(R.string.logs_refresh), cell) { reload++ }
                    DashLink(stringResource(R.string.logs_share), cell) {
                        scope.launch {
                            runCatching { withContext(Dispatchers.IO) { logger.shareAllLogsIntent() } }
                                .onSuccess { context.startActivity(Intent.createChooser(it, null)) }
                                .onFailure { Toast.makeText(context, it.toString(), Toast.LENGTH_LONG).show() }
                        }
                    }
                    DashLink(stringResource(R.string.logs_save), cell) {
                        scope.launch {
                            val name = withContext(Dispatchers.IO) { logger.saveToDownloads(logger.latestLogFile()) }
                            val msg = if (name != null) context.getString(R.string.logs_saved, name) else context.getString(R.string.logs_save_failed)
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    }
                    DashLink(stringResource(R.string.logs_clear), cell) {
                        scope.launch {
                            withContext(Dispatchers.IO) { DiagnosticLogger.clearAll(context) }
                            reload++
                        }
                    }
                }
            }
            when {
                shown == null -> item(key = "loading") { LogNote(stringResource(R.string.logs_loading)) }
                shown.isEmpty() -> item(key = "empty") { LogNote(stringResource(R.string.logs_empty)) }
                // Index keys: the same line can appear twice, and the list is reloaded as a whole.
                else -> itemsIndexed(shown, key = { i, _ -> "line$i" }) { _, line ->
                    SelectionContainer {
                        Text(
                            // Drop the date: the viewer is for today's drive, the shared file keeps it.
                            line.substringAfter('T'),
                            color = Dash.Text,
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth().background(Dash.Tile).padding(horizontal = Dash.Space.sm, vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LogNote(text: String) {
    Text(text, color = Dash.Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(Dash.Space.sm))
}
