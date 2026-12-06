// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.update

data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
    val sha256Url: String?,
    val htmlUrl: String,
    val apkSizeBytes: Long = 0L,
    val publishedAt: String = "",
)

sealed interface UpdateCheckResult {
    data class UpdateAvailable(val release: ReleaseInfo) : UpdateCheckResult
    data class UpToDate(val latestTag: String) : UpdateCheckResult
    data class Error(val message: String) : UpdateCheckResult
}

sealed interface UpdateInstallResult {
    data object InstallerLaunched : UpdateInstallResult
    data object NeedsInstallPermission : UpdateInstallResult
    data class Error(val message: String) : UpdateInstallResult
}
