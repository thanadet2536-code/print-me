// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import io.printme.canonbjl.VersionComparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * GitHub Releases self-updater (github flavor only).
 * Checks https://api.github.com/repos/<owner>/<repo>/releases/latest, verifies optional .sha256,
 * downloads the APK to cacheDir/updates/, and triggers Android package installation.
 */
object AppUpdater {
    const val isSupported: Boolean = true
    private val REPO_PATTERN = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")

    suspend fun checkLatestRelease(
        ownerRepo: String,
        currentVersion: String,
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val repo = ownerRepo.trim().removePrefix("https://github.com/").trim('/')
        if (!REPO_PATTERN.matches(repo)) {
            return@withContext UpdateCheckResult.Error("กรุณากรอกชื่อ GitHub Repo ในรูปแบบ owner/repo (เช่น user/print-me)")
        }

        val apiUrl = "https://api.github.com/repos/$repo/releases/latest"
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15000
                readTimeout = 15000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "PrintMe-Android-Updater")
            }
            val code = conn.responseCode
            if (code == 404) {
                return@withContext UpdateCheckResult.Error("ยังไม่พบ Release บน GitHub ($repo)")
            }
            if (code !in 200..299) {
                return@withContext UpdateCheckResult.Error("เชื่อมต่อ GitHub ไม่สำเร็จ (HTTP $code)")
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tagName = json.optString("tag_name").trim()
            val title = json.optString("name").ifBlank { tagName }
            val notes = json.optString("body").ifBlank { "ไม่มีรายละเอียดการอัปเดต" }
            val htmlUrl = json.optString("html_url")
            val assets = json.optJSONArray("assets")

            var bestApkUrl: String? = null
            var bestApkName: String? = null
            var fallbackApkUrl: String? = null
            var fallbackApkName: String? = null
            val shaUrls = mutableMapOf<String, String>()

            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name")
                    val dlUrl = asset.optString("browser_download_url")
                    when {
                        name.endsWith(".apk.sha256", ignoreCase = true) -> {
                            shaUrls[name.removeSuffix(".sha256")] = dlUrl
                        }
                        name.endsWith(".apk", ignoreCase = true) -> {
                            if (name.contains("github", ignoreCase = true) && !name.contains("unsigned", ignoreCase = true)) {
                                bestApkUrl = dlUrl
                                bestApkName = name
                            } else if (name.contains("github", ignoreCase = true) && bestApkUrl == null) {
                                bestApkUrl = dlUrl
                                bestApkName = name
                            } else if (fallbackApkUrl == null) {
                                fallbackApkUrl = dlUrl
                                fallbackApkName = name
                            }
                        }
                    }
                }
            }

            val chosenUrl = bestApkUrl ?: fallbackApkUrl
            val chosenName = bestApkName ?: fallbackApkName
            if (chosenUrl == null || chosenName == null) {
                return@withContext UpdateCheckResult.Error("พบ Release $tagName แต่ยังไม่มีไฟล์ .apk แนบอยู่")
            }

            val shaUrl = shaUrls[chosenName]
            val cleanCurrent = currentVersion.removeSuffix("-github").removeSuffix("-debug")
            if (VersionComparator.isNewer(tagName, cleanCurrent)) {
                UpdateCheckResult.UpdateAvailable(
                    ReleaseInfo(
                        tagName = tagName,
                        title = title,
                        notes = notes,
                        apkUrl = chosenUrl,
                        apkName = chosenName,
                        sha256Url = shaUrl,
                        htmlUrl = htmlUrl,
                    ),
                )
            } else {
                UpdateCheckResult.UpToDate(tagName.ifBlank { cleanCurrent })
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error("เช็กอัปเดตไม่สำเร็จ: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            conn?.disconnect()
        }
    }

    suspend fun downloadAndInstall(
        context: Context,
        release: ReleaseInfo,
        onProgress: (Int) -> Unit,
    ): UpdateInstallResult = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            return@withContext UpdateInstallResult.NeedsInstallPermission
        }
        if (!release.apkUrl.startsWith("https://")) {
            return@withContext UpdateInstallResult.Error("ลิงก์ดาวน์โหลดต้องเป็น HTTPS เท่านั้น")
        }
        val shaUrl = release.sha256Url
        if (shaUrl != null && !shaUrl.startsWith("https://")) {
            return@withContext UpdateInstallResult.Error("ลิงก์ไฟล์ SHA-256 ต้องเป็น HTTPS เท่านั้น")
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Remove stale APK files first
        updatesDir.listFiles()?.forEach { it.delete() }
        val safeFileName = File(release.apkName).name.ifBlank { "print-me-update.apk" }
        val targetApk = File(updatesDir, safeFileName)

        try {
            val expectedSha = if (shaUrl != null) {
                fetchExpectedSha256(shaUrl)
                    ?: return@withContext UpdateInstallResult.Error("ไม่สามารถโหลดค่าตรวจสอบ SHA-256 จาก GitHub ได้ ยกเลิกการติดตั้งเพื่อความปลอดภัย")
            } else {
                null
            }

            downloadFile(release.apkUrl, targetApk, onProgress)

            if (expectedSha != null) {
                val actualSha = sha256Hex(targetApk)
                if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                    targetApk.delete()
                    return@withContext UpdateInstallResult.Error("SHA-256 ไม่ตรงกับไฟล์ต้นฉบับบน GitHub ยกเลิกการติดตั้งเพื่อความปลอดภัย")
                }
            }

            val apkUri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.updater.fileprovider",
                targetApk,
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(installIntent)
            UpdateInstallResult.InstallerLaunched
        } catch (e: Exception) {
            targetApk.delete()
            UpdateInstallResult.Error("ดาวน์โหลดหรือติดตั้งล้มเหลว: ${e.message ?: e.javaClass.simpleName}")
        }
    }

    fun openUnknownSourcesSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:${context.packageName}")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    private fun fetchExpectedSha256(urlStr: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("User-Agent", "PrintMe-Android-Updater")
            }
            if (conn.responseCode in 200..299) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }.trim()
                text.split(Regex("\\s+")).firstOrNull()?.takeIf { it.length == 64 }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun downloadFile(urlStr: String, dst: File, onProgress: (Int) -> Unit) {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15000
                readTimeout = 30000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "PrintMe-Android-Updater")
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            val total = conn.contentLengthLong
            var downloaded = 0L
            val buf = ByteArray(16384)
            conn.inputStream.use { input ->
                FileOutputStream(dst).use { out ->
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        out.write(buf, 0, n)
                        downloaded += n
                        if (total > 0) {
                            onProgress(((downloaded * 100) / total).toInt().coerceIn(0, 100))
                        }
                    }
                }
            }
            onProgress(100)
        } finally {
            conn?.disconnect()
        }
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(16384)
        file.inputStream().use { input ->
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
