// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.printme.app.BuildConfig
import io.printme.app.UpdateUiState
import io.printme.app.update.AppUpdater

@Composable
fun UpdateDialog(
    initialRepo: String,
    uiState: UpdateUiState,
    onCheck: (String) -> Unit,
    onInstall: (io.printme.app.update.ReleaseInfo) -> Unit,
    onOpenInstallPermission: () -> Unit,
    onDismiss: () -> Unit,
) {
    var repoText by remember(initialRepo) { mutableStateOf(initialRepo) }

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

                    when (uiState) {
                        UpdateUiState.Idle -> Unit
                        UpdateUiState.Checking -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text("กำลังเช็กเวอร์ชันล่าสุดบน GitHub...", style = MaterialTheme.typography.bodySmall)
                        }
                        is UpdateUiState.UpToDate -> {
                            Text(
                                "ใช้งานเวอร์ชันล่าสุดแล้ว (${uiState.latestTag})",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.secondary,
                            )
                        }
                        is UpdateUiState.Available -> {
                            Text(
                                "พบเวอร์ชันใหม่: ${uiState.release.tagName} (${uiState.release.apkName})",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            Text(uiState.release.notes, style = MaterialTheme.typography.bodySmall)
                            Button(
                                onClick = { onInstall(uiState.release) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("ดาวน์โหลดและติดตั้ง ${uiState.release.tagName}")
                            }
                        }
                        is UpdateUiState.Downloading -> {
                            Text(
                                "กำลังดาวน์โหลด ${uiState.release.apkName} (${uiState.progress}%)",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            LinearProgressIndicator(
                                progress = { uiState.progress / 100f },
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
                                onClick = { onInstall(uiState.release) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("อนุญาตแล้ว — ลองติดตั้งอีกครั้ง")
                            }
                        }
                        is UpdateUiState.Message -> {
                            Text(
                                uiState.text,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (uiState.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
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
                    enabled = uiState !is UpdateUiState.Checking && uiState !is UpdateUiState.Downloading,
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
