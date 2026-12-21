package dev.caraalink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.caraalink.ui.theme.Dash

// Rows of the redesigned settings pages (Advanced, Android Auto look): no tinted icon tile as on the
// Settings list, title and hint on the left, a switch, value or button on the right.

/** Title and hint on the left, [end] on the right; [indent] for a sub-setting, [icon] for a row that has one. */
@Composable
internal fun RowFrame(
    title: String,
    hint: String?,
    indent: Boolean,
    modifier: Modifier,
    icon: Painter? = null,
    end: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).then(modifier)
            .padding(start = if (indent) 28.dp else 16.dp, end = 16.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription = null, tint = Dash.HomeBody, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, color = Dash.Text, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
            hint?.let {
                Text(it, color = Dash.HomeMuted, style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp, lineHeight = 18.sp))
            }
        }
        Spacer(Modifier.width(12.dp))
        end()
    }
}

/** A row with a switch; a tap anywhere on the row flips it. */
@Composable
internal fun ToggleRow(
    title: String,
    hint: String?,
    checked: Boolean,
    indent: Boolean = false,
    icon: Painter? = null,
    onChange: (Boolean) -> Unit,
) {
    RowFrame(title, hint, indent, Modifier.toggleable(value = checked, role = Role.Switch, onValueChange = onChange), icon) {
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Dash.Emerald,
                checkedThumbColor = Color.White,
                checkedBorderColor = Color.Transparent,
                uncheckedTrackColor = Color.White.copy(alpha = 0.10f),
                uncheckedBorderColor = Dash.CardBorder,
                uncheckedThumbColor = Color.White,
            ),
        )
    }
}

/** Hairline between rows; under an indented row it starts where its text does. */
@Composable
internal fun Line(indent: Boolean = false, full: Boolean = false, start: Int = 0) = Box(
    Modifier.fillMaxWidth()
        .padding(start = if (full) 0.dp else if (start > 0) start.dp else if (indent) 28.dp else 16.dp)
        .height(1.dp).background(Dash.CardBorder),
)

/** The amber note (Advanced's experiments, the guides' warnings). */
@Composable
internal fun WarningBanner(text: String, modifier: Modifier = Modifier.padding(horizontal = 18.dp)) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier.fillMaxWidth().clip(shape)
            .background(Dash.Amber.copy(alpha = 0.10f)).border(1.dp, Dash.Amber.copy(alpha = 0.45f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(Icons.Rounded.Warning, contentDescription = null, tint = Dash.Amber, modifier = Modifier.size(20.dp))
        Text(text, color = Color(0xFFFDE68A), style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.5.sp))
    }
}
