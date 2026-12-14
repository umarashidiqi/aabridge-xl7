package dev.caraalink.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.caraalink.BuildConfig
import dev.caraalink.R
import dev.caraalink.update.Changelog
import dev.caraalink.ui.theme.Dash

/**
 * Settings › Riwayat perubahan: every release's notes, newest first, the newest one open. The text
 * is docs/release-notes-<version>.md, bundled at build time, so it works offline.
 */
@Composable
fun ChangelogScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val releases = remember { Changelog.load(context) }
    val open = remember { mutableStateListOf<String>().apply { releases.firstOrNull()?.let { add(it.version) } } }
    SubScreen(stringResource(R.string.changelog_title), onBack, scroll = false) {
        LazyColumn(Modifier.fillMaxWidth()) {
            items(releases, key = { it.version }) { release ->
                ReleaseCard(release, release.version in open) {
                    if (release.version in open) open.remove(release.version) else open.add(release.version)
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun ReleaseCard(release: Changelog.Release, expanded: Boolean, onToggle: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val current = release.version == BuildConfig.VERSION_NAME
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).clip(shape).background(Dash.Tile)
            .border(1.dp, if (current) Dash.Accent.copy(alpha = 0.5f) else Dash.TileBorder, shape),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClick = onToggle).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("v${release.version}", color = Dash.Text, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (current) {
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(R.string.changelog_installed),
                    color = Dash.OnAccent,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Dash.Accent).padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Icon(if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown, contentDescription = null, tint = Dash.Muted)
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                release.sections.forEach { section ->
                    section.heading?.let {
                        Text(
                            it,
                            color = Dash.Accent,
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
                        )
                    }
                    section.blocks.forEach { block ->
                        if (block.bullet) {
                            Row(Modifier.padding(vertical = 3.dp)) {
                                Box(Modifier.padding(top = 8.dp).size(5.dp).background(Dash.Muted, CircleShape))
                                Spacer(Modifier.width(10.dp))
                                Text(inline(block.text), color = Dash.Text, style = MaterialTheme.typography.bodyMedium)
                            }
                        } else {
                            Text(inline(block.text), color = Dash.Muted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 3.dp))
                        }
                    }
                }
            }
        }
    }
}

private val INLINE = Regex("""\*\*(.+?)\*\*|`(.+?)`|\[(.+?)]\((.+?)\)""")

/** **bold**, `code`, and a [link](url) shown as its words. */
private fun inline(text: String): AnnotatedString = buildAnnotatedString {
    var at = 0
    for (m in INLINE.findAll(text)) {
        append(text.substring(at, m.range.first))
        val (bold, code, link) = Triple(m.groups[1]?.value, m.groups[2]?.value, m.groups[3]?.value)
        when {
            bold != null -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(bold) }
            code != null -> withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(code) }
            link != null -> append(link)
        }
        at = m.range.last + 1
    }
    append(text.substring(at))
}
