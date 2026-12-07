// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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
    var repoText by rememberSaveable(initialRepo) { mutableStateOf(initialRepo) }
    var showSourceSettings by rememberSaveable { mutableStateOf(false) }
    val online = BuildConfig.SELF_UPDATE_ENABLED && AppUpdater.isSupported
    val busy = uiState is UpdateUiState.Checking || uiState is UpdateUiState.Downloading
    val repoChanged = repoText.trim() != initialRepo.trim()
    val canCheck = !busy && repoText.isNotBlank()
    val displayState = when {
        repoChanged && !busy -> UpdateUiState.Idle
        uiState is UpdateUiState.Idle && availableBadge != null -> UpdateUiState.Available(availableBadge)
        else -> uiState
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.SystemUpdate, contentDescription = null) },
        title = { Text(if (online) "อัปเดต PrintMe" else "อัปเดต PrintMe รุ่นออฟไลน์") },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    "ติดตั้งอยู่ v" + BuildConfig.VERSION_NAME,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (online) {
                    UpdateResult(
                        state = displayState,
                        repoChanged = repoChanged,
                        onInstall = onInstall,
                        onOpenInstallPermission = onOpenInstallPermission,
                    )
                    TextButton(
                        onClick = { showSourceSettings = !showSourceSettings },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text(if (showSourceSettings) "ซ่อนการตั้งค่าแหล่งอัปเดต" else "ตั้งค่าแหล่งอัปเดต")
                    }
                    if (showSourceSettings) {
                        OutlinedTextField(
                            value = repoText,
                            onValueChange = { repoText = it },
                            enabled = !busy,
                            label = { Text("แหล่งอัปเดตบน GitHub") },
                            supportingText = { Text("ใช้ชื่อ owner/repo หรือลิงก์ GitHub") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                            keyboardActions = KeyboardActions(onDone = { if (canCheck) onCheck(repoText) }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        SettingsToggleRow(
                            title = "ตรวจสอบอัปเดตอัตโนมัติ",
                            description = "เมื่อเปิดแอป โดยเว้นอย่างน้อย 12 ชั่วโมงระหว่างการตรวจแต่ละครั้ง",
                            checked = autoCheckUpdates,
                            onCheckedChange = onToggleAutoCheck,
                        )
                    }
                } else {
                    Text(
                        "ดาวน์โหลดไฟล์รุ่นใหม่ที่ลงท้ายด้วย -offline.apk จากหน้า GitHub Releases แล้วเปิดไฟล์เพื่อติดตั้งทับแอปเดิม",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "หากต้องการให้แอปอื่นช่วยแจ้งเตือนเมื่อมีรุ่นใหม่ ให้เพิ่มลิงก์ GitHub ของ PrintMe ใน Obtainium",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            if (online) {
                TextButton(onClick = { onCheck(repoText) }, enabled = canCheck) {
                    Text("ตรวจสอบอัปเดต")
                }
            } else {
                TextButton(onClick = onDismiss) { Text("ปิด") }
            }
        },
        dismissButton = if (online) {
            { TextButton(onClick = onDismiss) { Text("ปิด") } }
        } else {
            null
        },
    )
}

@Composable
private fun UpdateResult(
    state: UpdateUiState,
    repoChanged: Boolean,
    onInstall: (ReleaseInfo) -> Unit,
    onOpenInstallPermission: () -> Unit,
) {
    val stateText = when (state) {
        UpdateUiState.Idle -> if (repoChanged) {
            "ตรวจสอบอัปเดตเพื่อใช้แหล่งที่เพิ่งแก้ไข"
        } else {
            "ตรวจสอบเวอร์ชันล่าสุดจาก GitHub"
        }
        UpdateUiState.Checking -> "กำลังตรวจสอบเวอร์ชันล่าสุด"
        is UpdateUiState.UpToDate -> "ใช้เวอร์ชันล่าสุดแล้ว (" + state.latestTag + ")"
        is UpdateUiState.Available -> "มีอัปเดต " + state.release.tagName
        is UpdateUiState.Downloading -> "กำลังดาวน์โหลด " + state.release.tagName + " (" + state.progress + "%)"
        is UpdateUiState.NeedsPermission -> "อนุญาตให้ PrintMe ติดตั้งอัปเดต"
        is UpdateUiState.Message -> if (state.isError) "อัปเดตไม่สำเร็จ" else state.text
    }
    val showError = state is UpdateUiState.Message && state.isError
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = if (showError) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = if (showError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stateText,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics {
                    heading()
                    if (state !is UpdateUiState.Downloading) liveRegion = LiveRegionMode.Polite
                },
            )
            when (state) {
                UpdateUiState.Checking -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                is UpdateUiState.Available -> ReleaseUpdateDetails(state.release, onInstall)
                is UpdateUiState.Downloading -> LinearProgressIndicator(
                    progress = { (state.progress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                is UpdateUiState.NeedsPermission -> {
                    Text(
                        "เปิดสิทธิ์ติดตั้งแอปจากแหล่งที่ไม่รู้จักให้ PrintMe จากนั้นกลับมาลองติดตั้งอีกครั้ง",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Button(
                        onClick = onOpenInstallPermission,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text("เปิดการตั้งค่า")
                    }
                    OutlinedButton(
                        onClick = { onInstall(state.release) },
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Text("ลองติดตั้งอีกครั้ง")
                    }
                }
                is UpdateUiState.Message -> if (showError) {
                    Text(state.text, style = MaterialTheme.typography.bodySmall)
                }
                UpdateUiState.Idle, is UpdateUiState.UpToDate -> Unit
            }
        }
    }
}

@Composable
private fun ReleaseUpdateDetails(release: ReleaseInfo, onInstall: (ReleaseInfo) -> Unit) {
    var showNotes by rememberSaveable(release.tagName) { mutableStateOf(false) }
    val size = formatApkSize(release.apkSizeBytes).takeIf(String::isNotBlank)
    val date = release.publishedAt.take(10).takeIf(String::isNotBlank)
    val details = listOfNotNull(size, date?.let { "เผยแพร่ " + it }).joinToString(" · ")
    if (details.isNotEmpty()) {
        Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Text(
        if (release.sha256Url != null) "ตรวจ SHA-256 ของไฟล์ก่อนติดตั้ง" else "รุ่นนี้ไม่มีไฟล์ตรวจสอบ SHA-256",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Button(
        onClick = { onInstall(release) },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text("ดาวน์โหลดและติดตั้ง")
    }
    TextButton(onClick = { showNotes = !showNotes }, modifier = Modifier.fillMaxWidth()) {
        Text(if (showNotes) "ซ่อนรายละเอียดเวอร์ชัน" else "ดูรายละเอียดเวอร์ชัน")
    }
    if (showNotes) {
        Text(release.apkName, style = MaterialTheme.typography.labelMedium)
        Text(release.notes, style = MaterialTheme.typography.bodySmall)
    }
}

private fun formatApkSize(bytes: Long): String {
    if (bytes <= 0L) return ""
    val mb = bytes / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.2f MB", mb)
}
