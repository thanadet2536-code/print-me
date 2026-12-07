// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.update

import android.content.Context

/**
 * Offline flavor stub: zero network permissions, zero self-update network calls.
 * Users on the offline APK can use Obtainium or F-Droid for updates.
 */
object AppUpdater {
    val isSupported: Boolean = io.printme.app.BuildConfig.SELF_UPDATE_ENABLED

    suspend fun checkLatestRelease(ownerRepo: String, currentVersion: String): UpdateCheckResult =
        UpdateCheckResult.Error("เวอร์ชัน Offline ไม่ขอสิทธิ์อินเทอร์เน็ต — ใช้ Obtainium เพื่ออัปเดตอัตโนมัติ")

    suspend fun downloadAndInstall(
        context: Context,
        release: ReleaseInfo,
        onProgress: (Int) -> Unit,
    ): UpdateInstallResult =
        UpdateInstallResult.Error("เวอร์ชัน Offline ไม่รองรับการดาวน์โหลดในตัว")

    fun openUnknownSourcesSettings(context: Context) {}
}
