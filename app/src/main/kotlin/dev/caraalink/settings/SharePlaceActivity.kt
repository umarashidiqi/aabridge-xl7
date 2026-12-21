package dev.caraalink.settings

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.caraalink.R
import dev.caraalink.car.SharedPlace
import dev.caraalink.ui.theme.AaBridgeTheme
import dev.caraalink.ui.theme.Dash
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Share → AA Bridge from Google Maps: the place becomes the car's Home or Work button. The shared short link
 * is followed to the pin's coordinates, so navigation goes to that exact spot; without them, the name is used.
 */
class SharePlaceActivity : ComponentActivity() {

    override fun attachBaseContext(newBase: android.content.Context) =
        super.attachBaseContext(dev.caraalink.LocaleWrap.wrap(newBase))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        val shared = SharedPlace.parse(text, intent.getStringExtra(Intent.EXTRA_SUBJECT))
        if (shared.name.isBlank() && shared.link == null) {
            Toast.makeText(this, R.string.share_place_nothing, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        setContent { AaBridgeTheme { Sheet(shared) } }
    }

    @Composable
    private fun Sheet(shared: SharedPlace.Shared) {
        // The pin and, for a link alone, the name from where the link ends.
        var coords by remember { mutableStateOf<String?>(shared.link?.let(SharedPlace::coordsOf)) }
        var name by remember { mutableStateOf(shared.name) }
        var resolving by remember { mutableStateOf(coords == null && shared.link != null) }
        LaunchedEffect(Unit) {
            val link = shared.link ?: return@LaunchedEffect
            if (coords != null) return@LaunchedEffect
            val end = withContext(Dispatchers.IO) { SharedPlace.resolve(link) }
            if (end != null) {
                coords = SharedPlace.coordsOf(end)
                if (name.isBlank()) name = SharedPlace.nameOf(end).orEmpty()
            }
            resolving = false
        }
        val shape = RoundedCornerShape(24.dp)
        Box(
            Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { finish() },
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier
                    .padding(24.dp)
                    .widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .clip(shape)
                    .background(Dash.HomeBgTop)
                    .border(1.dp, Dash.CardBorder, shape)
                    // Taps on the card stay on it.
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                    .padding(20.dp),
            ) {
                Text(stringResource(R.string.share_place_title), color = Dash.HomeMuted, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.height(6.dp))
                Text(
                    name.ifBlank { coords.orEmpty() },
                    color = Dash.Text,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(
                        when {
                            resolving -> R.string.share_place_resolving
                            coords != null -> R.string.share_place_exact
                            else -> R.string.share_place_name_only
                        },
                    ),
                    color = if (coords != null) Dash.Emerald else Dash.HomeMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
                Spacer(Modifier.height(18.dp))
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf(true to R.string.share_place_home, false to R.string.share_place_work).forEach { (home, label) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clip(RoundedCornerShape(26.dp))
                                .background(Brush.horizontalGradient(listOf(Dash.Emerald, Dash.EmeraldLight)))
                                .clickable(enabled = !resolving, role = Role.Button) { save(home, coords ?: name, name) }
                                .padding(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(painterResource(if (home) R.drawable.ic_home else R.drawable.ic_work), null, tint = Dash.OnEmerald, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(stringResource(label), color = Dash.OnEmerald, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.share_place_cancel),
                    color = Dash.HomeMuted,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(role = Role.Button) { finish() }
                        .heightIn(min = 44.dp)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
        }
    }

    /** [destination] ("lat,lng" or a name) as Home or Work, with [label] to show in Settings. */
    private fun save(home: Boolean, destination: String, label: String) {
        if (destination.isBlank()) return finish()
        if (home) {
            AppSettings.setNavHome(this, destination)
            AppSettings.setNavHomeLabel(this, label)
        } else {
            AppSettings.setNavWork(this, destination)
            AppSettings.setNavWorkLabel(this, label)
        }
        Toast.makeText(this, if (home) R.string.share_place_saved_home else R.string.share_place_saved_work, Toast.LENGTH_SHORT).show()
        finish()
    }
}
