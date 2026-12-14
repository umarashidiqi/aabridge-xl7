package dev.caraalink.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import dev.caraalink.R
import dev.caraalink.car.Trip
import dev.caraalink.car.TripBook
import dev.caraalink.car.TripLog
import dev.caraalink.donation.Donation
import dev.caraalink.ui.theme.Dash
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** How many drives the page lists; the CSV holds them all. */
private const val SHOWN_TRIPS = 30

/**
 * The trip book: kilometres AA Bridge has counted, this month's fuel, the oil, service and STNK
 * cards, and the latest drives. Counting is free for everyone; the CSV export thanks a donor.
 */
@Composable
fun TripBookScreen(onBack: () -> Unit, onDonate: () -> Unit, onStatus: () -> Unit) {
    val context = LocalContext.current
    // Bumped after a card changes, so every figure on the page is read again.
    var version by remember { mutableIntStateOf(0) }
    val now = remember(version) { System.currentTimeMillis() }
    val trips = remember(version) { TripLog.trips(context) }
    val odoKm = remember(version) { TripLog.odometerMeters(context) / 1000.0 }
    val monthKm = remember(version) { TripBook.metersThisMonth(trips, now) / 1000.0 }

    SubScreen(stringResource(R.string.tripbook_title), onBack) {
        BookCard {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Figure(km(odoKm), stringResource(R.string.tripbook_total))
                Figure(km(monthKm), stringResource(R.string.tripbook_month))
                Figure(trips.size.toString(), stringResource(R.string.tripbook_trips))
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.tripbook_counted_hint), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
        }
        FuelCard(monthKm)
        // Oil, service and the papers moved to the Status tab.
        DashLink(stringResource(R.string.status_open_tripbook), Modifier.fillMaxWidth(), onStatus)
        BookCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.tripbook_recent), color = Dash.Text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (trips.isNotEmpty()) {
                    val unlocked = Donation.isUnlocked(context) || !Donation.enabled
                    DashLink(stringResource(if (unlocked) R.string.tripbook_export else R.string.tripbook_export_locked)) {
                        if (unlocked) exportCsv(context, trips)
                        else {
                            Toast.makeText(context, R.string.accent_locked, Toast.LENGTH_LONG).show()
                            onDonate()
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (trips.isEmpty()) {
                Text(stringResource(R.string.tripbook_empty), color = Dash.Muted, style = MaterialTheme.typography.bodyMedium)
            }
            trips.take(SHOWN_TRIPS).forEach { TripRow(it) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun BookCard(content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(shape)
            .background(Dash.Tile)
            .border(1.dp, Dash.TileBorder, shape)
            .padding(16.dp),
        content = content,
    )
}

@Composable
private fun Figure(value: String, label: String) {
    Column {
        Text(value, color = Dash.Accent, style = MaterialTheme.typography.titleLarge)
        Text(label, color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
    }
}

private fun km(value: Double): String = String.format(Locale.getDefault(), "%,.1f km", value)

private fun rupiah(value: Long): String = "Rp " + NumberFormat.getIntegerInstance(Locale("in", "ID")).format(value)

/** This month's fuel, worked out from the km and two numbers the driver types once. */
@Composable
private fun FuelCard(monthKm: Double) {
    val context = LocalContext.current
    val prefs = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    var kmPerLiter by remember { mutableStateOf(prefs.getInt("fuel_km_per_liter", 0).takeIf { it > 0 }?.toString().orEmpty()) }
    var price by remember { mutableStateOf(prefs.getInt("fuel_price", 10_000).toString()) }
    BookCard {
        Text(stringResource(R.string.fuel_title), color = Dash.Text, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(R.string.fuel_hint), color = Dash.Muted, style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(8.dp))
        Row {
            NumberField(kmPerLiter, R.string.fuel_km_per_liter, Modifier.weight(1f)) {
                kmPerLiter = it
                prefs.edit().putInt("fuel_km_per_liter", it.toIntOrNull() ?: 0).apply()
            }
            Spacer(Modifier.width(8.dp))
            NumberField(price, R.string.fuel_price, Modifier.weight(1f)) {
                price = it
                prefs.edit().putInt("fuel_price", it.toIntOrNull() ?: 0).apply()
            }
        }
        val kml = kmPerLiter.toIntOrNull() ?: 0
        val rp = price.toIntOrNull() ?: 0
        if (kml > 0 && rp > 0) {
            val liters = monthKm / kml
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.fuel_month, String.format(Locale.getDefault(), "%.1f", liters), rupiah((liters * rp).toLong())),
                color = Dash.Text,
                style = MaterialTheme.typography.bodyLarge,
            )
        }
    }
}

@Composable
private fun NumberField(value: String, label: Int, modifier: Modifier, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter(Char::isDigit).take(7)) },
        label = { Text(stringResource(label)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Dash.Accent,
            unfocusedBorderColor = Dash.Accent.copy(alpha = 0.35f),
            focusedTextColor = Dash.Text,
            unfocusedTextColor = Dash.Text,
            focusedLabelColor = Dash.Accent,
            unfocusedLabelColor = Dash.Muted,
            cursorColor = Dash.Accent,
        ),
        modifier = modifier,
    )
}

@Composable
private fun TripRow(trip: Trip) {
    val context = LocalContext.current
    val day = remember(trip) { SimpleDateFormat("EEE d MMM, HH:mm", Locale.getDefault()).format(Date(trip.startMs)) }
    val minutes = ((trip.endMs - trip.startMs) / 60_000).coerceAtLeast(0)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = trip.endLat != null && trip.endLng != null) {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://maps.google.com/?q=${trip.endLat},${trip.endLng}")))
                }
            }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(day, color = Dash.Text, style = MaterialTheme.typography.bodyLarge)
            Text(pluralStringResource(R.plurals.tripbook_minutes, minutes.toInt(), minutes.toInt()), color = Dash.Muted, style = MaterialTheme.typography.bodySmall)
        }
        Text(km(trip.meters / 1000.0), color = Dash.Accent, style = MaterialTheme.typography.titleSmall)
    }
}

/** Shares every drive as CSV text, for a spreadsheet or a chat. */
private fun exportCsv(context: android.content.Context, trips: List<Trip>) {
    val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US)
    val csv = TripBook.csv(trips) { fmt.format(Date(it)) }
    val send = Intent(Intent.ACTION_SEND)
        .setType("text/csv")
        .putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.tripbook_export_subject))
        .putExtra(Intent.EXTRA_TEXT, csv)
    context.startActivity(Intent.createChooser(send, context.getString(R.string.tripbook_export)))
}
