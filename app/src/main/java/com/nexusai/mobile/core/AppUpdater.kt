package com.nexusai.mobile.core

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.nexusai.mobile.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Checks GitHub Releases (Ayush-0915/Nexus-AI-Mobile) directly and downloads + installs
 * updated APKs inside the app via Android FileProvider (with optional SHA-256 verification).
 */
object AppUpdater {
    const val REPO = "Ayush-0915/Nexus-AI-Mobile"
    const val RELEASES_URL = "https://github.com/$REPO/releases"
    private const val LATEST_API = "https://api.github.com/repos/$REPO/releases/latest"
    private const val ALL_API = "https://api.github.com/repos/$REPO/releases?per_page=1"

    private val http = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    data class UpdateInfo(
        val tag: String,
        val notes: String,
        val apkUrl: String,
        val apkName: String,
        val apkSize: Long,
        val shaUrl: String?,
        val releasePageUrl: String,
        val updatedAtMs: Long,
        val isNewer: Boolean
    )

    suspend fun checkForUpdate(context: Context): Result<UpdateInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val json = fetchReleaseJson(LATEST_API) ?: fetchReleaseJson(ALL_API)
                ?: error("No release found on GitHub.")

            val tag = json.optString("tag_name", "v0.1.0")
            val notes = json.optString("body", "").take(400).trim()
            val pageUrl = json.optString("html_url", RELEASES_URL)
            val assets = json.optJSONArray("assets") ?: JSONArray()

            var apkUrl = ""
            var apkName = ""
            var apkSize = 0L
            var updatedAtMs = 0L
            var shaUrl: String? = null

            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val name = a.optString("name", "")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    apkUrl = a.optString("browser_download_url", "")
                    apkName = name
                    apkSize = a.optLong("size", 0L)
                    val upd = a.optString("updated_at", "")
                    updatedAtMs = runCatching { Instant.parse(upd).toEpochMilli() }.getOrDefault(0L)
                } else if (name.equals("SHA256.txt", ignoreCase = true)) {
                    shaUrl = a.optString("browser_download_url", "").takeIf { it.isNotBlank() }
                }
            }
            require(apkUrl.isNotBlank()) { "No APK file found in release $tag." }

            val currentVersion = BuildConfig.VERSION_NAME
            val installedAtMs = runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
            }.getOrDefault(0L)

            val versionNewer = compareVersions(tag.removePrefix("v"), currentVersion.removePrefix("v")) > 0
            // Also detect in-place APK updates pushed onto the same release tag (e.g. updated v0.1.0)
            val rebuiltNewer = updatedAtMs > 0L && installedAtMs > 0L && updatedAtMs > installedAtMs + 60_000L

            UpdateInfo(
                tag = tag,
                notes = notes,
                apkUrl = apkUrl,
                apkName = apkName,
                apkSize = apkSize,
                shaUrl = shaUrl,
                releasePageUrl = pageUrl,
                updatedAtMs = updatedAtMs,
                isNewer = versionNewer || rebuiltNewer
            )
        }
    }

    suspend fun downloadAndInstall(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val apkFile = File(dir, "nexus-update.apk")
            if (apkFile.exists()) apkFile.delete()

            val req = Request.Builder().url(info.apkUrl).header("User-Agent", "NexusAI-Mobile").build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("Download failed (HTTP ${resp.code}).")
                val body = resp.body ?: error("Empty download response.")
                val total = if (info.apkSize > 0) info.apkSize else body.contentLength()
                var got = 0L
                var lastPct = -1
                val buf = ByteArray(16 * 1024)
                body.byteStream().use { input ->
                    apkFile.outputStream().use { out ->
                        while (true) {
                            val n = input.read(buf)
                            if (n <= 0) break
                            out.write(buf, 0, n)
                            got += n
                            if (total > 0) {
                                val pct = ((got * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct && (pct == 100 || pct - lastPct >= 2)) {
                                    lastPct = pct
                                    withContext(Dispatchers.Main) { onProgress(pct) }
                                }
                            }
                        }
                    }
                }
            }

            // Optional SHA-256 verification when SHA256.txt is published beside the APK
            info.shaUrl?.let { shaUrl ->
                val expected = runCatching {
                    val sReq = Request.Builder().url(shaUrl).header("User-Agent", "NexusAI-Mobile").build()
                    http.newCall(sReq).execute().use { r ->
                        if (r.isSuccessful) r.body?.string()?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.lowercase() else null
                    }
                }.getOrNull()
                if (!expected.isNullOrBlank() && expected.length == 64) {
                    val actual = sha256(apkFile)
                    if (actual != expected) {
                        apkFile.delete()
                        error("Checksum mismatch! Download aborted for safety.")
                    }
                }
            }

            withContext(Dispatchers.Main) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
                    val perm = Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:${context.packageName}")
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(perm)
                    "Allow 'Install unknown apps' for Nexus AI, then tap Install Update again."
                } else {
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apkFile)
                    val install = Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(install)
                    "Opening installer for ${info.tag}…"
                }
            }
        }
    }

    private fun fetchReleaseJson(url: String): JSONObject? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "NexusAI-Mobile")
            .header("Accept", "application/vnd.github+json")
            .build()
        return http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val raw = resp.body?.string()?.trim().orEmpty()
            if (raw.startsWith("[")) {
                val arr = JSONArray(raw)
                if (arr.length() > 0) arr.getJSONObject(0) else null
            } else if (raw.startsWith("{")) {
                JSONObject(raw)
            } else null
        }
    }

    private fun sha256(file: File): String {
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

    private fun compareVersions(a: String, b: String): Int {
        val pa = a.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val pb = b.split(".").map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }
}
