// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.printme.app.BuildConfig
import io.printme.app.UpdateUiState
import io.printme.app.update.AppUpdater
import io.printme.app.update.ReleaseInfo
import java.util.Locale

@Composable
fun UpdateDialog(
    initialRepo: String,
    uiState: UpdateUiState,
    availableBadge: ReleaseInfo? = null,
    autoCheckUpdates: Boolean = true,
    onToggleAutoCheck: (Boolean) -> Unit = {},
    onCheck: (String) -> Unit,
    onInstall: (ReleaseInfo) -> Unit,
    onOpenInstallPermission: () -> Unit,
    onDismiss: () -> Unit,
) {
    var repoText by remember(initialRepo) { mutableStateOf(initialRepo) }
    val displayState = if (uiState is UpdateUiState.Idle && availableBadge != null) {
        UpdateUiState.Available(availableBadge)
    } else {
        uiState
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (AppUpdater.isSupported) "อัปเดต PrintMe จาก GitHub" else "วิธีอัปเดตเวอร์ชัน Offline")
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "เวอร์ชันที่ติดตั้งอยู่: v${BuildConfig.VERSION_NAME}",
                    style = MaterialTheme.typography.bodyMedium,
                )

                if (!AppUpdater.isSupported) {
                    Text(
                        "คุณกำลังใช้ APK รุ่น Offline ซึ่งตัดสิทธิ์อินเทอร์เน็ตออก 100% เพื่อความปลอดภัยสูงสุด\n\n" +
                            "หากต้องการปุ่มกดอัปเดตในตัวแอป ให้ติดตั้งไฟล์รุ่น `github` (print-me-...-github.apk) " +
                            "หรือติดตั้งผ่านแอป Obtainium แล้วใส่ลิงก์ GitHub Repo ของคุณเพื่อเช็กอัปเดตได้ทันทีโดยตัวแอปหลักไม่ต้องขอสิทธิ์เน็ต",
                        style = MaterialTheme.typography.bodySmall,
                    )
                } else {
                    Text(
                        "กรอก GitHub Repository ของคุณ (รูปแบบ owner/repo) ระบบจะเช็ก GitHub Releases ล่าสุด ตรวจ SHA-256 และกดติดตั้งทับได้เลย",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = repoText,
                        onValueChange = { repoText = it },
                        label = { Text("GitHub Repo (owner/repo)") },
                        placeholder = { Text("เช่น username/print-me") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                        ) {
                            Text("เช็กอัปเดตอัตโนมัติทุก 12 ชม.", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                "ตรวจแจ้งเตือนเวอร์ชันใหม่เมื่อเปิดแอป",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = autoCheckUpdates,
                            onCheckedChange = onToggleAutoCheck,
                        )
                    }

                    HorizontalDivider()

                    when (displayState) {
                        UpdateUiState.Idle -> Unit
                        UpdateUiState.Checking -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text("กำลังเช็กเวอร์ชันล่าสุดบน GitHub...", style = MaterialTheme.typography.bodySmall)
                        }
                        is UpdateUiState.UpToDate -> {
                            Text(
                                "ใช้งานเวอร์ชันล่าสุดแล้ว (${displayState.latestTag})",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                        is UpdateUiState.Available -> {
                            val release = displayState.release
                            val sizeLabel = formatApkSize(release.apkSizeBytes)
                            val dateLabel = release.publishedAt.take(10).takeIf { it.isNotBlank() }
                            val metaParts = listOfNotNull(
                                sizeLabel.takeIf { it.isNotBlank() }?.let { "ขนาด $it" },
                                dateLabel?.let { "เผยแพร่ $it" },
                            )
                            Text(
                                "พบเวอร์ชันใหม่: ${release.tagName} (${release.apkName})",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            if (metaParts.isNotEmpty()) {
                                Text(
                                    metaParts.joinToString(" • "),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                if (release.sha256Url != null) {
                                    "ความปลอดภัย: มีไฟล์ตรวจสอบ SHA-256 บน GitHub Release ระบบจะตรวจ hash ก่อนติดตั้ง"
                                } else {
                                    "หมายเหตุ: Release นี้ไม่พบไฟล์ .sha256 / SHA256SUMS.txt แนบมาด้วย"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (release.sha256Url != null) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(release.notes, style = MaterialTheme.typography.bodySmall)
                            Button(
                                onClick = { onInstall(release) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("ดาวน์โหลดและติดตั้ง ${release.tagName}")
                            }
                        }
                        is UpdateUiState.Downloading -> {
                            Text(
                                "กำลังดาวน์โหลด ${displayState.release.apkName} (${displayState.progress}%)",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            LinearProgressIndicator(
                                progress = { displayState.progress / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        is UpdateUiState.NeedsPermission -> {
                            Text(
                                "Android ต้องการสิทธิ์ 'ติดตั้งแอปจากแหล่งที่ไม่รู้จัก' สำหรับ PrintMe ก่อนติดตั้งอัปเดต",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                            OutlinedButton(
                                onClick = onOpenInstallPermission,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("เปิดหน้าตั้งค่าอนุญาตการติดตั้ง")
                            }
                            Button(
                                onClick = { onInstall(displayState.release) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("อนุญาตแล้ว — ลองติดตั้งอีกครั้ง")
                            }
                        }
                        is UpdateUiState.Message -> {
                            Text(
                                displayState.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (displayState.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (AppUpdater.isSupported) {
                TextButton(
                    onClick = { onCheck(repoText) },
                    enabled = displayState !is UpdateUiState.Checking && displayState !is UpdateUiState.Downloading,
                ) {
                    Text("เช็กอัปเดต")
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ปิด")
            }
        },
    )
}

private fun formatApkSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.2f MB", mb)
}
