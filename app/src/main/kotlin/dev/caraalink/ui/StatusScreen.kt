package dev.caraalink.ui

import android.widget.Toast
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
 * The Status tab: every part and paper of the car at a glance, how far each is from due, and
 * a tap on a row to record it done or set its date. Free for everyone, like the trip book.
 */
@Composable
fun StatusScreen() {
    val context = LocalContext.current
    // Bumped after a row changes, so every figure on the page is read again.
    var version by remember { mutableIntStateOf(0) }
    val now = remember(version) { System.currentTimeMillis() }
    val statuses = remember(version) { ServiceBook.Kind.entries.associateWith { ServiceBook.status(context, it, now) } }
    val odoKm = remember(version) { TripLog.odometerMeters(context) / 1000.0 }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    val changed: () -> Unit = { version++; UpkeepChanges.version++ }

    Surface(Modifier.fillMaxSize().dashGlow(Dash.GlowIdle), color = Color.Transparent, contentColor = Dash.Text) {
        Column(
            Modifier.fillMaxSize().systemBarsPadding()
                .wrapContentWidth(androidx.compose.ui.Alignment.CenterHorizontally).widthIn(max = 640.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            Column(Modifier.padding(start = 28.dp, end = 28.dp, top = Dash.Space.md, bottom = Dash.Space.xs)) {
                Text(
                    stringResource(R.string.status_title),
                    color = Dash.Text,
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.ExtraBold),
                )
                Text(
                    AppSettings.carName(context) + "  •  " + stringResource(R.string.status_odo, String.format(Locale.getDefault(), "%,.0f", odoKm)),
                    color = Dash.Muted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            Summary(statuses.values.toList())
            GroupLabel(R.string.status_group_parts)
            Group {
                ServiceBook.PARTS.forEachIndexed { i, kind ->
                    if (i > 0) HorizontalDivider(color = Dash.Hairline)
                    UpkeepRow(statuses.getValue(kind), open == kind.key, { open = if (open == kind.key) null else kind.key }, changed)
                }
            }
            GroupLabel(R.string.status_group_papers)
            Group {
                ServiceBook.PAPERS.forEachIndexed { i, kind ->
                    if (i > 0) HorizontalDivider(color = Dash.Hairline)
                    UpkeepRow(statuses.getValue(kind), open == kind.key, { open = if (open == kind.key) null else kind.key }, changed)
                }
            }
            // Moved here from Home: a tester far away sends the logs over any chat app.
            Box(Modifier.fillMaxWidth().padding(top = Dash.Space.md), contentAlignment = androidx.compose.ui.Alignment.Center) {
                SendLogsLink()
            }
            Spacer(Modifier.height(Dash.Space.lg))
        }
    }
}

/** How many due items the summary lists before "show more". */
private const val SUMMARY_SHOWN = 3

/**
 * "All good", or "7 need attention" with how many are late, then the most urgent few as tidy
 * rows (name left, what is left right) and the rest behind "show more". Before anything is set,
 * how to start.
 */
@Composable
private fun Summary(statuses: List<ServiceBook.Status>) {
    val context = LocalContext.current
    val due = statuses.filter { it.due }.sortedWith(ServiceBook.URGENCY)
    val late = due.count { it.late }
    var all by rememberSaveable { mutableStateOf(false) }
    val (title, color) = when {
        due.isNotEmpty() -> pluralStringResource(R.plurals.status_attention, due.size, due.size) to (if (late > 0) Dash.Danger else Dash.Amber)
        statuses.none { it.set } -> stringResource(R.string.status_empty) to Dash.Muted
        else -> stringResource(R.string.status_all_good) to Dash.Accent
    }
    val subtitle = when {
        due.isNotEmpty() -> listOfNotNull(
            late.takeIf { it > 0 }?.let { stringResource(R.string.status_late_n, it) },
            (due.size - late).takeIf { it > 0 }?.let { stringResource(R.string.status_soon_n, it) },
        ).joinToString("  ·  ")
        statuses.none { it.set } -> stringResource(R.string.status_empty_hint)
        else -> stringResource(R.string.status_all_good_hint)
    }
    Group {
        Row(Modifier.padding(16.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.14f)), contentAlignment = androidx.compose.ui.Alignment.Center) {
                Icon(if (due.isEmpty()) Icons.Rounded.CheckCircle else Icons.Rounded.Warning, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = color, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, color = Dash.Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        if (due.isNotEmpty()) {
            HorizontalDivider(color = Dash.Hairline)
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                (if (all) due else due.take(SUMMARY_SHOWN)).forEach { s ->
                    val tint = if (s.late) Dash.Danger else Dash.Amber
                    Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(tint, androidx.compose.foundation.shape.CircleShape))
                        Spacer(Modifier.width(12.dp))
                        Text(
                            stringResource(ServiceBook.nameRes(s.kind)),
                            color = Dash.Text,
                            style = MaterialTheme.typography.bodyMedium,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(UpkeepReminderReceiver.left(context, s), color = tint, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                    }
                }
                if (due.size > SUMMARY_SHOWN) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).clickable { all = !all },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Text(
                            if (all) stringResource(R.string.status_show_less) else stringResource(R.string.status_show_more, due.size - SUMMARY_SHOWN),
                            color = Dash.Accent,
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Icon(if (all) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = Dash.Accent)
                    }
                }
            }
        }
    }
}

/** One part or paper: what is left, a bar of it, and when open, the buttons to update it. */
@Composable
private fun UpkeepRow(status: ServiceBook.Status, expanded: Boolean, onToggle: () -> Unit, onChanged: () -> Unit) {
    val context = LocalContext.current
    val kind = status.kind
    val color = when {
        status.late -> Dash.Danger
        status.due -> Dash.Amber
        status.set -> Dash.Accent
        else -> Dash.Muted
    }
    val months = if (kind.dated) kind.defaultMonths else ServiceBook.everyMonths(context, kind)
    val fraction = ServiceBook.leftFraction(status, if (kind.dated) 0 else ServiceBook.everyKm(context, kind), months)
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp).clickable(onClick = onToggle).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(color.copy(alpha = 0.12f)), contentAlignment = androidx.compose.ui.Alignment.Center) {
                Icon(kindIcon(kind), contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(ServiceBook.nameRes(kind)), color = Dash.Text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                Text(statusLine(status), color = if (status.due) color else Dash.Muted, style = MaterialTheme.typography.bodyMedium)
                if (fraction != null) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                        color = color,
                        trackColor = Dash.Track,
                        strokeCap = StrokeCap.Round,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = Dash.Muted)
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                // Keyed on the status: a change builds the editor afresh, its dates read again.
                key(status) {
                    if (kind.dated) PaperEditor(kind, onChanged) else PartEditor(kind, onChanged)
                }
            }
        }
    }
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

/** A part: how often (km and months), when it was last done, and "done today". */
@Composable
private fun ColumnScope.PartEditor(kind: ServiceBook.Kind, onChanged: () -> Unit) {
    val context = LocalContext.current
    var everyKm by remember { mutableIntStateOf(ServiceBook.everyKm(context, kind)) }
    var everyMonths by remember { mutableIntStateOf(ServiceBook.everyMonths(context, kind)) }
    val kmChoices = KM_CHOICES[kind]
    if (kmChoices != null) {
        Text(stringResource(R.string.service_every_km), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(6.dp))
        ChoiceRow(
            kmChoices.map { String.format(Locale.getDefault(), "%,d", it) },
            selected = kmChoices.indexOf(everyKm),
            onSelect = { i ->
                everyKm = kmChoices[i]
                ServiceBook.setEvery(context, kind, everyKm, everyMonths)
                onChanged()
            },
        )
        Spacer(Modifier.height(12.dp))
    }
    val monthChoices = MONTH_CHOICES.getValue(kind)
    Text(stringResource(R.string.service_every_months), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
    Spacer(Modifier.height(6.dp))
    ChoiceRow(
        monthChoices.map { stringResource(R.string.service_months, it) },
        selected = monthChoices.indexOf(everyMonths),
        onSelect = { i ->
            everyMonths = monthChoices[i]
            ServiceBook.setEvery(context, kind, everyKm, everyMonths)
            onChanged()
        },
    )
    ServiceBook.lastDoneMs(context, kind)?.let { last ->
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.service_last_done, longDate(context, last)), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
    }
    Spacer(Modifier.height(12.dp))
    val doneLabel = when (kind) {
        ServiceBook.Kind.OIL -> R.string.service_oil_done
        ServiceBook.Kind.SERVICE -> R.string.service_service_done
        else -> R.string.service_done_today
    }
    GlowButton(stringResource(doneLabel), {
        ServiceBook.markDone(context, kind, System.currentTimeMillis())
        Toast.makeText(context, R.string.service_saved, Toast.LENGTH_SHORT).show()
        onChanged()
    }, Modifier.fillMaxWidth())
    // Done before AA Bridge was installed: the day is known, the kilometres since are not,
    // so they count from now.
    var picking by remember { mutableStateOf(false) }
    DashLink(stringResource(R.string.service_done_on), Modifier.align(androidx.compose.ui.Alignment.CenterHorizontally)) { picking = true }
    if (picking) {
        UpkeepDatePicker(ServiceBook.lastDoneMs(context, kind) ?: System.currentTimeMillis(), pastOnly = true, onDismiss = { picking = false }) { picked ->
            picking = false
            ServiceBook.markDone(context, kind, System.currentTimeMillis(), atMs = picked)
            onChanged()
        }
    }
}

/** A paper: the date on it, "paid" or "renewed" (moves it on), and picking the date. */
@Composable
private fun ColumnScope.PaperEditor(kind: ServiceBook.Kind, onChanged: () -> Unit) {
    val context = LocalContext.current
    val due = ServiceBook.dueMs(context, kind)
    if (due != null) {
        Text(
            stringResource(if (kind == ServiceBook.Kind.STNK) R.string.service_stnk_date else R.string.service_valid_until, longDate(context, due)),
            color = Dash.Muted,
            style = MaterialTheme.typography.bodySmall,
        )
        Spacer(Modifier.height(12.dp))
        GlowButton(stringResource(if (kind == ServiceBook.Kind.STNK) R.string.service_stnk_paid else R.string.service_renewed), {
            ServiceBook.markDone(context, kind, System.currentTimeMillis())
            Toast.makeText(context, R.string.service_saved, Toast.LENGTH_SHORT).show()
            onChanged()
        }, Modifier.fillMaxWidth())
    }
    var picking by remember { mutableStateOf(false) }
    DashLink(stringResource(if (kind == ServiceBook.Kind.STNK) R.string.service_stnk_set else R.string.service_set_date), Modifier.align(androidx.compose.ui.Alignment.CenterHorizontally)) {
        picking = true
    }
    if (picking) {
        UpkeepDatePicker(due ?: System.currentTimeMillis(), pastOnly = false, onDismiss = { picking = false }) { picked ->
            picking = false
            ServiceBook.setDue(context, kind, picked)
            onChanged()
        }
    }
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
        km != null && days != null -> stringResource(R.string.service_left_both, String.format(Locale.getDefault(), "%,d", km), days)
        km != null -> stringResource(R.string.service_left_km, String.format(Locale.getDefault(), "%,d", km))
        else -> pluralStringResource(R.plurals.service_days_left, days ?: 0, days ?: 0)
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

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).clip(shape).background(Dash.Tile).border(1.dp, Dash.TileBorder, shape),
        content = content,
    )
}
