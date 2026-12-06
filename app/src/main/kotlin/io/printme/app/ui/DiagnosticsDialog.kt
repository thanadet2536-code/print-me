// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.printme.app.usb.ConnectedPrinterUi

@Composable
fun DiagnosticsDialog(
    printer: ConnectedPrinterUi,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val diagText = buildString {
        appendLine("Model: ${printer.detected.modelName}")
        appendLine("VID:PID: 0x%04X:0x%04X".format(printer.device.vendorId, printer.device.productId))
        appendLine("USB Permission: ${printer.hasPermission}")
        appendLine("Matched By: ${printer.detected.matchedBy}")
        appendLine("Effective Profile: ${printer.effectiveProfile.id} (${printer.effectiveProfile.displayName})")
        appendLine("CMD: ${printer.detected.commands.joinToString(", ").ifEmpty { "(none)" }}")
        appendLine("Supports BJRaster3: ${printer.detected.supportsBjraster3}, NCCe flag: ${printer.detected.isNewerNcceModel}")
        appendLine("Raw IEEE-1284 Device ID:")
        appendLine(printer.detected.rawDeviceId.ifEmpty { "(ยังไม่อ่านได้ / ต้องกดอนุญาต USB ก่อน)" })
        appendLine("USB Interfaces:")
        for (iface in printer.interfaces) {
            appendLine("  if#${iface.interfaceId} class=${iface.interfaceClass} sub=${iface.interfaceSubclass} proto=${iface.interfaceProtocol} out=${iface.hasOutBulk} in=${iface.hasInBulk}")
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("ข้อมูล USB Diagnostics") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "⚠️ คำเตือนความเป็นส่วนตัว: ข้อมูลด้านล่างมีเฉพาะสเปกเครื่องพิมพ์ (ไม่มีไฟล์เอกสารส่วนตัว)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
                SelectionContainer {
                    Text(
                        text = diagText,
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(diagText))
            }) {
                Text("คัดลอก")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ปิด")
            }
        },
    )
}
