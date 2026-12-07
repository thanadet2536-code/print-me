// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

class PrintMeCameraFileProvider : FileProvider() {
    companion object {
        fun createTempCaptureUri(context: Context, prefix: String): Uri {
            val dir = File(context.cacheDir, "camera").apply { mkdirs() }
            val file = File.createTempFile("${prefix}_", ".jpg", dir)
            return getUriForFile(context, "${context.packageName}.camera.fileprovider", file)
        }

        fun deleteTempCapture(context: Context, uri: Uri) {
            if (uri.authority == "${context.packageName}.camera.fileprovider") {
                runCatching { context.contentResolver.delete(uri, null, null) }
            }
        }

        fun pruneOldCaptures(context: Context, maxAgeMs: Long = 24L * 3600_000L) {
            val dir = File(context.cacheDir, "camera")
            if (!dir.exists()) return
            val cutoff = System.currentTimeMillis() - maxAgeMs
            dir.listFiles()?.forEach { file ->
                if (file.isFile && file.lastModified() < cutoff) {
                    file.delete()
                }
            }
        }
    }
}
