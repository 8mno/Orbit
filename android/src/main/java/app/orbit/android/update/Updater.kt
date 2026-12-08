package app.orbit.android.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

private const val LATEST_RELEASE_URL = "https://api.github.com/repos/8mno/Orbit/releases/latest"
private const val APK_ASSET = "orbit-android.apk"

/** A published Orbit release. [build] is its version code: major * 1,000,000 + minor * 1,000 + patch. */
data class UpdateInfo(
    val version: String,
    val build: Long,
    val apkUrl: String,
    val sizeBytes: Long,
    val notes: String = "",
    val sumsUrl: String? = null,
)

private const val SUMS_ASSET = "SHA256SUMS"

/** The hex digest listed for [fileName] in the text of a `sha256sum` file, or null. */
fun checksumFor(sums: String, fileName: String): String? =
    sums.lineSequence()
        .map { it.trim().split(Regex("\\s+"), limit = 2) }
        .firstOrNull { it.size == 2 && it[1].trimStart('*') == fileName }
        ?.get(0)?.lowercase()?.takeIf { Regex("[0-9a-f]{64}").matches(it) }

/** Reads a GitHub "latest release" document; null when it has no Android APK or a readable build number. */
fun parseLatestRelease(json: String): UpdateInfo? {
    val release = JSONObject(json)
    val parts = Regex("""^v(\d+)\.(\d+)\.(\d+)$""").find(release.optString("tag_name"))?.groupValues ?: return null
    val (major, minor, patch) = parts.drop(1).map { it.toLongOrNull() ?: return null }
    val build = major * 1_000_000 + minor * 1_000 + patch
    val assets = release.optJSONArray("assets") ?: return null
    var sumsUrl: String? = null
    for (i in 0 until assets.length()) {
        val asset = assets.getJSONObject(i)
        if (asset.optString("name") == SUMS_ASSET) {
            sumsUrl = asset.optString("browser_download_url").takeIf { it.startsWith("https://") }
        }
    }
    for (i in 0 until assets.length()) {
        val asset = assets.getJSONObject(i)
        if (asset.optString("name") == APK_ASSET) {
            val url = asset.optString("browser_download_url")
            if (url.startsWith("https://")) {
                return UpdateInfo("$major.$minor.$patch", build, url, asset.optLong("size"), release.optString("body").trim(), sumsUrl)
            }
        }
    }
    return null
}

/** Checks the project's public GitHub releases; nothing is sent except the request itself. */
class Updater(context: Context) {
    private val appContext = context.applicationContext

    @Suppress("DEPRECATION")
    val installedVersion: String
        get() = appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName ?: "unknown"

    @Suppress("DEPRECATION")
    val installedBuild: Long
        get() = appContext.packageManager.getPackageInfo(appContext.packageName, 0).longVersionCode

    /** The newest release if it is newer than the installed build, otherwise null. */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        val connection = (URL(LATEST_RELEASE_URL).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/vnd.github+json")
        }
        try {
            if (connection.responseCode == 404) return@withContext null
            if (connection.responseCode != 200) throw IOException("GitHub answered ${connection.responseCode}")
            val info = parseLatestRelease(connection.inputStream.bufferedReader().use { it.readText() })
            info?.takeIf { it.build > installedBuild }
        } finally {
            connection.disconnect()
        }
    }

    /** Downloads the APK and returns it; [progress] gets percentages. */
    suspend fun download(info: UpdateInfo, progress: (Int) -> Unit): File = withContext(Dispatchers.IO) {
        val directory = File(appContext.cacheDir, "updates").apply { mkdirs() }
        directory.listFiles()?.forEach { it.delete() }
        val target = File(directory, "orbit-${info.build}.apk")
        val connection = (URL(info.apkUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 30_000
        }
        try {
            if (connection.responseCode != 200) throw IOException("Download failed (${connection.responseCode})")
            val total = connection.contentLengthLong.takeIf { it > 0 } ?: info.sizeBytes
            var done = 0L
            var lastPercent = -1
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        val percent = if (total > 0) (done * 100 / total).toInt() else 0
                        if (percent != lastPercent) {
                            lastPercent = percent
                            progress(percent)
                        }
                    }
                }
            }
            if (total > 0 && done != total) throw IOException("Download was incomplete")
            verify(info, target)
            target
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            connection.disconnect()
        }
    }

    /** Compares the APK with the release's SHA256SUMS when the release has one. */
    private fun verify(info: UpdateInfo, apk: File) {
        val sumsUrl = info.sumsUrl ?: return
        val connection = (URL(sumsUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 15_000
        }
        val expected = try {
            if (connection.responseCode != 200) throw IOException("Could not fetch the checksum file (${connection.responseCode})")
            checksumFor(connection.inputStream.bufferedReader().use { it.readText() }, APK_ASSET)
        } finally {
            connection.disconnect()
        } ?: throw IOException("The release has no checksum for the app")
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        apk.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (actual != expected) throw IOException("The download is corrupted (checksum mismatch)")
    }

    /** Opens Android's installer for [apk], or the settings page where installs from Orbit must be allowed first. */
    fun install(apk: File): Boolean {
        if (Build.VERSION.SDK_INT >= 26 && !appContext.packageManager.canRequestPackageInstalls()) {
            appContext.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${appContext.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return false
        }
        val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.updates", apk)
        appContext.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        return true
    }
}
