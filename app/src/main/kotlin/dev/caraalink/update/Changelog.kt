package dev.caraalink.update

import android.content.Context

/**
 * The release notes bundled from docs/release-notes-<version>.md (see copyChangelog in
 * app/build.gradle.kts), newest first. Only the AA Bridge CarbitLink line (1.13.0 on) is shown:
 * the notes before it are the old English ones from before the rename.
 */
object Changelog {

    /** A "- " point or a plain paragraph; [text] keeps its **bold** and `code` marks. */
    data class Block(val bullet: Boolean, val text: String)
    data class Section(val heading: String?, val blocks: List<Block>)
    data class Release(val version: String, val title: String, val sections: List<Section>)

    private val FILE = Regex("""release-notes-(\d+(?:\.\d+)*)\.md""")
    private val FIRST = listOf(1, 13, 0)

    fun load(context: Context): List<Release> {
        val names = runCatching { context.assets.list("changelog")?.toList() }.getOrNull().orEmpty()
        return names.mapNotNull { name ->
            val version = FILE.matchEntire(name)?.groupValues?.get(1) ?: return@mapNotNull null
            if (compare(version, FIRST) < 0) return@mapNotNull null
            val text = runCatching { context.assets.open("changelog/$name").bufferedReader().use { it.readText() } }.getOrNull()
                ?: return@mapNotNull null
            parse(version, text)
        }.sortedWith { a, b -> -compare(a.version, parts(b.version)) }
    }

    internal fun parts(version: String): List<Int> = version.split('.').map { it.toIntOrNull() ?: 0 }

    internal fun compare(version: String, other: List<Int>): Int {
        val a = parts(version)
        for (i in 0 until maxOf(a.size, other.size)) {
            val d = a.getOrElse(i) { 0 } - other.getOrElse(i) { 0 }
            if (d != 0) return d
        }
        return 0
    }

    /** "# Title", "## Section", "- point" with indented continuation lines, and paragraphs. */
    internal fun parse(version: String, text: String): Release {
        var title = ""
        val sections = mutableListOf<Section>()
        var heading: String? = null
        var blocks = mutableListOf<Block>()
        var current: StringBuilder? = null
        var bullet = false

        fun endBlock() {
            current?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { blocks.add(Block(bullet, it)) }
            current = null
        }
        fun endSection() {
            endBlock()
            if (heading != null || blocks.isNotEmpty()) sections.add(Section(heading, blocks))
            blocks = mutableListOf()
        }

        for (raw in text.lines()) {
            val line = raw.trimEnd()
            when {
                line.startsWith("# ") -> { endBlock(); title = line.removePrefix("# ").trim() }
                line.startsWith("## ") || line.startsWith("### ") -> { endSection(); heading = line.trimStart('#').trim() }
                line.isBlank() -> endBlock()
                line.startsWith("- ") || line.startsWith("* ") -> {
                    endBlock(); bullet = true; current = StringBuilder(line.substring(2).trim())
                }
                current != null && (raw.startsWith("  ") || !bullet) -> current!!.append(' ').append(line.trim())
                else -> { endBlock(); bullet = false; current = StringBuilder(line.trim().removePrefix(">").trim()) }
            }
        }
        endSection()
        return Release(version, title, sections)
    }
}
