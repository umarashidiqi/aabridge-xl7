package dev.caraalink.ui

import android.content.res.Configuration
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.caraalink.R
import dev.caraalink.Screen
import dev.caraalink.car.ServiceBook
import dev.caraalink.ui.theme.Dash

private data class Tab(val screen: Screen, val label: Int, val icon: ImageVector)

private val TABS = listOf(
    Tab(Screen.HOME, R.string.tab_home, Icons.Rounded.Home),
    Tab(Screen.STATUS, R.string.tab_status, Icons.Rounded.Build),
    Tab(Screen.SETTINGS, R.string.settings, Icons.Rounded.Settings),
)

/**
 * Home, Status and Settings: upright, a floating capsule along the bottom; in landscape, where Home
 * already splits into two columns, a slim rail down the side. Status carries a count of what needs
 * doing: red if any is late, amber if only due.
 */
@Composable
fun MainTabs(current: Screen, onTab: (Screen) -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    // Read again on each tab change and each edit on the Status tab, so marking a job done clears the dot.
    val due = remember(current, UpkeepChanges.version) { ServiceBook.urgent(context, System.currentTimeMillis()) }
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    if (landscape) {
        Row(Modifier.fillMaxSize().background(Dash.Background)) {
            Column(
                Modifier.fillMaxHeight().windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical)).width(64.dp),
                verticalArrangement = Arrangement.spacedBy(Dash.Space.sm, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                TABS.forEach { TabItem(it, it.screen == current, if (it.screen == Screen.STATUS) due else emptyList(), onTab, Modifier.fillMaxWidth().height(56.dp), rail = true) }
            }
            Box(Modifier.fillMaxHeight().width(1.dp).background(Dash.Hairline))
            Box(Modifier.weight(1f).fillMaxHeight().consumeWindowInsets(WindowInsets.systemBars.only(WindowInsetsSides.Start))) {
                content()
            }
        }
    } else {
        // Under Home the page carries on behind the capsule in Home's own colour, so there is no seam.
        Column(Modifier.fillMaxSize().background(if (current == Screen.HOME) Dash.HomeBgBottom else Dash.Background)) {
            Box(Modifier.weight(1f).fillMaxWidth().consumeWindowInsets(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom))) {
                content()
            }
            val shape = RoundedCornerShape(30.dp)
            Row(
                Modifier
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(start = 12.dp, end = 12.dp, bottom = 10.dp)
                    .fillMaxWidth()
                    .height(60.dp)
                    .clip(shape)
                    .background(Color(0xFF121E1B).copy(alpha = 0.85f))
                    .border(1.dp, Color.White.copy(alpha = 0.08f), shape),
            ) {
                TABS.forEach { TabItem(it, it.screen == current, if (it.screen == Screen.STATUS) due else emptyList(), onTab, Modifier.weight(1f).fillMaxHeight(), rail = false) }
            }
        }
    }
}

/** An icon over its label, in the accent when on, marked by a short bar: under it in the capsule, beside it on the rail. */
@Composable
private fun TabItem(tab: Tab, on: Boolean, due: List<ServiceBook.Status>, onTab: (Screen) -> Unit, modifier: Modifier, rail: Boolean) {
    val still = rememberReducedMotion()
    val color by animateColorAsState(if (on) Dash.Emerald else Dash.HomeMuted, tween(if (still) 0 else Dash.Motion.SHORT), label = "tab")
    Box(
        modifier
            .semantics { selected = on }
            .clickable(role = Role.Tab) { if (!on) onTab(tab.screen) },
    ) {
        Column(
            Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box {
                Icon(tab.icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
                if (due.isNotEmpty()) {
                    val late = due.any { it.late }
                    Box(
                        Modifier.align(Alignment.TopEnd).offset(x = 10.dp, y = (-6).dp)
                            .heightIn(min = 16.dp).widthIn(min = 16.dp)
                            .background(if (late) Dash.Danger else Dash.Amber, CircleShape)
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            if (due.size > 9) "9+" else due.size.toString(),
                            color = if (late) Color.White else Dash.OnAmber,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold),
                        )
                    }
                }
            }
            Spacer(Modifier.height(2.dp))
            Text(
                stringResource(tab.label),
                color = color,
                style = if (rail) MaterialTheme.typography.labelSmall
                else MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
        }
        if (on) {
            if (rail) {
                Box(Modifier.align(Alignment.CenterStart).width(3.dp).height(32.dp).background(Dash.Emerald, RoundedCornerShape(2.dp)))
            } else {
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp).width(36.dp).height(3.dp).background(Dash.Emerald, RoundedCornerShape(2.dp)))
            }
        }
    }
}
