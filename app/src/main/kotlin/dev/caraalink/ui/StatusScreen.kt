package dev.caraalink.ui

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import kotlinx.coroutines.launch
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBox
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.caraalink.R
import dev.caraalink.car.ServiceBook
import dev.caraalink.car.TripLog
import dev.caraalink.service.UpkeepReminderReceiver
import dev.caraalink.settings.AppSettings
import dev.caraalink.ui.theme.Dash
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * The Status tab: every part and paper of the car at a glance (a ring of how many are late, soon, fine
 * or not set), what needs doing now with a one-tap "done", and a tile for each that opens its sheet to
 * record it or set how often. Free for everyone, like the trip book.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatusScreen() {
    val context = LocalContext.current
    // Bumped after a change, so every figure on the page is read again.
    var version by remember { mutableIntStateOf(0) }
    val now = remember(version) { System.currentTimeMillis() }
    val statuses = remember(version) { ServiceBook.Kind.entries.associateWith { ServiceBook.status(context, it, now) } }
    val odoKm = remember(version) { TripLog.odometerMeters(context) / 1000.0 }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val changed: () -> Unit = { version++; UpkeepChanges.version++ }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val saved = stringResource(R.string.service_saved)
    val undo = stringResource(R.string.status_undo)
    // A quick "done" from the list, which a stray tap must be able to take back.
    val quickDone: (ServiceBook.Kind) -> Unit = { kind ->
        val before = ServiceBook.snapshot(context, kind)
        ServiceBook.markDone(context, kind, System.currentTimeMillis())
        changed()
        scope.launch {
            if (snackbar.showSnackbar(saved, actionLabel = undo, duration = SnackbarDuration.Short) == SnackbarResult.ActionPerformed) {
                ServiceBook.restore(context, kind, before)
                changed()
            }
        }
    }

    Surface(Modifier.fillMaxSize().dashGlow(Dash.GlowIdle), color = Color.Transparent, contentColor = Dash.Text) {
        Box(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxSize().systemBarsPadding()
                    .wrapContentWidth(Alignment.CenterHorizontally).widthIn(max = 640.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                Header(odoKm)
                Summary(statuses.values.toList())
                val due = statuses.values.filter { it.due }.sortedWith(ServiceBook.URGENCY)
                if (due.isNotEmpty()) {
                    SectionTitle(R.string.status_group_due)
                    due.forEach { s ->
                        DueCard(s, onDone = { quickDone(s.kind) }, onOpen = { open = s.kind.key })
                        Spacer(Modifier.height(10.dp))
                    }
                }
                SectionTitle(R.string.status_group_parts)
                TileGrid(ServiceBook.PARTS.map { statuses.getValue(it) }) { open = it.key }
                SectionTitle(R.string.status_group_papers)
                TileGrid(ServiceBook.PAPERS.map { statuses.getValue(it) }) { open = it.key }
                Text(
                    stringResource(R.string.status_footer),
                    color = Dash.Muted,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = Dash.Space.lg, start = 8.dp, end = 8.dp),
                )
                // Moved here from Home: a tester far away sends the logs over any chat app.
                Box(Modifier.fillMaxWidth().padding(top = Dash.Space.xs), contentAlignment = Alignment.Center) { SendLogsLink() }
                Spacer(Modifier.height(Dash.Space.lg))
            }
            SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(16.dp)) { data ->
                Snackbar(data, containerColor = Dash.Tile, contentColor = Dash.Text, actionColor = Dash.Accent)
            }
        }
    }
    val openKind = ServiceBook.Kind.entries.firstOrNull { it.key == open }
    if (openKind != null) {
        // Keyed on the version: a change builds the sheet's figures afresh.
        key(version) {
            UpkeepSheet(statuses.getValue(openKind), onChanged = changed, onClose = { open = null })
        }
    }
}

/** "Status mobil" and the car on the left; the odometer AA Bridge has counted on the right. */
@Composable
private fun Header(odoKm: Double) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().padding(top = Dash.Space.md, bottom = Dash.Space.md, start = 8.dp, end = 8.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.status_title), color = Dash.Text, style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold))
            Text(AppSettings.carName(context), color = Dash.Muted, style = MaterialTheme.typography.bodyMedium)
        }
        Column(horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(String.format(appLocale(context), "%,.0f", odoKm), color = Dash.Text, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold))
                Text(" km", color = Dash.Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(bottom = 2.dp))
            }
            Text(stringResource(R.string.status_odo_short), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
        }
    }
}

private val Late = Dash.Danger
private val Soon = Dash.Amber
private val Unset = Color(0xFF52525B)

/** The ring of late, soon, fine and not set, the count that needs attention in the middle, and a legend. */
@Composable
private fun Summary(statuses: List<ServiceBook.Status>) {
    val c = ServiceBook.counts(statuses)
    val ok = Dash.Accent
    Card {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(120.dp), contentAlignment = Alignment.Center) {
                val parts = listOf(c.late to Late, c.soon to Soon, c.ok to ok, c.unset to Unset).filter { it.first > 0 }
                val total = parts.sumOf { it.first }.coerceAtLeast(1)
                Canvas(Modifier.fillMaxSize().padding(6.dp)) {
                    val stroke = 10.dp.toPx()
                    val gap = if (parts.size > 1) 10f else 0f
                    var start = -90f
                    parts.forEach { (n, color) ->
                        val sweep = 360f * n / total
                        drawArc(
                            color, start + gap / 2, (sweep - gap).coerceAtLeast(1f), useCenter = false,
                            topLeft = androidx.compose.ui.geometry.Offset(stroke / 2, stroke / 2),
                            size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(stroke, cap = StrokeCap.Round),
                        )
                        start += sweep
                    }
                }
                // Inside the ring's stroke, so a two-word label never touches it.
                Column(Modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (c.attention > 0) {
                        Text(c.attention.toString(), color = if (c.late > 0) Late else Soon, style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold))
                        Text(stringResource(R.string.status_needs_attention), color = Dash.Muted, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
                    } else {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = if (c.unset == statuses.size) Dash.Muted else ok, modifier = Modifier.size(28.dp))
                        Text(
                            stringResource(if (c.unset == statuses.size) R.string.status_empty_short else R.string.status_all_good),
                            color = Dash.Muted, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center,
                        )
                    }
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LegendRow(Late, R.string.status_legend_late, c.late)
                LegendRow(Soon, R.string.status_legend_soon, c.soon)
                LegendRow(ok, R.string.status_legend_ok, c.ok)
                LegendRow(Unset, R.string.status_legend_unset, c.unset)
            }
        }
    }
}

@Composable
private fun LegendRow(color: Color, label: Int, count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(9.dp).background(color, CircleShape))
        Spacer(Modifier.width(10.dp))
        Text(stringResource(label), color = Dash.Text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(count.toString(), color = Dash.Text, style = MaterialTheme.typography.titleSmall)
    }
}

/** The colour of where [s] stands: late, soon, fine, or not set yet. */
private fun toneOf(s: ServiceBook.Status, ok: Color): Color = when {
    s.late -> Late
    s.due -> Soon
    s.set -> ok
    else -> Dash.Muted
}

/** One thing to do now, tinted by how late it is, with its "done" on a pill; the rest of the card opens its sheet. */
@Composable
private fun DueCard(s: ServiceBook.Status, onDone: () -> Unit, onOpen: () -> Unit) {
    val tone = toneOf(s, Dash.Accent)
    val shape = RoundedCornerShape(20.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(tone.copy(alpha = 0.08f)).border(1.dp, tone.copy(alpha = 0.5f), shape)
            .clickable(onClick = onOpen).padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        KindBadge(s.kind, tone)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(stringResource(ServiceBook.nameRes(s.kind)), color = Dash.Text, style = MaterialTheme.typography.titleSmall, maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(statusLine(s), color = tone, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.clip(RoundedCornerShape(50)).background(tone).clickable(role = Role.Button, onClick = onDone)
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Text(stringResource(quickDoneLabel(s.kind)), color = Dash.OnAmber, style = MaterialTheme.typography.labelLarge)
        }
    }
}

private fun quickDoneLabel(kind: ServiceBook.Kind): Int = when (kind) {
    ServiceBook.Kind.STNK -> R.string.service_stnk_paid
    ServiceBook.Kind.PLATE, ServiceBook.Kind.INSURANCE, ServiceBook.Kind.SIM -> R.string.status_pill_renewed
    ServiceBook.Kind.SERVICE -> R.string.status_pill_serviced
    else -> R.string.status_pill_changed
}

/** The kind's icon on a small square in its status colour. */
@Composable
private fun KindBadge(kind: ServiceBook.Kind, tone: Color, size: androidx.compose.ui.unit.Dp = 40.dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(12.dp)).background(tone.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
        Icon(kindIcon(kind), contentDescription = null, tint = tone, modifier = Modifier.size(size * 0.5f))
    }
}

/** Two tiles to a row. */
@Composable
private fun TileGrid(statuses: List<ServiceBook.Status>, onOpen: (ServiceBook.Kind) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        statuses.chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { s -> UpkeepTile(s, Modifier.weight(1f).fillMaxHeight()) { onOpen(s.kind) } }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** One part or paper: its icon, name, where it stands and a bar of what is left; a tap opens its sheet. */
@Composable
private fun UpkeepTile(s: ServiceBook.Status, modifier: Modifier, onOpen: () -> Unit) {
    val context = LocalContext.current
    val tone = toneOf(s, Dash.Accent)
    val shape = RoundedCornerShape(20.dp)
    val kind = s.kind
    val fraction = ServiceBook.leftFraction(s, if (kind.dated) 0 else ServiceBook.everyKm(context, kind), if (kind.dated) kind.defaultMonths else ServiceBook.everyMonths(context, kind))
    Column(
        modifier.clip(shape).background(Dash.Tile).border(1.dp, if (s.due) tone.copy(alpha = 0.6f) else Dash.TileBorder, shape)
            .clickable(onClick = onOpen).padding(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            KindBadge(kind, if (s.set) tone else Dash.Muted, 36.dp)
            Spacer(Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = null, tint = Dash.Muted)
        }
        Spacer(Modifier.height(12.dp))
        Text(stringResource(ServiceBook.nameRes(kind)), color = Dash.Text, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(tileLine(s), color = if (s.due) tone else Dash.Muted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.weight(1f).heightIn(min = 10.dp))
        LinearProgressIndicator(
            progress = { fraction ?: 0f },
            modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
            color = tone,
            trackColor = Dash.Track,
            strokeCap = StrokeCap.Round,
        )
    }
}

/** A paper far from due shows the date on it; everything else, what is left ([statusLine]). */
@Composable
private fun tileLine(s: ServiceBook.Status): String {
    val context = LocalContext.current
    if (!s.set) return stringResource(R.string.status_tile_unset)
    if (s.kind.dated && !s.due) {
        ServiceBook.dueMs(context, s.kind)?.let { due ->
            return stringResource(if (s.kind == ServiceBook.Kind.STNK) R.string.service_stnk_date else R.string.status_valid_until_short, shortDate(context, due))
        }
    }
    return statusLine(s)
}

@Composable
private fun SectionTitle(text: Int) {
    Text(
        stringResource(text).uppercase(),
        color = Dash.Muted,
        style = MaterialTheme.typography.labelMedium.copy(letterSpacing = androidx.compose.ui.unit.TextUnit(1.2f, androidx.compose.ui.unit.TextUnitType.Sp)),
        modifier = Modifier.padding(start = 6.dp, top = Dash.Space.lg, bottom = Dash.Space.sm),
    )
}

@Composable
private fun Card(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(24.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Dash.Tile).border(1.dp, Dash.TileBorder, shape), content = content)
}

/**
 * The sheet a tile opens: where the part or paper stands (last and next, with a bar), how often for a
 * part, and recording it done today or on a day picked.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpkeepSheet(s: ServiceBook.Status, onChanged: () -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    val kind = s.kind
    val tone = toneOf(s, Dash.Accent)
    ModalBottomSheet(
        onDismissRequest = onClose,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Color(0xFF111614),
        contentColor = Dash.Text,
        dragHandle = { BottomSheetDefaults.DragHandle(color = Dash.ControlBorder) },
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 28.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                KindBadge(kind, if (s.set) tone else Dash.Muted, 48.dp)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(stringResource(ServiceBook.nameRes(kind)), color = Dash.Text, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold))
                    Text(statusLine(s), color = if (s.set) tone else Dash.Muted, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold))
                }
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(Dash.Glass).clickable(role = Role.Button, onClick = onClose),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.fest_close), tint = Dash.Muted) }
            }
            Spacer(Modifier.height(16.dp))
            if (kind.dated) PaperSheetBody(s, tone, onChanged) else PartSheetBody(s, tone, onChanged)
        }
    }
}

/** Last and next for a part, with the bar; then how often and the buttons. */
@Composable
private fun ColumnScope.PartSheetBody(s: ServiceBook.Status, tone: Color, onChanged: () -> Unit) {
    val context = LocalContext.current
    val kind = s.kind
    var everyKm by remember { mutableIntStateOf(ServiceBook.everyKm(context, kind)) }
    var everyMonths by remember { mutableIntStateOf(ServiceBook.everyMonths(context, kind)) }
    val last = ServiceBook.lastDoneMs(context, kind)
    val lastOdo = ServiceBook.lastDoneOdoM(context, kind)
    if (last != null && lastOdo != null) {
        val next = ServiceBook.next(last, lastOdo, everyKm, everyMonths)
        InfoBox(
            fraction = ServiceBook.leftFraction(s, everyKm, everyMonths),
            tone = tone,
            left = Triple(stringResource(R.string.status_last), shortDate(context, last), kmText(context, lastOdo)),
            right = Triple(stringResource(R.string.status_next), next.atMs?.let { shortDate(context, it) } ?: "–", next.atOdoM?.let { kmText(context, it) }),
        )
        Spacer(Modifier.height(18.dp))
    }
    val kmChoices = KM_CHOICES[kind]
    if (kmChoices != null) {
        // 0 is "Tidak": only months count.
        val options = kmChoices + 0
        SheetLabel(R.string.service_every_km)
        PillChoices(
            options.map { if (it == 0) stringResource(R.string.service_km_off) else String.format(appLocale(context), "%,d", it) },
            options.indexOf(everyKm),
        ) { i ->
            everyKm = options[i]
            ServiceBook.setEvery(context, kind, everyKm, everyMonths)
            onChanged()
        }
        Spacer(Modifier.height(16.dp))
    }
    val monthChoices = MONTH_CHOICES.getValue(kind)
    SheetLabel(R.string.service_every_months)
    PillChoices(monthChoices.map { stringResource(R.string.service_months, it) }, monthChoices.indexOf(everyMonths)) { i ->
        everyMonths = monthChoices[i]
        ServiceBook.setEvery(context, kind, everyKm, everyMonths)
        onChanged()
    }
    if (kmChoices != null && everyKm > 0) {
        Spacer(Modifier.height(10.dp))
        Text(stringResource(R.string.status_first_wins), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
    }
    Spacer(Modifier.height(20.dp))
    GradientButton(
        stringResource(if (kind == ServiceBook.Kind.SERVICE) R.string.service_service_done else R.string.service_done_today),
        Tone.Live, Dash.OnAccent,
    ) {
        ServiceBook.markDone(context, kind, System.currentTimeMillis())
        Toast.makeText(context, R.string.service_saved, Toast.LENGTH_SHORT).show()
        onChanged()
    }
    Spacer(Modifier.height(10.dp))
    // Done before AA Bridge was installed: the day is known, the kilometres since are not, so they count from now.
    var picking by remember { mutableStateOf(false) }
    OutlineButton(stringResource(R.string.service_done_on)) { picking = true }
    if (picking) {
        UpkeepDatePicker(last ?: System.currentTimeMillis(), pastOnly = true, onDismiss = { picking = false }) { picked ->
            picking = false
            ServiceBook.markDone(context, kind, System.currentTimeMillis(), atMs = picked)
            onChanged()
        }
    }
}

/** The date on a paper and the days to it; then "paid" or "renewed", and picking the date. */
@Composable
private fun ColumnScope.PaperSheetBody(s: ServiceBook.Status, tone: Color, onChanged: () -> Unit) {
    val context = LocalContext.current
    val kind = s.kind
    val due = ServiceBook.dueMs(context, kind)
    if (due != null) {
        InfoBox(
            fraction = ServiceBook.leftFraction(s, 0, kind.defaultMonths),
            tone = tone,
            left = Triple(stringResource(if (kind == ServiceBook.Kind.STNK) R.string.status_due_on else R.string.status_valid_until), shortDate(context, due), null),
            right = Triple(stringResource(R.string.status_left), statusLine(s), null),
        )
        Spacer(Modifier.height(20.dp))
        GradientButton(stringResource(if (kind == ServiceBook.Kind.STNK) R.string.service_stnk_paid else R.string.service_renewed), Tone.Live, Dash.OnAccent) {
            ServiceBook.markDone(context, kind, System.currentTimeMillis())
            Toast.makeText(context, R.string.service_saved, Toast.LENGTH_SHORT).show()
            onChanged()
        }
        Spacer(Modifier.height(10.dp))
    } else {
        Text(stringResource(R.string.service_dated_unset), color = Dash.Muted, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(16.dp))
    }
    var picking by remember { mutableStateOf(false) }
    OutlineButton(stringResource(if (kind == ServiceBook.Kind.STNK) R.string.service_stnk_set else R.string.service_set_date)) { picking = true }
    if (picking) {
        UpkeepDatePicker(due ?: System.currentTimeMillis(), pastOnly = false, onDismiss = { picking = false }) { picked ->
            picking = false
            ServiceBook.setDue(context, kind, picked)
            onChanged()
        }
    }
}

/** The bar of what is left, then two columns: a small capital label, a date, and a figure under it. */
@Composable
private fun InfoBox(fraction: Float?, tone: Color, left: Triple<String, String, String?>, right: Triple<String, String, String?>) {
    val shape = RoundedCornerShape(20.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(Dash.Tile).border(1.dp, Dash.TileBorder, shape).padding(16.dp)) {
        LinearProgressIndicator(
            progress = { fraction ?: 0f },
            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
            color = tone,
            trackColor = Dash.Track,
            strokeCap = StrokeCap.Round,
        )
        Spacer(Modifier.height(14.dp))
        Row {
            InfoColumn(left, Alignment.Start, Modifier.weight(1f))
            InfoColumn(right, Alignment.End, Modifier.weight(1f))
        }
    }
}

@Composable
private fun InfoColumn(v: Triple<String, String, String?>, align: Alignment.Horizontal, modifier: Modifier) {
    Column(modifier, horizontalAlignment = align) {
        Text(v.first.uppercase(), color = Dash.Muted, style = MaterialTheme.typography.labelSmall.copy(letterSpacing = androidx.compose.ui.unit.TextUnit(1f, androidx.compose.ui.unit.TextUnitType.Sp)))
        Spacer(Modifier.height(2.dp))
        Text(v.second, color = Dash.Text, style = MaterialTheme.typography.titleSmall)
        v.third?.let { Text(it, color = Dash.Muted, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun SheetLabel(text: Int) {
    Text(stringResource(text), color = Dash.Text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(bottom = 8.dp))
}

/** Equal pills in a row, the chosen one outlined in the accent. */
@Composable
private fun PillChoices(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label ->
            val on = i == selected
            val shape = RoundedCornerShape(14.dp)
            Box(
                Modifier.weight(1f).heightIn(min = 44.dp).clip(shape)
                    .background(if (on) Dash.Accent.copy(alpha = 0.14f) else Dash.Tile)
                    .border(if (on) 1.5.dp else 1.dp, if (on) Dash.Accent else Dash.TileBorder, shape)
                    .clickable(role = Role.RadioButton) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, color = if (on) Dash.Text else Dash.Text.copy(alpha = 0.75f), style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}

@Composable
private fun OutlineButton(text: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(shape).border(1.dp, Dash.TileBorder, shape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Dash.Text, style = MaterialTheme.typography.labelLarge) }
}

/** "19.620 km" in the phone's grouping. */
private fun kmText(context: android.content.Context, odoM: Long): String = String.format(appLocale(context), "%,d km", odoM / 1000)

/** "14 Mar 2029" in the app's own language. */
private fun shortDate(context: android.content.Context, ms: Long): String =
    DateFormat.getDateInstance(DateFormat.MEDIUM, appLocale(context)).format(Date(ms))

/**
 * The app's own language for dates and numbers ("5.000 km" in Indonesian), which may differ from the
 * phone's. The legacy "in" tag gets English month names and grouping; "id-ID" gets Indonesian.
 */
private fun appLocale(context: android.content.Context): Locale {
    val chosen = dev.caraalink.LocaleWrap.localeFor(AppSettings.appLang(context)) ?: Locale.getDefault()
    return if (chosen.language == "in" || chosen.language == "id") Locale.forLanguageTag("id-ID") else chosen
}

private val KM_CHOICES = mapOf(
    ServiceBook.Kind.OIL to listOf(2_500, 5_000, 7_500, 10_000),
    ServiceBook.Kind.SERVICE to listOf(5_000, 10_000, 20_000),
    ServiceBook.Kind.TIRES to listOf(30_000, 40_000, 50_000),
)

private val MONTH_CHOICES = mapOf(
    ServiceBook.Kind.OIL to listOf(3, 6, 12),
    ServiceBook.Kind.SERVICE to listOf(6, 12),
    ServiceBook.Kind.TIRES to listOf(24, 36, 48),
    ServiceBook.Kind.BATTERY to listOf(12, 24, 36),
)

/** Bumped when any part or paper changes, so the Status tab's dot in the bottom bar is read again. */
object UpkeepChanges {
    var version by mutableIntStateOf(0)
}

/**
 * The date picker, dark like the rest of the app. The platform dialog took the app's light text
 * colours onto its white page in the phone's light mode, so the month, the years and most days
 * could not be read. [pastOnly] for the day a part was last done; a paper's date may be either side.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun UpkeepDatePicker(initialMs: Long, pastOnly: Boolean, onDismiss: () -> Unit, onPicked: (Long) -> Unit) {
    val thisYear = remember { Calendar.getInstance().get(Calendar.YEAR) }
    // The picker counts in UTC midnights; the app keeps local dates at 09:00.
    val todayUtc = remember { localToUtcMidnight(System.currentTimeMillis()) }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = localToUtcMidnight(initialMs),
        yearRange = 2000..(thisYear + 10),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = !pastOnly || utcTimeMillis <= todayUtc
            override fun isSelectableYear(year: Int) = !pastOnly || year <= thisYear
        },
    )
    val colors = DatePickerDefaults.colors(
        containerColor = Dash.Tile,
        titleContentColor = Dash.Muted,
        headlineContentColor = Dash.Text,
        weekdayContentColor = Dash.Muted,
        subheadContentColor = Dash.Muted,
        navigationContentColor = Dash.Text,
        yearContentColor = Dash.Text,
        disabledYearContentColor = Dash.LampOff,
        currentYearContentColor = Dash.Accent,
        selectedYearContentColor = Dash.OnAccent,
        selectedYearContainerColor = Dash.Accent,
        dayContentColor = Dash.Text,
        disabledDayContentColor = Dash.LampOff,
        selectedDayContentColor = Dash.OnAccent,
        selectedDayContainerColor = Dash.Accent,
        todayContentColor = Dash.Accent,
        todayDateBorderColor = Dash.Accent,
        dividerColor = Dash.TileBorder,
        dateTextFieldColors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Dash.Accent,
            unfocusedBorderColor = Dash.ControlBorder,
            focusedTextColor = Dash.Text,
            unfocusedTextColor = Dash.Text,
            focusedLabelColor = Dash.Accent,
            unfocusedLabelColor = Dash.Muted,
            cursorColor = Dash.Accent,
        ),
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { state.selectedDateMillis?.let { onPicked(utcMidnightToLocal(it)) } ?: onDismiss() }) {
                Text(stringResource(android.R.string.ok), color = Dash.Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel), color = Dash.Muted) }
        },
        colors = colors,
    ) {
        DatePicker(state = state, colors = colors, showModeToggle = true)
    }
}

/** The local day of [ms] as the picker's UTC midnight. */
private fun localToUtcMidnight(ms: Long): Long {
    val local = Calendar.getInstance().apply { timeInMillis = ms }
    return Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
        clear()
        set(local.get(Calendar.YEAR), local.get(Calendar.MONTH), local.get(Calendar.DAY_OF_MONTH))
    }.timeInMillis
}

/** The picker's UTC midnight as that day at 09:00 local, how the app stores dates. */
private fun utcMidnightToLocal(utcMs: Long): Long {
    val utc = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = utcMs }
    return Calendar.getInstance().apply {
        set(utc.get(Calendar.YEAR), utc.get(Calendar.MONTH), utc.get(Calendar.DAY_OF_MONTH), 9, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

/** "10 Desember 2025" in the app's own language, which may differ from the phone's. */
private fun longDate(context: android.content.Context, ms: Long): String {
    val chosen = dev.caraalink.LocaleWrap.localeFor(AppSettings.appLang(context)) ?: Locale.getDefault()
    // The legacy "in" tag gets English month names from the date formatter; "id-ID" gets Indonesian.
    val locale = if (chosen.language == "in" || chosen.language == "id") Locale.forLanguageTag("id-ID") else chosen
    return DateFormat.getDateInstance(DateFormat.LONG, locale).format(Date(ms))
}

@Composable
private fun kindIcon(kind: ServiceBook.Kind): Painter = when (kind) {
    ServiceBook.Kind.OIL -> rememberVectorPainter(Icons.Rounded.Build)
    ServiceBook.Kind.SERVICE -> rememberVectorPainter(Icons.Rounded.Settings)
    ServiceBook.Kind.TIRES -> rememberVectorPainter(Icons.Rounded.Refresh)
    ServiceBook.Kind.BATTERY -> painterResource(R.drawable.ic_power)
    ServiceBook.Kind.STNK -> rememberVectorPainter(Icons.Rounded.DateRange)
    ServiceBook.Kind.PLATE -> painterResource(R.drawable.ic_car)
    ServiceBook.Kind.INSURANCE -> rememberVectorPainter(Icons.Rounded.CheckCircle)
    ServiceBook.Kind.SIM -> rememberVectorPainter(Icons.Rounded.AccountBox)
}

/** "Not set yet", "1,200 km or 45 days to go", "Today", "3 days late" and the like. */
@Composable
private fun statusLine(status: ServiceBook.Status): String {
    if (!status.set) {
        return stringResource(if (status.kind.dated) R.string.service_dated_unset else R.string.service_part_unset)
    }
    val km = status.kmLeft
    val days = status.daysLeft
    return when {
        days != null && days < 0 -> stringResource(R.string.service_late_days, -days)
        status.kind.dated && days == 0 -> stringResource(R.string.service_today)
        status.kind.dated && days != null -> pluralStringResource(R.plurals.service_days_left, days, days)
        (km != null && km <= 0) || (days != null && days <= 0) -> stringResource(R.string.service_now)
        km != null && days != null -> stringResource(R.string.service_left_both, String.format(appLocale(LocalContext.current), "%,d", km), days)
        km != null -> stringResource(R.string.service_left_km, String.format(appLocale(LocalContext.current), "%,d", km))
        else -> pluralStringResource(R.plurals.service_days_left, days ?: 0, days ?: 0)
    }
}
