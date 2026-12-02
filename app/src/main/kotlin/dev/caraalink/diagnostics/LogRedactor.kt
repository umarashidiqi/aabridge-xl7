package dev.caraalink.diagnostics

/**
 * Hides the head unit's own identifiers before a log leaves the phone or is shown on screen.
 * CLIENT_INFO carries `"HUID"` and `0x000103E0` carries `"sn"` (docs/CarbitLink-Protocol.md); the
 * PXC preview cuts bodies at 300 characters, so a value may have lost its closing quote.
 */
object LogRedactor {
    private val idField = Regex("\"(HUID|sn|serial\\w*)\"\\s*:\\s*\"[^\"]*\"?", RegexOption.IGNORE_CASE)

    /**
     * Builds before 1.13 dumped the first socket reads whole, hex and ASCII, and the PXC one is
     * CLIENT_INFO. Keep its 16-byte header and drop the rest.
     */
    private val socketDump = Regex("(RX tcp:\\d+ \\(\\d+ bytes\\): (?:[0-9A-F]{2} ){0,16}).*")

    fun redact(line: String): String =
        idField.replace(socketDump.replace(line) { it.groupValues[1] + "<redacted>" }) { "\"${it.groupValues[1]}\":\"***\"" }
}
