package dev.caraalink.diagnostics

/**
 * Hides the head unit's own identifiers before a log leaves the phone or is shown on screen.
 * CLIENT_INFO carries `"HUID"` and `0x000103E0` carries `"sn"` (docs/CarbitLink-Protocol.md); the
 * PXC preview cuts bodies at 300 characters, so a value may have lost its closing quote.
 */
object LogRedactor {
    private val idField = Regex("\"(HUID|sn|serial\\w*)\"\\s*:\\s*\"[^\"]*\"?", RegexOption.IGNORE_CASE)

    fun redact(line: String): String = idField.replace(line) { "\"${it.groupValues[1]}\":\"***\"" }
}
