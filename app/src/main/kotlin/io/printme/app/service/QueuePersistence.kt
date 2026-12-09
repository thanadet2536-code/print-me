// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.service

import android.content.Context
import io.printme.app.usb.PrinterTargetIdentity
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

data class PersistedJobRecord(
    val jobId: String,
    val jobKind: String,
    val target: PrinterTargetIdentity,
    val profileId: String,
    val sourceType: String = "",
    val sourceUri: String = "",
    val sourceName: String = "",
    val backUri: String = "",
    val idScale: Int = 100,
    val idMono: Boolean = false,
    val paperId: String = "a4",
    val modeId: String = "600_color",
    val copies: Int = 1,
    val pageRange: String = "",
    val scaleModeId: String = "fit",
    val rotationDegrees: Int = 0,
    val safeBottomMargin: Boolean = true,
    val quietMode: Boolean = false,
    val layoutModeId: String = "single",
    val reverseOrder: Boolean = false,
    val maintActionId: String = "",
    val maintInkGroupId: String = "",
    val maintProtocolId: String = "",
)

/**
 * Atomically persists queued print/maintenance jobs to `noBackupFilesDir/print_queue.json`
 * so queued jobs survive process kills or restarts without losing spooled sources.
 */
object QueuePersistence {
    private const val QUEUE_FILE_NAME = "print_queue.json"
    private val ioLock = Any()

    private fun queueFile(context: Context): File =
        File(context.noBackupFilesDir, QUEUE_FILE_NAME)

    fun save(context: Context, records: List<PersistedJobRecord>) {
        synchronized(ioLock) {
            val target = queueFile(context)
            target.parentFile?.mkdirs()
            val tmpFile = File(target.parentFile, "$QUEUE_FILE_NAME.tmp")
            val json = serialize(records)
            try {
                FileOutputStream(tmpFile).use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                    out.flush()
                    try {
                        out.fd.sync()
                    } catch (_: Exception) {
                    }
                }
                if (!tmpFile.renameTo(target)) {
                    if (target.exists()) {
                        target.delete()
                    }
                    if (!tmpFile.renameTo(target)) {
                        target.writeText(json, Charsets.UTF_8)
                        tmpFile.delete()
                    }
                }
            } catch (_: Exception) {
                try {
                    tmpFile.delete()
                } catch (_: Exception) {
                }
            }
        }
    }

    fun load(context: Context): List<PersistedJobRecord> {
        synchronized(ioLock) {
            val target = queueFile(context)
            if (!target.exists() || !target.isFile) return emptyList()
            return try {
                deserialize(target.readText(Charsets.UTF_8))
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    internal fun serialize(records: List<PersistedJobRecord>): String {
        val arr = JSONArray()
        for (rec in records) {
            arr.put(
                JSONObject().apply {
                    put("jobId", rec.jobId)
                    put("jobKind", rec.jobKind)
                    put("vendorId", rec.target.vendorId)
                    put("productId", rec.target.productId)
                    put("serial", rec.target.serial)
                    put("lastDeviceName", rec.target.lastDeviceName)
                    put("profileId", rec.profileId)
                    put("sourceType", rec.sourceType)
                    put("sourceUri", rec.sourceUri)
                    put("sourceName", rec.sourceName)
                    put("backUri", rec.backUri)
                    put("idScale", rec.idScale)
                    put("idMono", rec.idMono)
                    put("paperId", rec.paperId)
                    put("modeId", rec.modeId)
                    put("copies", rec.copies)
                    put("pageRange", rec.pageRange)
                    put("scaleModeId", rec.scaleModeId)
                    put("rotationDegrees", rec.rotationDegrees)
                    put("safeBottomMargin", rec.safeBottomMargin)
                    put("quietMode", rec.quietMode)
                    put("layoutModeId", rec.layoutModeId)
                    put("reverseOrder", rec.reverseOrder)
                    put("maintActionId", rec.maintActionId)
                    put("maintInkGroupId", rec.maintInkGroupId)
                    put("maintProtocolId", rec.maintProtocolId)
                },
            )
        }
        return arr.toString()
    }

    internal fun deserialize(raw: String): List<PersistedJobRecord> {
        if (raw.isBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<PersistedJobRecord>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val jobId = obj.optString("jobId", "").trim()
                val jobKind = obj.optString("jobKind", "").trim()
                if (jobId.isEmpty() || jobKind.isEmpty()) continue
                out.add(
                    PersistedJobRecord(
                        jobId = jobId,
                        jobKind = jobKind,
                        target = PrinterTargetIdentity(
                            vendorId = obj.optInt("vendorId", 0),
                            productId = obj.optInt("productId", 0),
                            serial = obj.optString("serial", ""),
                            lastDeviceName = obj.optString("lastDeviceName", ""),
                        ),
                        profileId = obj.optString("profileId", ""),
                        sourceType = obj.optString("sourceType", ""),
                        sourceUri = obj.optString("sourceUri", ""),
                        sourceName = obj.optString("sourceName", ""),
                        backUri = obj.optString("backUri", ""),
                        idScale = obj.optInt("idScale", 100),
                        idMono = obj.optBoolean("idMono", false),
                        paperId = obj.optString("paperId", "a4"),
                        modeId = obj.optString("modeId", "600_color"),
                        copies = obj.optInt("copies", 1).coerceIn(1, 99),
                        pageRange = obj.optString("pageRange", ""),
                        scaleModeId = obj.optString("scaleModeId", "fit"),
                        rotationDegrees = obj.optInt("rotationDegrees", 0),
                        safeBottomMargin = obj.optBoolean("safeBottomMargin", true),
                        quietMode = obj.optBoolean("quietMode", false),
                        layoutModeId = obj.optString("layoutModeId", "single"),
                        reverseOrder = obj.optBoolean("reverseOrder", false),
                        maintActionId = obj.optString("maintActionId", ""),
                        maintInkGroupId = obj.optString("maintInkGroupId", ""),
                        maintProtocolId = obj.optString("maintProtocolId", ""),
                    ),
                )
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }
}
