// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.prefs

import android.content.Context
import android.content.SharedPreferences
import io.printme.canonbjl.CanonMaintenance
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.LayoutMode
import io.printme.canonbjl.MaintenanceProtocol
import io.printme.canonbjl.PaperSize
import io.printme.canonbjl.PrintMode
import io.printme.canonbjl.ScaleMode
import org.json.JSONArray
import org.json.JSONObject

data class MaintenanceRecord(
    val timestampMs: Long,
    val printerName: String,
    val actionId: String,
    val actionTitle: String,
    val protocolUsed: String,
    val success: Boolean,
    val verified: Boolean = true,
)

data class PrintHistoryRecord(
    val timestampMs: Long,
    val title: String,
    val printerName: String,
    val pagesInfo: String,
    val success: Boolean,
)

class PrintMePreferences(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("printme_prefs", Context.MODE_PRIVATE)

    fun getProfileOverride(deviceKey: String): CanonModelProfile? =
        CanonModelProfile.fromId(prefs.getString("profile_$deviceKey", null))

    fun setProfileOverride(deviceKey: String, profile: CanonModelProfile?) {
        prefs.edit().apply {
            if (profile == null) remove("profile_$deviceKey")
            else putString("profile_$deviceKey", profile.id)
        }.apply()
    }

    fun getLastSelectedPaper(): PaperSize =
        PaperSize.fromId(prefs.getString("last_paper", null))

    fun setLastSelectedPaper(paper: PaperSize) {
        prefs.edit().putString("last_paper", paper.id).apply()
    }

    fun getLastPrintMode(): PrintMode =
        PrintMode.fromId(prefs.getString("last_mode", null))

    fun setLastPrintMode(mode: PrintMode) {
        prefs.edit().putString("last_mode", mode.id).apply()
    }

    fun getLastScaleMode(): ScaleMode =
        ScaleMode.fromId(prefs.getString("last_scale_mode", null))

    fun setLastScaleMode(mode: ScaleMode) {
        prefs.edit().putString("last_scale_mode", mode.id).apply()
    }

    fun getLastLayoutMode(): LayoutMode =
        LayoutMode.fromId(prefs.getString("last_layout_mode", null))

    fun setLastLayoutMode(mode: LayoutMode) {
        prefs.edit().putString("last_layout_mode", mode.id).apply()
    }

    fun getSelectedPrinterKey(): String? =
        prefs.getString("selected_printer_key", null)?.takeIf { it.isNotBlank() }

    fun setSelectedPrinterKey(deviceKey: String?) {
        prefs.edit().apply {
            if (deviceKey.isNullOrBlank()) remove("selected_printer_key")
            else putString("selected_printer_key", deviceKey)
        }.apply()
    }

    fun getSafeBottomMargin(defaultVal: Boolean): Boolean =
        if (prefs.contains("safe_bottom_margin")) prefs.getBoolean("safe_bottom_margin", defaultVal) else defaultVal

    fun setSafeBottomMargin(enabled: Boolean) {
        prefs.edit().putBoolean("safe_bottom_margin", enabled).apply()
    }

    fun getSafeBottomMarginForDevice(deviceKey: String?, defaultVal: Boolean): Boolean {
        if (!deviceKey.isNullOrBlank()) {
            val key = "safe_bottom_margin_$deviceKey"
            if (prefs.contains(key)) {
                return prefs.getBoolean(key, defaultVal)
            }
        }
        return getSafeBottomMargin(defaultVal)
    }

    fun setSafeBottomMarginForDevice(deviceKey: String?, enabled: Boolean) {
        prefs.edit().apply {
            putBoolean("safe_bottom_margin", enabled)
            if (!deviceKey.isNullOrBlank()) {
                putBoolean("safe_bottom_margin_$deviceKey", enabled)
            }
        }.apply()
    }

    fun getReverseOrder(defaultVal: Boolean): Boolean =
        if (prefs.contains(KEY_REVERSE_ORDER)) prefs.getBoolean(KEY_REVERSE_ORDER, defaultVal) else defaultVal

    fun setReverseOrder(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_REVERSE_ORDER, enabled).apply()
    }

    fun getReverseOrderForDevice(deviceKey: String?, defaultVal: Boolean): Boolean {
        if (!deviceKey.isNullOrBlank()) {
            val key = "reverse_order_$deviceKey"
            return if (prefs.contains(key)) prefs.getBoolean(key, defaultVal) else defaultVal
        }
        return getReverseOrder(defaultVal)
    }

    fun setReverseOrderForDevice(deviceKey: String?, enabled: Boolean) {
        prefs.edit().apply {
            if (!deviceKey.isNullOrBlank()) {
                putBoolean("reverse_order_$deviceKey", enabled)
            } else {
                putBoolean(KEY_REVERSE_ORDER, enabled)
            }
        }.apply()
    }

    fun getGithubRepo(defaultVal: String): String =
        prefs.getString("github_repo", defaultVal)?.ifBlank { defaultVal } ?: defaultVal

    fun setGithubRepo(ownerRepo: String) {
        prefs.edit().putString("github_repo", ownerRepo.trim()).apply()
    }

    fun getQuietMode(): Boolean =
        prefs.getBoolean(KEY_QUIET_MODE, false)

    fun setQuietMode(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_QUIET_MODE, enabled).apply()
    }

    fun getAutoCheckUpdates(): Boolean =
        prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true)

    fun setAutoCheckUpdates(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATES, enabled).apply()
    }

    fun getLastUpdateCheckMs(): Long =
        prefs.getLong(KEY_LAST_UPDATE_CHECK_MS, 0L)

    fun setLastUpdateCheckMs(timestampMs: Long) {
        prefs.edit().putLong(KEY_LAST_UPDATE_CHECK_MS, timestampMs).apply()
    }

    fun getMaintenanceProtocol(deviceKey: String): MaintenanceProtocol =
        MaintenanceProtocol.fromId(prefs.getString("maint_proto_$deviceKey", null))

    fun setMaintenanceProtocol(deviceKey: String, protocol: MaintenanceProtocol) {
        prefs.edit().putString("maint_proto_$deviceKey", protocol.id).apply()
    }

    fun markDeepCleanDispatched(deviceKey: String, timestampMs: Long = System.currentTimeMillis()) {
        synchronized(historyLock) {
            val cutoff = maxOf(System.currentTimeMillis(), timestampMs) - ONE_DAY_MS
            val editor = prefs.edit()

            val globalLast = prefs.getLong(KEY_LAST_DEEP_CLEAN_MS, 0L)
            val globalTimestamps = readLongList(KEY_DEEP_CLEAN_TIMESTAMPS)
                .filter { it >= cutoff }
                .toMutableList()
            globalTimestamps.add(timestampMs)
            editor.putLong(KEY_LAST_DEEP_CLEAN_MS, maxOf(globalLast, timestampMs))
            editor.putString(KEY_DEEP_CLEAN_TIMESTAMPS, JSONArray(globalTimestamps).toString())

            if (deviceKey.isNotBlank()) {
                val devLastKey = lastDeepCleanKey(deviceKey)
                val devTsKey = deepCleanTimestampsKey(deviceKey)
                val devLast = prefs.getLong(devLastKey, 0L)
                val devTimestamps = readLongList(devTsKey)
                    .filter { it >= cutoff }
                    .toMutableList()
                devTimestamps.add(timestampMs)
                editor.putLong(devLastKey, maxOf(devLast, timestampMs))
                editor.putString(devTsKey, JSONArray(devTimestamps).toString())
            }
            editor.apply()
        }
    }

    fun getLastDeepCleanMs(deviceKey: String? = null): Long {
        synchronized(historyLock) {
            return if (!deviceKey.isNullOrBlank()) {
                prefs.getLong(lastDeepCleanKey(deviceKey), 0L)
            } else {
                prefs.getLong(KEY_LAST_DEEP_CLEAN_MS, 0L)
            }
        }
    }

    fun getRemainingDeepCleanCooldownMs(
        deviceKey: String? = null,
        cooldownMs: Long = CanonMaintenance.DEEP_CLEAN_REST_MS,
    ): Long {
        val lastMs = getLastDeepCleanMs(deviceKey)
        if (lastMs <= 0L) return 0L
        val elapsed = System.currentTimeMillis() - lastMs
        if (elapsed < 0L) return 0L
        return (cooldownMs - elapsed).coerceAtLeast(0L)
    }

    fun getDeepCleanCountLast24h(deviceKey: String? = null): Int {
        synchronized(historyLock) {
            val cutoff = System.currentTimeMillis() - ONE_DAY_MS
            val key = if (!deviceKey.isNullOrBlank()) {
                deepCleanTimestampsKey(deviceKey)
            } else {
                KEY_DEEP_CLEAN_TIMESTAMPS
            }
            return readLongList(key).count { it >= cutoff }
        }
    }

    fun recordMaintenance(record: MaintenanceRecord, @Suppress("UNUSED_PARAMETER") isDeepClean: Boolean = false) {
        synchronized(historyLock) {
            val existing = getMaintenanceHistory().toMutableList()
            existing.add(0, record)
            val trimmed = existing.take(MAX_HISTORY_ITEMS)
            val arr = JSONArray()
            for (item in trimmed) {
                arr.put(
                    JSONObject().apply {
                        put("timestampMs", item.timestampMs)
                        put("printerName", item.printerName)
                        put("actionId", item.actionId)
                        put("actionTitle", item.actionTitle)
                        put("protocolUsed", item.protocolUsed)
                        put("success", item.success)
                        put("verified", item.verified)
                    },
                )
            }
            prefs.edit().putString(KEY_MAINTENANCE_HISTORY, arr.toString()).apply()
        }
    }

    fun getMaintenanceHistory(): List<MaintenanceRecord> {
        synchronized(historyLock) {
            val raw = prefs.getString(KEY_MAINTENANCE_HISTORY, null) ?: return emptyList()
            return try {
                val arr = JSONArray(raw)
                val out = ArrayList<MaintenanceRecord>(minOf(arr.length(), MAX_HISTORY_ITEMS))
                for (i in 0 until minOf(arr.length(), MAX_HISTORY_ITEMS)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    out.add(
                        MaintenanceRecord(
                            timestampMs = obj.optLong("timestampMs", 0L),
                            printerName = obj.optString("printerName", ""),
                            actionId = obj.optString("actionId", ""),
                            actionTitle = obj.optString("actionTitle", ""),
                            protocolUsed = obj.optString("protocolUsed", ""),
                            success = obj.optBoolean("success", false),
                            verified = obj.optBoolean("verified", true),
                        ),
                    )
                }
                out
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    fun recordPrintHistory(record: PrintHistoryRecord) {
        synchronized(historyLock) {
            val existing = getPrintHistory().toMutableList()
            existing.add(0, record)
            val trimmed = existing.take(MAX_HISTORY_ITEMS)
            val arr = JSONArray()
            for (item in trimmed) {
                arr.put(
                    JSONObject().apply {
                        put("timestampMs", item.timestampMs)
                        put("title", item.title)
                        put("printerName", item.printerName)
                        put("pagesInfo", item.pagesInfo)
                        put("success", item.success)
                    },
                )
            }
            prefs.edit().putString(KEY_PRINT_HISTORY, arr.toString()).apply()
        }
    }

    fun getPrintHistory(): List<PrintHistoryRecord> {
        synchronized(historyLock) {
            val raw = prefs.getString(KEY_PRINT_HISTORY, null) ?: return emptyList()
            return try {
                val arr = JSONArray(raw)
                val out = ArrayList<PrintHistoryRecord>(minOf(arr.length(), MAX_HISTORY_ITEMS))
                for (i in 0 until minOf(arr.length(), MAX_HISTORY_ITEMS)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    out.add(
                        PrintHistoryRecord(
                            timestampMs = obj.optLong("timestampMs", 0L),
                            title = obj.optString("title", ""),
                            printerName = obj.optString("printerName", ""),
                            pagesInfo = obj.optString("pagesInfo", ""),
                            success = obj.optBoolean("success", false),
                        ),
                    )
                }
                out
            } catch (_: Exception) {
                emptyList()
            }
        }
    }

    fun clearPrintHistory() {
        synchronized(historyLock) {
            prefs.edit().remove(KEY_PRINT_HISTORY).apply()
        }
    }

    private fun readLongList(key: String): List<Long> {
        val raw = prefs.getString(key, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val out = ArrayList<Long>(arr.length())
            for (i in 0 until arr.length()) {
                out.add(arr.optLong(i, 0L))
            }
            out
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun lastDeepCleanKey(deviceKey: String): String =
        "${KEY_LAST_DEEP_CLEAN_MS}_$deviceKey"

    private fun deepCleanTimestampsKey(deviceKey: String): String =
        "${KEY_DEEP_CLEAN_TIMESTAMPS}_$deviceKey"

    companion object {
        private const val MAX_HISTORY_ITEMS = 25
        private const val ONE_DAY_MS = 24L * 3600_000L
        private const val KEY_QUIET_MODE = "quiet_mode"
        private const val KEY_REVERSE_ORDER = "reverse_order"
        private const val KEY_AUTO_CHECK_UPDATES = "auto_check_updates"
        private const val KEY_LAST_UPDATE_CHECK_MS = "last_update_check_ms"
        private const val KEY_LAST_DEEP_CLEAN_MS = "last_deep_clean_ms"
        private const val KEY_DEEP_CLEAN_TIMESTAMPS = "deep_clean_timestamps"
        private const val KEY_MAINTENANCE_HISTORY = "maintenance_history"
        private const val KEY_PRINT_HISTORY = "print_history"
        private val historyLock = Any()
    }
}
