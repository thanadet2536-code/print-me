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
import io.printme.canonbjl.CanonMaintenance
import io.printme.canonbjl.CanonPrinterStatus
import io.printme.canonbjl.MaintenanceProtocol
import java.util.Locale

@Composable
fun DiagnosticsDialog(
    printer: ConnectedPrinterUi,
    protocolOverride: MaintenanceProtocol = MaintenanceProtocol.AUTO,
    latestStatus: CanonPrinterStatus? = null,
    onDismiss: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val resolvedProtocol = CanonMaintenance.resolveProtocol(
        profile = printer.effectiveProfile,
        productId = printer.device.productId,
        modelName = printer.detected.modelName,
        override = protocolOverride,
    )
    val diagText = buildString {
        appendLine("Model: ${printer.detected.modelName}")
        appendLine(String.format(Locale.US, "VID:PID: 0x%04X:0x%04X", printer.device.vendorId, printer.device.productId))
        appendLine("USB Permission: ${printer.hasPermission}")
        appendLine("Matched By: ${printer.detected.matchedBy}")
        appendLine("Effective Profile: ${printer.effectiveProfile.id} (${printer.effectiveProfile.displayName})")
        appendLine("Protocol Family: ${printer.effectiveProfile.protocolFamily}")
        appendLine("Maintenance Protocol: ${resolvedProtocol.id} (${resolvedProtocol.displayName}) [override=${protocolOverride.id}]")
        appendLine("CMD: ${printer.detected.commands.joinToString(", ").ifEmpty { "(none)" }}")
        appendLine("Supports BJRaster3: ${printer.detected.supportsBjraster3}, ZjStream: ${printer.detected.supportsZjStream}, ESC/P-R: ${printer.detected.supportsEscpr}, NCCe flag: ${printer.detected.isNewerNcceModel}")
        appendLine("BrLaser: ${printer.detected.supportsBrLaser}, QPDL/SPL: ${printer.detected.supportsQpdl}, PCL5e: ${printer.detected.supportsPcl5e}")
        appendLine("IvecPwg: ${printer.detected.supportsCanonIvecPwg}, BrotherInkjet: ${printer.detected.supportsBrotherInkjet}, CanonCapt: ${printer.detected.supportsCanonCapt}, UnsupportedUFRII: ${printer.detected.isUnsupportedUfriiModel}")
        appendLine("Smart Install CD-ROM Mode: ${printer.isSmartInstallMode}")
        appendLine("Raw IEEE-1284 Device ID:")
        appendLine(printer.detected.rawDeviceId.ifEmpty { "(ยังไม่อ่านได้ / ต้องกดอนุญาต USB ก่อน)" })
        appendLine("USB Interfaces:")
        for (iface in printer.interfaces) {
            appendLine("  if#${iface.interfaceId} class=${iface.interfaceClass} sub=${iface.interfaceSubclass} proto=${iface.interfaceProtocol} out=${iface.hasOutBulk} in=${iface.hasInBulk}")
        }
        appendLine("--- Latest Printer Status / Telemetry ---")
        if (latestStatus == null) {
            appendLine("(ยังไม่มีข้อมูลสถานะล่าสุด — กด 'อ่านสถานะ' ในศูนย์บำรุงรักษา)")
        } else {
            appendLine("Human Message: ${latestStatus.humanMessage}")
            appendLine("Support Code: ${latestStatus.supportCode ?: "(none)"}")
            appendLine("Operation/Response: ${latestStatus.operation} / ${latestStatus.response}")
            appendLine("State/Detail: ${latestStatus.state} / ${latestStatus.detail}")
            val inkSummary = if (latestStatus.inkStatuses.isEmpty()) {
                "(none)"
            } else {
                latestStatus.inkStatuses.entries.joinToString(", ") { "${it.key}=${it.value}" }
            }
            appendLine("Ink / Toner Telemetry: $inkSummary")
            appendLine("Low/Out Flag: ${latestStatus.isInkLowOrOut}, Absorber Warning: ${latestStatus.isAbsorberWarning}")
            latestStatus.recoveryHint?.let { appendLine("Recovery Hint: $it") }
            if (latestStatus.rawXml.isNotBlank()) {
                val snippet = if (latestStatus.rawXml.length > 600) {
                    latestStatus.rawXml.take(600) + "... (${latestStatus.rawXml.length} chars)"
                } else {
                    latestStatus.rawXml
                }
                appendLine("Raw PJL / IVEC / BDC Status:")
                appendLine(snippet)
            }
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
                    text = "⚠️ คำเตือนความเป็นส่วนตัว: ข้อมูลด้านล่างมีเฉพาะสเปกเครื่องพิมพ์และสถานะเครื่อง (ไม่มีไฟล์เอกสารส่วนตัว)",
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
