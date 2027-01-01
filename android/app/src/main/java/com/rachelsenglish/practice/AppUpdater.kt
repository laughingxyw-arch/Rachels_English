package com.rachelsenglish.practice

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class AppReleaseInfo(
    val version: String,
    val tag: String,
    val downloadUrl: String,
    val pageUrl: String,
    val sizeBytes: Long,
    val sha256: String,
    val notes: String
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data object UpToDate : AppUpdateState
    data class Available(val release: AppReleaseInfo) : AppUpdateState
    data class Downloading(val release: AppReleaseInfo, val downloadedBytes: Long, val totalBytes: Long) : AppUpdateState
    data class ReadyToInstall(val release: AppReleaseInfo, val apkPath: String) : AppUpdateState
    data class Failed(val message: String, val releaseUrl: String = GITHUB_RELEASES_PAGE) : AppUpdateState
}

internal const val GITHUB_RELEASES_API = "https://api.github.com/repos/laughingxyw-arch/Rachels_English/releases/latest"
internal const val GITHUB_RELEASES_PAGE = "https://github.com/laughingxyw-arch/Rachels_English/releases/latest"

/** Semantic version comparator: returns true if `remote` is strictly newer than `current`. */
internal fun isNewerSemanticVersion(remote: String, current: String): Boolean {
    val r = parseSemanticVersion(remote) ?: return false
    val c = parseSemanticVersion(current) ?: return false
    val maxLen = maxOf(r.size, c.size)
    for (i in 0 until maxLen) {
        val rv = r.getOrElse(i) { 0 }
        val cv = c.getOrElse(i) { 0 }
        if (rv != cv) return rv > cv
    }
    return false
}

internal fun parseSemanticVersion(raw: String): List<Int>? {
    val clean = raw.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
    if (clean.isBlank()) return null
    val parts = clean.split('.')
    if (parts.isEmpty()) return null
    return parts.map { it.toIntOrNull() ?: return null }
}

internal fun parseReleaseJson(rawJson: String): AppReleaseInfo? {
    return runCatching {
        val obj = JSONObject(rawJson)
        val tag = obj.optString("tag_name").trim()
        val version = tag.removePrefix("v").removePrefix("V")
        if (version.isBlank()) return null
        val pageUrl = obj.optString("html_url").ifBlank { GITHUB_RELEASES_PAGE }
        val body = obj.optString("body").trim()
        val assets = obj.optJSONArray("assets") ?: return null
        var apkUrl = ""
        var apkSize = 0L
        var sha256 = ""
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            val name = a.optString("name")
            if (name.endsWith(".apk")) {
                apkUrl = a.optString("browser_download_url")
                apkSize = a.optLong("size", 0L)
                val digest = a.optString("digest")
                if (digest.startsWith("sha256:", ignoreCase = true)) {
                    sha256 = digest.substringAfter(':').trim().lowercase()
                }
                break
            }
        }
        if (apkUrl.isBlank()) return null
        AppReleaseInfo(
            version = version,
            tag = tag,
            downloadUrl = apkUrl,
            pageUrl = pageUrl,
            sizeBytes = apkSize,
            sha256 = sha256,
            notes = summarizeReleaseNotes(body)
        )
    }.getOrNull()
}

internal fun summarizeReleaseNotes(body: String): String {
    val lines = body.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .map { it.removePrefix("-").removePrefix("*").trim().replace("**", "") }
        .take(2)
        .toList()
    return lines.joinToString("；").take(90)
}

internal object AppUpdater {
    suspend fun checkLatest(currentVersion: String): AppUpdateState = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(GITHUB_RELEASES_API).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8_000
                readTimeout = 8_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "RachelsEnglish-Android/$currentVersion")
            }
            try {
                if (conn.responseCode !in 200..299) {
                    return@runCatching AppUpdateState.Failed("暂时无法连接更新服务（HTTP ${conn.responseCode}）")
                }
                val raw = conn.inputStream.bufferedReader().use { it.readText() }
                val release = parseReleaseJson(raw)
                    ?: return@runCatching AppUpdateState.Failed("未读取到有效安装包信息")
                if (isNewerSemanticVersion(release.version, currentVersion)) {
                    AppUpdateState.Available(release)
                } else {
                    AppUpdateState.UpToDate
                }
            } finally {
                conn.disconnect()
            }
        }.getOrElse {
            AppUpdateState.Failed("检查更新失败，可稍后重试或用浏览器打开下载页")
        }
    }

    suspend fun downloadApk(
        context: Context,
        release: AppReleaseInfo,
        onProgress: (downloaded: Long, total: Long) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            // Clean older cached APKs to avoid wasting storage.
            dir.listFiles()?.forEach { f ->
                if (f.name != "rachels-english-v${release.version}.apk") f.delete()
            }
            val finalFile = File(dir, "rachels-english-v${release.version}.apk")
            if (finalFile.exists() && release.sha256.isNotBlank() && sha256OfFile(finalFile).equals(release.sha256, ignoreCase = true)) {
                onProgress(finalFile.length(), finalFile.length())
                return@runCatching finalFile
            }
            val partFile = File(dir, "rachels-english-v${release.version}.apk.part")
            val conn = (URL(release.downloadUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 12_000
                readTimeout = 25_000
                setRequestProperty("User-Agent", "RachelsEnglish-Android/${BuildConfig.VERSION_NAME}")
            }
            try {
                if (conn.responseCode !in 200..299) {
                    error("下载失败（HTTP ${conn.responseCode}）")
                }
                val total = conn.contentLengthLong.takeIf { it > 0L } ?: release.sizeBytes
                val md = MessageDigest.getInstance("SHA-256")
                var downloaded = 0L
                var lastReportMs = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buf = ByteArray(16 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            output.write(buf, 0, n)
                            md.update(buf, 0, n)
                            downloaded += n
                            val now = System.currentTimeMillis()
                            if (now - lastReportMs >= 120L || downloaded == total) {
                                lastReportMs = now
                                onProgress(downloaded, total)
                            }
                        }
                    }
                }
                val actualSha = md.digest().joinToString("") { "%02x".format(it) }
                if (release.sha256.isNotBlank() && !actualSha.equals(release.sha256, ignoreCase = true)) {
                    partFile.delete()
                    error("安装包校验未通过，请重试")
                }
                if (finalFile.exists()) finalFile.delete()
                if (!partFile.renameTo(finalFile)) {
                    partFile.copyTo(finalFile, overwrite = true)
                    partFile.delete()
                }
                finalFile
            } finally {
                conn.disconnect()
            }
        }
    }

    /**
     * Hands the verified APK to Android's native system installer.
     * Returns true if the installer opened, or false if the user was routed to grant
     * the one-time "install unknown apps" permission first.
     */
    fun launchInstall(context: Context, apkFile: File): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            val permIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(permIntent)
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
        return true
    }

    private fun sha256OfFile(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
