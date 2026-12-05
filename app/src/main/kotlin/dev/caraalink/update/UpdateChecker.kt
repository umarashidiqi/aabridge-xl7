package dev.caraalink.update

import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import dev.caraalink.BuildConfig
import dev.caraalink.diagnostics.DiagnosticLogger
import dev.caraalink.settings.AppSettings
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks GitHub's latest tagged Release for something newer than this install,
 * downloads its APK asset and hands it to the system installer.
 *
 * The repository is a build-time value (see `UPDATE_OWNER`/`UPDATE_REPO` in app/build.gradle.kts),
 * not a constant: an APK built from a fork follows that fork's releases, and moving the project does
 * not require re-releasing an APK just to point it somewhere else.
 */
object UpdateChecker {

    private val OWNER = BuildConfig.UPDATE_OWNER
    private val REPO = BuildConfig.UPDATE_REPO
    private const val CHANNEL_ID = "app_updates"
    private const val NOTIFICATION_ID = 4

    /** [apkUrl] is null if the release has no `.apk` asset attached (nothing to auto-download). */
    private data class UpdateInfo(
        val title: String,
        val htmlUrl: String,
        val apkUrl: String?,
        /** Hex SHA-256 GitHub published for that asset, or null if it published none. */
        val apkSha256: String? = null,
        /** The release notes as written on GitHub, shortened for a dialog. */
        val notes: String = "",
    )

    private fun logger(context: Context) = DiagnosticLogger(context, "update-checker")

    /** Called from MainActivity.onCreate() -- silent unless something newer actually exists. */
    fun checkIfDue(context: Context) {
        if (!AppSettings.updateAutoCheck(context)) return
        checkNow(context, manual = false)
    }

    /** [manual] controls whether a "you're up to date" / error Toast shows; a found update always prompts. */
    fun checkNow(context: Context, manual: Boolean) {
        Thread({
            val result = runCatching { checkLatestRelease() }
            val outcome = result.getOrNull()
            logger(context).log("update check: ${result.exceptionOrNull() ?: outcome ?: "up to date"}")
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                when {
                    result.isFailure -> if (manual) {
                        toast(context, context.getString(dev.caraalink.R.string.update_check_failed, result.exceptionOrNull()?.message ?: ""))
                    }
                    outcome != null -> promptUpdate(context, outcome)
                    manual -> toast(context, context.getString(dev.caraalink.R.string.update_up_to_date, BuildConfig.VERSION_NAME))
                }
            }
        }, "UpdateChecker").start()
    }

    /**
     * Returns info for a newer tagged release, else null. `/releases/latest`
     * is a hard 404 (not an empty list) when the repo has never had a single
     * Release published. That's "nothing to compare against", not a
     * failure -- treated as up to date, no error surfaced.
     */
    private fun checkLatestRelease(): UpdateInfo? {
        val body = get("https://api.github.com/repos/$OWNER/$REPO/releases/latest") ?: return null
        val json = JSONObject(body)
        val tag = json.getString("tag_name").removePrefix("v")
        // Only newer. A build ahead of the latest release (a tester's pre-release, or a build made
        // from a branch) used to be offered an *older* download, which fails to install with
        // INSTALL_FAILED_VERSION_DOWNGRADE and reads as a broken app.
        if (!isNewer(tag, BuildConfig.VERSION_NAME)) return null
        // GitHub's "latest release" can be a pre-release when it is the newest one. A beta must not
        // be offered to someone running the stable build of the same number, and must never be
        // the thing the app nudges people towards.
        if (isPrerelease(tag) && !isPrerelease(BuildConfig.VERSION_NAME)) return null
        val asset = apkAsset(json)
        return UpdateInfo(
            "v$tag",
            json.getString("html_url"),
            asset?.url,
            asset?.sha256,
            shortNotes(json.optString("body")),
        )
    }

    /**
     * Dotted version numbers compared part by part, so 1.10 beats 1.9. Missing parts count as 0,
     * and anything after a non-digit is ignored, so `1.5.0-beta1` compares as `1.5.0`.
     *
     * A final release is deliberately NOT treated as newer than a pre-release with the same number.
     * The release metadata on GitHub does not carry the APK's versionCode, so the app cannot know
     * whether that release would install over the beta or be refused as a downgrade -- and offering
     * a download that fails to install is the exact bug this function exists to prevent. A beta
     * tester installs the final build themselves; everyone else is never offered a beta at all.
     */
    internal fun isNewer(latest: String, installed: String): Boolean {
        fun parts(v: String) = v.split('.').map { part -> part.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val a = parts(latest)
        val b = parts(installed)
        for (i in 0 until maxOf(a.size, b.size)) {
            val diff = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (diff != 0) return diff > 0
        }
        return false
    }

    /**
     * The release notes as plain text for the dialog: no Markdown headings or bold, "- " bullets as
     * "• ", and a bullet's wrapped lines joined back so the text reflows on a narrow phone. The
     * dialog scrolls, so [max] only guards against a runaway body.
     */
    internal fun shortNotes(body: String?, max: Int = 4000): String {
        val lines = mutableListOf<String>()
        body.orEmpty().lineSequence().map { it.trimEnd() }.filterNot { it.startsWith("# ") }.forEach { raw ->
            val line = raw.removePrefix("## ").replace("**", "")
            val continues = line.startsWith("  ") && line.isNotBlank() && lines.lastOrNull()?.isNotBlank() == true
            when {
                continues -> lines[lines.lastIndex] = lines.last() + " " + line.trim()
                line.startsWith("- ") || line.startsWith("* ") -> lines += "• " + line.drop(2)
                else -> lines += line
            }
        }
        val text = lines.joinToString("\n").trim()
        return if (text.length <= max) text else text.take(max).substringBeforeLast('\n').trimEnd() + "\n…"
    }

    /** True for `1.4.0-beta1`: anything with a suffix after the numeric parts. */
    internal fun isPrerelease(version: String): Boolean = version.any { !it.isDigit() && it != '.' }

    /** The release's first `.apk` asset: where to fetch it and the SHA-256 GitHub published for it. */
    private data class ApkAsset(val url: String, val sha256: String?)

    /**
     * First `.apk` asset, or null if the release has none attached. [ApkAsset.sha256] is null when
     * GitHub published no `digest` for it -- older releases predate that field, so a missing hash
     * means "unverified", not "do not install".
     */
    private fun apkAsset(release: JSONObject): ApkAsset? {
        val assets = release.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            if (!asset.getString("name").endsWith(".apk")) continue
            return ApkAsset(asset.getString("browser_download_url"), sha256FromDigest(asset.optString("digest")))
        }
        return null
    }

    /**
     * Pulls the hex hash out of GitHub's `digest` field, which is written `sha256:<64 hex>`. Anything
     * else -- no field, another algorithm, a short or non-hex value -- reads as "no digest published",
     * so a change in that field's format upstream weakens the check to the old behaviour instead of
     * blocking every update.
     */
    internal fun sha256FromDigest(digest: String?): String? {
        val text = digest?.trim()?.lowercase() ?: return null
        if (!text.startsWith("sha256:")) return null
        val hex = text.removePrefix("sha256:")
        return hex.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
    }

    /**
     * True when [file] hashes to [expectedSha256]. The download comes from GitHub over TLS and the
     * assumed hash from the same API response, so this is not a defence against a compromised
     * repository -- it catches what actually goes wrong in the field: a truncated or mangled file
     * from a flaky connection, which would otherwise reach the installer as "app not installed".
     */
    internal fun matchesSha256(file: File, expectedSha256: String): Boolean = runCatching {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        hex(digest.digest()) == expectedSha256.lowercase()
    }.getOrDefault(false)

    private fun hex(bytes: ByteArray): String {
        val out = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val value = b.toInt() and 0xff
            out.append(HEX[value shr 4]).append(HEX[value and 0x0f])
        }
        return out.toString()
    }

    private const val HEX = "0123456789abcdef"

    /** null on a 404 (nothing there to compare against); throws on any other non-2xx. */
    private fun get(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 5000
            readTimeout = 5000
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        return try {
            when (conn.responseCode) {
                in 200..299 -> conn.inputStream.use { it.readBytes().toString(Charsets.UTF_8) }
                404 -> null
                else -> error("HTTP ${conn.responseCode}")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun toast(context: Context, text: String) =
        Toast.makeText(context, text, Toast.LENGTH_LONG).show()

    /**
     * Shows a popup with a Download button when called while the app is in
     * the foreground (the only caller, MainActivity, always passes itself as
     * an Activity context); also raises a notification covering the case
     * where the check landed while the user wasn't looking at the dialog
     * (e.g. they dismissed it, or the screen was off during the auto-check).
     */
    private fun promptUpdate(context: Context, info: UpdateInfo) {
        notify(context, info)
        val activity = context as? android.app.Activity ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        val ask = activity.getString(
            if (info.apkUrl != null) dev.caraalink.R.string.update_ask_install else dev.caraalink.R.string.update_no_apk,
        )
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(dev.caraalink.R.string.update_available, info.title))
            .setView(scrollingText(activity, if (info.notes.isBlank()) ask else info.notes + "\n\n" + ask))
            .setPositiveButton(dev.caraalink.R.string.update_download) { _, _ ->
                if (info.apkUrl != null) {
                    downloadAndInstall(context, info.apkUrl, info.title, info.apkSha256)
                } else {
                    openPage(context, info.htmlUrl)
                }
            }
            .setNegativeButton(dev.caraalink.R.string.update_later, null)
            .show()
    }

    /**
     * [text] in a ScrollView no taller than 60% of the screen. A long message through setMessage
     * did not scroll on some phones and pushed Download / Later off the bottom; capping the height
     * here keeps the buttons on screen and the notes scrollable on every skin.
     */
    private fun scrollingText(activity: android.app.Activity, text: String): android.view.View {
        val density = activity.resources.displayMetrics.density
        val maxHeight = (activity.resources.displayMetrics.heightPixels * 0.6f).toInt()
        val body = android.widget.TextView(activity).apply {
            this.text = text
            textSize = 15f
            setLineSpacing(0f, 1.15f)
            val side = (24 * density).toInt()
            setPadding(side, (12 * density).toInt(), side, (8 * density).toInt())
        }
        return object : android.widget.ScrollView(activity) {
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                super.onMeasure(widthMeasureSpec, android.view.View.MeasureSpec.makeMeasureSpec(maxHeight, android.view.View.MeasureSpec.AT_MOST))
            }
        }.apply {
            isVerticalScrollBarEnabled = true
            isScrollbarFadingEnabled = false
            addView(body)
        }
    }

    private fun openPage(context: Context, url: String) =
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    /**
     * Downloads [apkUrl] via DownloadManager (so it survives the dialog closing and shows its own
     * progress notification), then verifies the finished file's SHA-256 when the release published
     * one, before handing it to the installer. Android itself asks for the "install unknown apps"
     * grant the first time; that gate is the OS's, not something this app can skip.
     */
    private fun downloadAndInstall(context: Context, apkUrl: String, title: String, expectedSha256: String?) {
        val dir = File(context.getExternalFilesDir(null), "updates").apply { mkdirs() }
        val dest = File(dir, "update.apk")
        dest.delete()
        val request = DownloadManager.Request(Uri.parse(apkUrl))
            .setTitle(context.getString(dev.caraalink.R.string.update_available, title))
            .setDescription(context.getString(dev.caraalink.R.string.update_downloading))
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(dest))
        val manager = context.getSystemService(DownloadManager::class.java)
        val id = manager.enqueue(request)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != id) return
                context.unregisterReceiver(this)
                // Hashing a few megabytes does not belong on the main thread, which is where a
                // broadcast lands.
                Thread({
                    val problem = when {
                        !dest.exists() -> context.getString(dev.caraalink.R.string.update_download_failed)
                        expectedSha256 != null && !matchesSha256(dest, expectedSha256) ->
                            context.getString(dev.caraalink.R.string.update_download_damaged)
                        else -> null
                    }
                    if (problem != null) dest.delete()
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        if (problem != null) {
                            toast(context, problem)
                            logger(context).log("update APK rejected: $problem")
                            return@post
                        }
                        // Android refuses an update signed with another key ("App not installed").
                        // That happens after a build from a computer; say what to do instead.
                        if (!sameSigner(context, dest)) {
                            logger(context).log("update APK signed with a different key -- asking to reinstall")
                            explainOtherSigner(context, info = title)
                            return@post
                        }
                        install(context, dest)
                    }
                }, "UpdateVerify").start()
            }
        }
        // Context.registerReceiver's 3-arg (flags) overload only exists on API
        // 33+ -- this app's minSdk is 29, so that overload doesn't exist to
        // call at all on older devices (not just a flag value question).
        // ContextCompat backports it correctly across the whole range.
        androidx.core.content.ContextCompat.registerReceiver(
            context, receiver, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE),
            androidx.core.content.ContextCompat.RECEIVER_EXPORTED,
        )
        logger(context).log(
            "downloading update APK from $apkUrl (sha256 " + (expectedSha256 ?: "not published") + ")",
        )
    }

    /**
     * Hands the finished file to the system installer. Android asks the user to allow installs from
     * this app the first time; that gate is the OS's, not something this app can skip.
     */
    private fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val install = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(install)
    }

    /** Whether [apk] is signed by the same key as the installed app. Unknown counts as the same. */
    private fun sameSigner(context: Context, apk: File): Boolean = runCatching {
        val pm = context.packageManager
        val flags = android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES
        val downloaded = pm.getPackageArchiveInfo(apk.path, flags)?.signingInfo?.apkContentsSigners ?: return@runCatching true
        val installed = pm.getPackageInfo(context.packageName, flags).signingInfo?.apkContentsSigners ?: return@runCatching true
        downloaded.map { it.toCharsString() }.toSet() == installed.map { it.toCharsString() }.toSet()
    }.getOrDefault(true)

    private fun explainOtherSigner(context: Context, info: String) {
        val activity = context as? android.app.Activity
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            toast(context, context.getString(dev.caraalink.R.string.update_other_signer_short))
            return
        }
        AlertDialog.Builder(activity)
            .setTitle(activity.getString(dev.caraalink.R.string.update_available, info))
            .setMessage(dev.caraalink.R.string.update_other_signer)
            .setPositiveButton(dev.caraalink.R.string.update_open_release) { _, _ ->
                openPage(context, "https://github.com/$OWNER/$REPO/releases/latest")
            }
            .setNegativeButton(dev.caraalink.R.string.update_later, null)
            .show()
    }

    private fun notify(context: Context, info: UpdateInfo) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, context.getString(dev.caraalink.R.string.update_channel), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        // Tapping the notification re-opens the app rather than a browser --
        // MainActivity.onCreate() runs checkIfDue() again, which re-shows the
        // download dialog since the same newer version is still out there.
        val intent = Intent(context, context.javaClass).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pendingIntent = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(dev.caraalink.R.drawable.ic_stat_bridge)
            .setContentTitle(context.getString(dev.caraalink.R.string.update_available, info.title))
            .setSubText(context.getString(dev.caraalink.R.string.made_by))
            .setContentText(context.getString(dev.caraalink.R.string.update_tap))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }
}
