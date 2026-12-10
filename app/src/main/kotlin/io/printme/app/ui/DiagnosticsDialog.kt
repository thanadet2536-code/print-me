// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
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
    var showTechnicalDetails by rememberSaveable(printer.deviceKey) { mutableStateOf(false) }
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
        appendLine("IvecPwg: ${printer.detected.supportsCanonIvecPwg}, BrotherInkjet: ${printer.detected.supportsBrotherInkjet}, CanonCapt: ${printer.detected.supportsCanonCapt}, HpPcl3Gui2: ${printer.detected.supportsHpPcl3Gui2}, UnsupportedUFRII: ${printer.detected.isUnsupportedUfriiModel}")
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

    var hasCopied by rememberSaveable(diagText) { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Usb, contentDescription = null) },
        title = { Text("วินิจฉัยการเชื่อมต่อ USB") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            printer.detected.modelName,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.semantics { heading() },
                        )
                        Text(
                            if (printer.hasPermission) "อนุญาตให้ใช้ USB แล้ว" else "รออนุญาตให้แอปใช้ USB",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            latestStatus?.humanMessage ?: "ยังไม่มีข้อมูลสถานะเครื่องพิมพ์",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Text(
                    "รายงานอาจมีหมายเลขประจำเครื่องพิมพ์และสถานะเครื่อง",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(
                    onClick = { showTechnicalDetails = !showTechnicalDetails },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) {
                    Text(if (showTechnicalDetails) "ซ่อนข้อมูลทางเทคนิค" else "ดูข้อมูลทางเทคนิค")
                }
                if (showTechnicalDetails) {
                    SelectionContainer {
                        Text(
                            text = diagText,
                            modifier = Modifier.fillMaxWidth().padding(8.dp),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                clipboard.setText(AnnotatedString(diagText))
                hasCopied = true
            }) {
                Text(
                    if (hasCopied) "คัดลอกรายงานแล้ว" else "คัดลอกรายงาน",
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("ปิด")
            }
        },
    )
}
