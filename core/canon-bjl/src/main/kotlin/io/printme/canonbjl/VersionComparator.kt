// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.canonbjl

/**
 * Semantic version parser & comparator for checking GitHub Release tags (e.g. "v0.2.0" vs "0.1.0").
 */
object VersionComparator {

    data class SemVer(val major: Int, val minor: Int, val patch: Int, val isPrerelease: Boolean) : Comparable<SemVer> {
        override fun compareTo(other: SemVer): Int {
            if (major != other.major) return major.compareTo(other.major)
            if (minor != other.minor) return minor.compareTo(other.minor)
            if (patch != other.patch) return patch.compareTo(other.patch)
            // Stable release > pre-release with same numeric version
            return when {
                !isPrerelease && other.isPrerelease -> 1
                isPrerelease && !other.isPrerelease -> -1
                else -> 0
            }
        }
    }

    private val FLAVOR_SUFFIXES = listOf("-github", "-offline", "-debug")

    fun parse(raw: String): SemVer? {
        var cleaned = raw.trim().removePrefix("v").removePrefix("V")
        while (true) {
            val matched = FLAVOR_SUFFIXES.firstOrNull { cleaned.endsWith(it, ignoreCase = true) } ?: break
            cleaned = cleaned.dropLast(matched.length)
        }
        if (cleaned.isEmpty()) return null
        val dashIdx = cleaned.indexOf('-')
        val numericPart = if (dashIdx >= 0) cleaned.substring(0, dashIdx) else cleaned
        val isPre = dashIdx >= 0
        val parts = numericPart.split('.')
        if (parts.isEmpty() || parts.size > 3) return null
        val major = parts[0].toIntOrNull() ?: return null
        val minor = if (parts.size >= 2) (parts[1].toIntOrNull() ?: return null) else 0
        val patch = if (parts.size >= 3) (parts[2].toIntOrNull() ?: return null) else 0
        return SemVer(major, minor, patch, isPre)
    }

    fun isNewer(remoteTag: String, currentVersion: String): Boolean {
        val remote = parse(remoteTag) ?: return false
        val current = parse(currentVersion) ?: return false
        return remote > current
    }
}
