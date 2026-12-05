package dev.caraalink.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The update check must never offer a download older than what is installed: Android refuses that
 * install (INSTALL_FAILED_VERSION_DOWNGRADE) and it reads as a broken app. A build ahead of the
 * latest release is normal here -- testers install branch builds.
 */
class UpdateCheckerTest {

    @Test
    fun aStrictlyNewerReleaseIsOffered() {
        assertTrue(UpdateChecker.isNewer(latest = "1.4.0", installed = "1.3.0"))
        assertTrue(UpdateChecker.isNewer(latest = "1.3.1", installed = "1.3.0"))
    }

    @Test
    fun theSameVersionIsNotAnUpdate() {
        assertFalse(UpdateChecker.isNewer(latest = "1.3.0", installed = "1.3.0"))
    }

    @Test
    fun aBuildAheadOfTheLatestReleaseIsNeverDowngraded() {
        // The regression this guards: a tester on 1.4.0 was offered the published 1.3.0.
        assertFalse(UpdateChecker.isNewer(latest = "1.3.0", installed = "1.4.0"))
        assertFalse(UpdateChecker.isNewer(latest = "1.9.9", installed = "1.10.0"))
    }

    @Test
    fun partsCompareNumericallyNotAsText() {
        // "1.10" sorts before "1.9" as a string; as version parts it is newer.
        assertTrue(UpdateChecker.isNewer(latest = "1.10.0", installed = "1.9.0"))
        assertFalse(UpdateChecker.isNewer(latest = "1.9.0", installed = "1.10.0"))
    }

    @Test
    fun missingAndSuffixedPartsCountAsZero() {
        assertTrue(UpdateChecker.isNewer(latest = "1.4", installed = "1.3.9"))
        assertFalse(UpdateChecker.isNewer(latest = "1.4.0", installed = "1.4"))
        assertFalse(UpdateChecker.isNewer(latest = "1.4.0-beta1", installed = "1.4.0"))
    }

    @Test
    fun theFinalReleaseIsNeverOfferedOverItsOwnBeta() {
        // Deliberate: GitHub release metadata has no versionCode, so the app cannot tell whether
        // installing the final release over the beta would be refused as a downgrade. The beta
        // tester installs it by hand instead of being handed a download that fails.
        assertFalse(UpdateChecker.isNewer(latest = "1.5.0", installed = "1.5.0-beta1"))
        // A genuinely higher number is still offered.
        assertTrue(UpdateChecker.isNewer(latest = "1.6.0", installed = "1.5.0-beta1"))
    }

    @Test
    fun aPrereleaseIsRecognised() {
        assertTrue(UpdateChecker.isPrerelease("1.5.0-beta1"))
        assertTrue(UpdateChecker.isPrerelease("1.5.0-rc2"))
        assertFalse(UpdateChecker.isPrerelease("1.5.0"))
        assertFalse(UpdateChecker.isPrerelease("1.5"))
    }

    @Test
    fun theDigestFieldIsReadAsAPlainHexHash() {
        val hash = "0235707830357001c242aedf0e1bd73fcab9b7977ff60405ba1f48ba6b46e34a"
        assertEquals(hash, UpdateChecker.sha256FromDigest("sha256:$hash"))
        // GitHub could change the casing around it; the hash is hex either way.
        assertEquals(hash, UpdateChecker.sha256FromDigest("SHA256:${hash.uppercase()}"))
    }

    @Test
    fun anUnusableDigestMeansUnverifiedNotBlocked() {
        // A release published before GitHub added the field, and anything that is not a full
        // sha256 in the expected shape: no hash to compare, so the old behaviour applies.
        assertNull(UpdateChecker.sha256FromDigest(null))
        assertNull(UpdateChecker.sha256FromDigest(""))
        assertNull(UpdateChecker.sha256FromDigest("sha512:${"a".repeat(128)}"))
        assertNull(UpdateChecker.sha256FromDigest("sha256:abc"))
        assertNull(UpdateChecker.sha256FromDigest("sha256:${"z".repeat(64)}"))
    }

    @Test
    fun aDamagedDownloadIsCaughtBeforeTheInstallerSeesIt() {
        val file = File.createTempFile("update", ".apk")
        try {
            file.writeBytes(byteArrayOf(0x50, 0x4b, 0x03, 0x04))
            // A hash of some other bytes -- what a truncated or mangled download looks like.
            val other = "0f41b1f7e2cbbd1d02ea4fb1e2b1b60f4b0aa6b1a5dfb8fd9c0f6c8c3d4d9f6a"
            assertFalse(UpdateChecker.matchesSha256(file, other))
            assertFalse(UpdateChecker.matchesSha256(file, ""))
        } finally {
            file.delete()
        }
    }

    @Test
    fun aFileHashesToItsOwnDigest() {
        val file = File.createTempFile("update", ".apk")
        try {
            file.writeBytes("not really an APK".toByteArray())
            // sha256 of "not really an APK", computed independently of the app's hex helper.
            val expected = java.security.MessageDigest.getInstance("SHA-256")
                .digest("not really an APK".toByteArray())
                .joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
            assertTrue(UpdateChecker.matchesSha256(file, expected))
            assertTrue(UpdateChecker.matchesSha256(file, expected.uppercase()))
            // One byte off and it is refused.
            file.writeBytes("not really an APk".toByteArray())
            assertFalse(UpdateChecker.matchesSha256(file, expected))
        } finally {
            file.delete()
        }
    }

    @Test
    fun `release notes lose their Markdown headings and fit a dialog`() {
        val notes = UpdateChecker.shortNotes("# AA Bridge XL7 1.6.0\n\n## Baru\n- **Layar HP** di mobil")
        assertEquals("Baru\n• Layar HP di mobil", notes)
        val long = UpdateChecker.shortNotes((1..100).joinToString("\n") { "- baris $it" }, max = 50)
        assertTrue(long.length <= 52 && long.endsWith("…"))
    }

    @Test
    fun `a whole release note reaches the dialog with its wrapped lines joined`() {
        val body = "# AA Bridge 1.17.0\n\n## Baru\n- **YouTube di panel.** Tombolnya ada di panel\n  samping.\n" +
            (1..20).joinToString("\n") { "- Butir nomor $it yang cukup panjang untuk catatan rilis." }
        val notes = UpdateChecker.shortNotes(body)
        assertTrue(notes.startsWith("Baru\n• YouTube di panel. Tombolnya ada di panel samping.\n"))
        assertTrue(notes.endsWith("• Butir nomor 20 yang cukup panjang untuk catatan rilis."))
    }
}
