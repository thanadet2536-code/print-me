// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import io.printme.app.BuildConfig
import io.printme.canonbjl.VersionComparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * GitHub Releases self-updater (github flavor only).
 * Checks https://api.github.com/repos/<owner>/<repo>/releases/latest (falling back to
 * /releases?per_page=5 when /releases/latest returns 404), enforces a single strict `-github.apk`
 * release asset with mandatory `.sha256` / `SHA256SUMS.txt` verification, downloads the APK to
 * `cacheDir/updates/`, and verifies package ID, versionCode, and signing certificate before install.
 */
object AppUpdater {
    val isSupported: Boolean = BuildConfig.SELF_UPDATE_ENABLED

    val GITHUB_APK_ASSET_REGEX = Regex(
        "^print-me-v[0-9]+\\.[0-9]+\\.[0-9]+(?:-[0-9A-Za-z.]+)?-github\\.apk$",
        RegexOption.IGNORE_CASE,
    )
    private val REPO_PATTERN = Regex("^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$")
    private val SHA256_HEX_PATTERN = Regex("^[0-9a-fA-F]{64}$")

    fun isEligibleGithubReleaseApkName(name: String): Boolean {
        val trimmed = name.trim()
        if (!GITHUB_APK_ASSET_REGEX.matches(trimmed)) return false
        val lower = trimmed.lowercase()
        return !lower.contains("-debug") &&
            !lower.contains("-unsigned") &&
            !lower.contains("-offline")
    }

    private data class ApkAssetCandidate(
        val name: String,
        val url: String,
        val sizeBytes: Long,
    )

    suspend fun checkLatestRelease(
        ownerRepo: String,
        currentVersion: String,
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val repo = ownerRepo.trim().removePrefix("https://github.com/").trim('/')
        if (!REPO_PATTERN.matches(repo)) {
            return@withContext UpdateCheckResult.Error("กรุณากรอกชื่อ GitHub Repo ในรูปแบบ owner/repo (เช่น user/print-me)")
        }

        try {
            val latestUrl = "https://api.github.com/repos/$repo/releases/latest"
            val (latestCode, latestBody) = httpGetText(latestUrl)

            val json: JSONObject = when {
                latestCode in 200..299 && !latestBody.isNullOrBlank() -> JSONObject(latestBody)
                latestCode == 404 -> {
                    val listUrl = "https://api.github.com/repos/$repo/releases?per_page=5"
                    val (listCode, listBody) = httpGetText(listUrl)
                    if (listCode == 404) {
                        return@withContext UpdateCheckResult.Error("ยังไม่พบ Release บน GitHub ($repo)")
                    }
                    if (listCode !in 200..299 || listBody.isNullOrBlank()) {
                        return@withContext UpdateCheckResult.Error("เชื่อมต่อ GitHub ไม่สำเร็จ (HTTP $listCode)")
                    }
                    findFirstReleaseWithApk(JSONArray(listBody))
                        ?: return@withContext UpdateCheckResult.Error("ยังไม่พบ Release ที่มีไฟล์ APK รุ่น GitHub ที่ถูกต้อง ($repo)")
                }
                else -> {
                    return@withContext UpdateCheckResult.Error("เชื่อมต่อ GitHub ไม่สำเร็จ (HTTP $latestCode)")
                }
            }

            val tagName = json.optString("tag_name").trim()
            val title = json.optString("name").ifBlank { tagName }
            val notes = json.optString("body").ifBlank { "ไม่มีรายละเอียดการอัปเดต" }
            val htmlUrl = json.optString("html_url")
            val publishedAt = json.optString("published_at", "")
            val assets = json.optJSONArray("assets")

            val matchingApks = mutableListOf<ApkAssetCandidate>()
            val shaUrls = mutableMapOf<String, String>()
            var sha256SumsUrl: String? = null

            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.getJSONObject(i)
                    val name = asset.optString("name").trim()
                    val dlUrl = asset.optString("browser_download_url").trim()
                    val size = asset.optLong("size", 0L)
                    when {
                        name.equals("SHA256SUMS.txt", ignoreCase = true) ||
                            name.equals("SHA256SUMS", ignoreCase = true) -> {
                            if (dlUrl.isNotBlank()) sha256SumsUrl = dlUrl
                        }
                        name.endsWith(".apk.sha256", ignoreCase = true) -> {
                            val apkBaseName = name.dropLast(".sha256".length)
                            if (dlUrl.isNotBlank()) shaUrls[apkBaseName] = dlUrl
                        }
                        isEligibleGithubReleaseApkName(name) -> {
                            matchingApks.add(ApkAssetCandidate(name = name, url = dlUrl, sizeBytes = size))
                        }
                    }
                }
            }

            if (matchingApks.isEmpty()) {
                return@withContext UpdateCheckResult.Error(
                    "พบ Release $tagName แต่ไม่พบไฟล์ APK รุ่น GitHub ที่ถูกต้อง (ต้องชื่อ print-me-vX.Y.Z-github.apk)",
                )
            }
            if (matchingApks.size > 1) {
                return@withContext UpdateCheckResult.Error(
                    "พบไฟล์ APK รุ่น GitHub มากกว่า 1 ไฟล์ใน Release $tagName ยกเลิกการอัปเดตเพื่อความปลอดภัย",
                )
            }

            val chosen = matchingApks.single()
            if (!chosen.url.startsWith("https://")) {
                return@withContext UpdateCheckResult.Error("ลิงก์ดาวน์โหลด APK ต้องเป็น HTTPS เท่านั้น")
            }

            val shaUrl = shaUrls.entries.firstOrNull { it.key.equals(chosen.name, ignoreCase = true) }?.value
                ?: sha256SumsUrl
            if (shaUrl.isNullOrBlank()) {
                return@withContext UpdateCheckResult.Error(
                    "Release $tagName ไม่มีไฟล์ตรวจสอบ SHA-256 (.sha256 หรือ SHA256SUMS.txt) ยกเลิกเพื่อความปลอดภัย",
                )
            }
            if (!shaUrl.startsWith("https://")) {
                return@withContext UpdateCheckResult.Error("ลิงก์ไฟล์ SHA-256 ต้องเป็น HTTPS เท่านั้น")
            }

            val cleanCurrent = stripVersionSuffixes(currentVersion)
            if (VersionComparator.isNewer(tagName, cleanCurrent)) {
                UpdateCheckResult.UpdateAvailable(
                    ReleaseInfo(
                        tagName = tagName,
                        title = title,
                        notes = notes,
                        apkUrl = chosen.url,
                        apkName = chosen.name,
                        sha256Url = shaUrl,
                        htmlUrl = htmlUrl,
                        apkSizeBytes = chosen.sizeBytes,
                        publishedAt = publishedAt,
                    ),
                )
            } else {
                UpdateCheckResult.UpToDate(tagName.ifBlank { cleanCurrent })
            }
        } catch (e: Exception) {
            UpdateCheckResult.Error("เช็กอัปเดตไม่สำเร็จ: ${e.message ?: e.javaClass.simpleName}")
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
        if (!isEligibleGithubReleaseApkName(release.apkName)) {
            return@withContext UpdateInstallResult.Error("ชื่อไฟล์ APK ไม่ตรงตามมาตรฐานรุ่น GitHub Release ยกเลิกการติดตั้งเพื่อความปลอดภัย")
        }
        val shaUrl = release.sha256Url
        if (shaUrl.isNullOrBlank()) {
            return@withContext UpdateInstallResult.Error("ไม่พบไฟล์ตรวจสอบ SHA-256 สำหรับอัปเดตนี้ ยกเลิกการติดตั้งเพื่อความปลอดภัย")
        }
        if (!shaUrl.startsWith("https://")) {
            return@withContext UpdateInstallResult.Error("ลิงก์ไฟล์ SHA-256 ต้องเป็น HTTPS เท่านั้น")
        }

        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Remove stale APK files first
        updatesDir.listFiles()?.forEach { it.delete() }
        val safeFileName = File(release.apkName).name.ifBlank { "print-me-update.apk" }
        val targetApk = File(updatesDir, safeFileName)

        try {
            val expectedSha = fetchExpectedSha256(shaUrl, safeFileName)
                ?: return@withContext UpdateInstallResult.Error("ไม่สามารถโหลดค่าตรวจสอบ SHA-256 จาก GitHub ได้ ยกเลิกการติดตั้งเพื่อความปลอดภัย")

            downloadFile(release.apkUrl, targetApk, onProgress)

            val actualSha = sha256Hex(targetApk)
            if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                targetApk.delete()
                return@withContext UpdateInstallResult.Error("SHA-256 ไม่ตรงกับไฟล์ต้นฉบับบน GitHub ยกเลิกการติดตั้งเพื่อความปลอดภัย")
            }

            val verifyError = verifyApkArchiveBeforeInstall(context, targetApk)
            if (verifyError != null) {
                targetApk.delete()
                return@withContext UpdateInstallResult.Error(verifyError)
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

    private fun verifyApkArchiveBeforeInstall(context: Context, targetApk: File): String? {
        val pm = context.packageManager
        val installedInfo = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
            }
        } catch (e: Exception) {
            return "ไม่สามารถตรวจสอบข้อมูลแอปที่ติดตั้งอยู่ได้ (${e.message ?: e.javaClass.simpleName})"
        }

        val archiveInfo = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageArchiveInfo(
                    targetApk.absolutePath,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
                )
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(targetApk.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageArchiveInfo(targetApk.absolutePath, PackageManager.GET_SIGNATURES)
            }
        } catch (_: Exception) {
            null
        } ?: return "ไม่สามารถอ่านข้อมูลไฟล์ APK ที่ดาวน์โหลดได้ ยกเลิกการติดตั้งเพื่อความปลอดภัย"

        if (archiveInfo.packageName != context.packageName) {
            return "Package ID ของไฟล์อัปเดต (${archiveInfo.packageName}) ไม่ตรงกับแอปนี้ (${context.packageName})"
        }

        val installedVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            installedInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            installedInfo.versionCode.toLong()
        }
        val archiveVersionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            archiveInfo.longVersionCode
        } else {
            @Suppress("DEPRECATION")
            archiveInfo.versionCode.toLong()
        }
        if (archiveVersionCode <= installedVersionCode) {
            return "เวอร์ชันของไฟล์อัปเดต (versionCode=$archiveVersionCode) ไม่ได้ใหม่กว่าเวอร์ชันที่ติดตั้งอยู่ ($installedVersionCode)"
        }

        val installedCerts = extractSigningCertSha256Set(installedInfo)
        val archiveCerts = extractSigningCertSha256Set(archiveInfo)
        if (installedCerts.isEmpty() || archiveCerts.isEmpty() || archiveCerts != installedCerts) {
            return "ลายเซ็นดิจิทัล (Signing Certificate) ของไฟล์ APK ไม่ตรงกับแอปที่ติดตั้งอยู่ ยกเลิกการติดตั้งเพื่อความปลอดภัย"
        }

        return null
    }

    private fun extractSigningCertSha256Set(pkgInfo: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = pkgInfo.signingInfo ?: return emptySet()
            if (signingInfo.hasMultipleSigners()) {
                signingInfo.apkContentsSigners
            } else {
                signingInfo.apkContentsSigners ?: signingInfo.signingCertificateHistory
            }
        } else {
            @Suppress("DEPRECATION")
            pkgInfo.signatures
        } ?: return emptySet()

        val digest = MessageDigest.getInstance("SHA-256")
        return signatures.map { sig ->
            digest.reset()
            digest.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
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

    private fun stripVersionSuffixes(version: String): String {
        var cleaned = version.trim()
        val suffixes = listOf("-debug", "-github", "-offline")
        var changed = true
        while (changed) {
            changed = false
            for (suffix in suffixes) {
                if (cleaned.endsWith(suffix, ignoreCase = true)) {
                    cleaned = cleaned.dropLast(suffix.length)
                    changed = true
                }
            }
        }
        return cleaned
    }

    private fun httpGetText(urlStr: String): Pair<Int, String?> {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 15000
                readTimeout = 15000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "PrintMe-Android-Updater")
            }
            val code = conn.responseCode
            val body = if (code in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
            code to body
        } finally {
            conn?.disconnect()
        }
    }

    private fun findFirstReleaseWithApk(releases: JSONArray): JSONObject? {
        for (i in 0 until releases.length()) {
            val rel = releases.optJSONObject(i) ?: continue
            if (rel.optBoolean("draft", false)) continue
            val assets = rel.optJSONArray("assets") ?: continue
            for (j in 0 until assets.length()) {
                val asset = assets.optJSONObject(j) ?: continue
                if (isEligibleGithubReleaseApkName(asset.optString("name"))) {
                    return rel
                }
            }
        }
        return null
    }

    private fun fetchExpectedSha256(urlStr: String, apkName: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("User-Agent", "PrintMe-Android-Updater")
            }
            if (conn.responseCode in 200..299) {
                val text = conn.inputStream.bufferedReader().use { it.readText() }
                parseExpectedSha256(text, apkName)
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun parseExpectedSha256(text: String, apkName: String): String? {
        val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.isEmpty()) return null
        for (line in lines) {
            val parts = line.split(Regex("\\s+"))
            if (parts.size >= 2 && SHA256_HEX_PATTERN.matches(parts[0])) {
                val fileToken = parts.drop(1).joinToString(" ").trimStart('*')
                val baseName = fileToken.substringAfterLast('/')
                if (baseName.equals(apkName, ignoreCase = true) || fileToken.equals(apkName, ignoreCase = true)) {
                    return parts[0]
                }
            }
        }
        if (lines.size == 1) {
            val firstToken = lines[0].split(Regex("\\s+")).firstOrNull()
            if (firstToken != null && SHA256_HEX_PATTERN.matches(firstToken)) {
                return firstToken
            }
        }
        return null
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
