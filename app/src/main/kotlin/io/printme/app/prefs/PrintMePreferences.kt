// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.prefs

import android.content.Context
import android.content.SharedPreferences
import io.printme.canonbjl.CanonModelProfile
import io.printme.canonbjl.PaperSize
import io.printme.canonbjl.PrintMode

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

    fun getSafeBottomMargin(defaultVal: Boolean): Boolean =
        if (prefs.contains("safe_bottom_margin")) prefs.getBoolean("safe_bottom_margin", defaultVal) else defaultVal

    fun setSafeBottomMargin(enabled: Boolean) {
        prefs.edit().putBoolean("safe_bottom_margin", enabled).apply()
    }

    fun getGithubRepo(defaultVal: String): String =
        prefs.getString("github_repo", defaultVal)?.ifBlank { defaultVal } ?: defaultVal

    fun setGithubRepo(ownerRepo: String) {
        prefs.edit().putString("github_repo", ownerRepo.trim()).apply()
    }
}
