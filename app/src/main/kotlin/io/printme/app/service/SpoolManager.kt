// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.service

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import io.printme.app.render.PrintSource
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Copies content:// URIs into a private cacheDir/spool directory synchronously when a print
 * job is enqueued so temporary Share/Document-Picker URI grants cannot expire while the screen
 * is off or while queued behind another job.
 */
object SpoolManager {
    private const val SPOOL_DIR_NAME = "spool"

    private fun spoolDir(context: Context): File =
        File(context.cacheDir, SPOOL_DIR_NAME).apply { mkdirs() }

    fun spoolSourceIfNeeded(context: Context, source: PrintSource): PrintSource {
        return when (source) {
            is PrintSource.TestPage -> source
            is PrintSource.PdfUri -> source.copy(
                uri = copyUriToSpoolIfNeeded(context, source.uri, prefix = "pdf_", ext = ".pdf"),
            )
            is PrintSource.ImageUri -> source.copy(
                uri = copyUriToSpoolIfNeeded(context, source.uri, prefix = "img_", ext = guessImageExtension(context, source.uri)),
            )
            is PrintSource.IdCardSheet -> source.copy(
                frontUri = copyUriToSpoolIfNeeded(context, source.frontUri, prefix = "id_front_", ext = guessImageExtension(context, source.frontUri)),
                backUri = source.backUri?.let {
                    copyUriToSpoolIfNeeded(context, it, prefix = "id_back_", ext = guessImageExtension(context, it))
                },
            )
        }
    }

    fun cleanupSpoolSource(context: Context, source: PrintSource) {
        val uris = when (source) {
            is PrintSource.TestPage -> emptyList()
            is PrintSource.PdfUri -> listOf(source.uri)
            is PrintSource.ImageUri -> listOf(source.uri)
            is PrintSource.IdCardSheet -> listOfNotNull(source.frontUri, source.backUri)
        }
        if (uris.isEmpty()) return
        val dir = File(context.cacheDir, SPOOL_DIR_NAME)
        val dirCanonical = try {
            dir.canonicalPath
        } catch (_: Exception) {
            return
        }
        for (uri in uris) {
            if (uri.scheme == ContentResolver.SCHEME_FILE) {
                val path = uri.path ?: continue
                try {
                    val file = File(path)
                    if (file.canonicalPath.startsWith(dirCanonical + File.separator) && file.exists()) {
                        file.delete()
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    fun pruneStaleSpoolFiles(context: Context, maxAgeMs: Long = 6 * 3600_000L) {
        val dir = File(context.cacheDir, SPOOL_DIR_NAME)
        if (!dir.exists() || !dir.isDirectory) return
        val cutoff = System.currentTimeMillis() - maxAgeMs
        dir.listFiles()?.forEach { file ->
            try {
                if (file.isFile && file.lastModified() < cutoff) {
                    file.delete()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun copyUriToSpoolIfNeeded(
        context: Context,
        uri: Uri,
        prefix: String,
        ext: String,
    ): Uri {
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            return uri
        }
        val dir = spoolDir(context)
        val outFile = File(dir, "$prefix${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}$ext")
        return try {
            val input = context.contentResolver.openInputStream(uri)
            if (input == null) {
                outFile.delete()
                return uri
            }
            input.use { stream ->
                FileOutputStream(outFile).use { out ->
                    stream.copyTo(out, bufferSize = 32768)
                }
            }
            Uri.fromFile(outFile)
        } catch (_: Exception) {
            outFile.delete()
            uri
        }
    }

    private fun guessImageExtension(context: Context, uri: Uri): String {
        val mime = try {
            context.contentResolver.getType(uri)?.lowercase()
        } catch (_: Exception) {
            null
        }
        return when {
            mime == "image/png" -> ".png"
            mime == "image/webp" -> ".webp"
            mime == "image/bmp" -> ".bmp"
            else -> ".jpg"
        }
    }
}
