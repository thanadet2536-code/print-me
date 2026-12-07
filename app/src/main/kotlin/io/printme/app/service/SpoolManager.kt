// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.service

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import io.printme.app.render.PrintSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class SpoolException(message: String, cause: Throwable? = null) : IOException(message, cause)

/**
 * Copies content:// URIs into a private noBackupFilesDir/spool directory strictly before a print
 * job is enqueued so temporary Share/Document-Picker URI grants cannot expire while the screen
 * is off or while queued behind another job.
 */
object SpoolManager {
    private const val SPOOL_DIR_NAME = "spool"
    private const val MIN_FREE_SPACE_BYTES = 16L * 1024 * 1024L
    private val inFlightPaths = ConcurrentHashMap.newKeySet<String>()

    private fun spoolDir(context: Context): File =
        File(context.noBackupFilesDir, SPOOL_DIR_NAME).apply { mkdirs() }

    private fun legacySpoolDir(context: Context): File =
        File(context.cacheDir, SPOOL_DIR_NAME)

    suspend fun spoolSourceStrict(context: Context, source: PrintSource): PrintSource =
        withContext(Dispatchers.IO) {
            spoolSourceStrictBlocking(context, source)
        }

    fun spoolSourceIfNeeded(context: Context, source: PrintSource): PrintSource =
        spoolSourceStrictBlocking(context, source)

    private fun spoolSourceStrictBlocking(context: Context, source: PrintSource): PrintSource {
        if (source is PrintSource.TestPage) return source
        val dir = spoolDir(context)
        if (dir.usableSpace < MIN_FREE_SPACE_BYTES) {
            throw SpoolException("พื้นที่ว่างในเครื่องไม่เพียงพอ (ต้องมีอย่างน้อย 16 MB)")
        }

        val createdFiles = mutableListOf<File>()
        return try {
            when (source) {
                is PrintSource.TestPage -> source
                is PrintSource.PdfUri -> source.copy(
                    uri = copyUriStrict(context, dir, source.uri, prefix = "pdf_", ext = ".pdf", createdFiles = createdFiles),
                )
                is PrintSource.ImageUri -> source.copy(
                    uri = copyUriStrict(
                        context,
                        dir,
                        source.uri,
                        prefix = "img_",
                        ext = guessImageExtension(context, source.uri),
                        createdFiles = createdFiles,
                    ),
                )
                is PrintSource.IdCardSheet -> source.copy(
                    frontUri = copyUriStrict(
                        context,
                        dir,
                        source.frontUri,
                        prefix = "id_front_",
                        ext = guessImageExtension(context, source.frontUri),
                        createdFiles = createdFiles,
                    ),
                    backUri = source.backUri?.let { back ->
                        copyUriStrict(
                            context,
                            dir,
                            back,
                            prefix = "id_back_",
                            ext = guessImageExtension(context, back),
                            createdFiles = createdFiles,
                        )
                    },
                )
            }
        } catch (t: Throwable) {
            createdFiles.forEach { file ->
                try {
                    inFlightPaths.remove(file.canonicalPath)
                } catch (_: Exception) {
                }
                try {
                    file.delete()
                } catch (_: Exception) {
                }
            }
            throw (t as? SpoolException
                ?: SpoolException("ไม่สามารถอ่านหรือคัดลอกไฟล์เข้าคิวพิมพ์ได้ กรุณาเลือกไฟล์ใหม่อีกครั้ง", t))
        }
    }

    internal fun releaseInFlight(source: PrintSource) {
        for (uri in extractUris(source)) {
            if (uri.scheme == ContentResolver.SCHEME_FILE) {
                val path = uri.path ?: continue
                try {
                    inFlightPaths.remove(File(path).canonicalPath)
                } catch (_: Exception) {
                }
            }
        }
    }

    fun cleanupSpoolSource(context: Context, source: PrintSource) {
        releaseInFlight(source)
        val uris = extractUris(source)
        if (uris.isEmpty()) return
        val dirs = listOf(File(context.noBackupFilesDir, SPOOL_DIR_NAME), legacySpoolDir(context))
        val dirCanonicals = dirs.mapNotNull { dir ->
            try {
                dir.canonicalPath
            } catch (_: Exception) {
                null
            }
        }
        for (uri in uris) {
            if (uri.scheme == ContentResolver.SCHEME_FILE) {
                val path = uri.path ?: continue
                try {
                    val file = File(path)
                    val fileCanonical = file.canonicalPath
                    if (dirCanonicals.any { fileCanonical.startsWith(it + File.separator) } && file.exists()) {
                        file.delete()
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    fun pruneOrphanedSpoolFiles(context: Context, activeUris: Set<String> = emptySet()) {
        // Wipe legacy v0.2.0 cacheDir/spool directory so old ID card/PDF temp files do not linger
        try {
            val legacy = legacySpoolDir(context)
            if (legacy.exists()) {
                legacy.deleteRecursively()
            }
        } catch (_: Exception) {
        }

        val dir = File(context.noBackupFilesDir, SPOOL_DIR_NAME)
        if (!dir.exists() || !dir.isDirectory) return

        val protectedPaths = HashSet<String>(inFlightPaths)
        val allActiveUris = LinkedHashSet<String>(activeUris)
        allActiveUris.addAll(PrintJobForegroundService.activeSpoolUris())
        QueuePersistence.load(context).forEach { rec ->
            if (rec.sourceUri.isNotBlank()) allActiveUris.add(rec.sourceUri)
            if (rec.backUri.isNotBlank()) allActiveUris.add(rec.backUri)
        }
        for (raw in allActiveUris) {
            try {
                val uri = Uri.parse(raw)
                if (uri.scheme == ContentResolver.SCHEME_FILE) {
                    val p = uri.path ?: continue
                    protectedPaths.add(File(p).canonicalPath)
                }
            } catch (_: Exception) {
            }
        }

        dir.listFiles()?.forEach { file ->
            try {
                if (file.isFile) {
                    if (file.canonicalPath !in protectedPaths) {
                        file.delete()
                    }
                } else if (file.isDirectory) {
                    file.deleteRecursively()
                }
            } catch (_: Exception) {
            }
        }
    }

    fun pruneStaleSpoolFiles(context: Context, maxAgeMs: Long = 6 * 3600_000L) {
        try {
            val legacy = legacySpoolDir(context)
            if (legacy.exists()) {
                legacy.deleteRecursively()
            }
        } catch (_: Exception) {
        }
        val dir = File(context.noBackupFilesDir, SPOOL_DIR_NAME)
        if (!dir.exists() || !dir.isDirectory) return
        val protectedPaths = HashSet<String>(inFlightPaths)
        PrintJobForegroundService.activeSpoolUris().forEach { raw ->
            try {
                Uri.parse(raw).path?.let { protectedPaths.add(File(it).canonicalPath) }
            } catch (_: Exception) {
            }
        }
        QueuePersistence.load(context).forEach { rec ->
            listOf(rec.sourceUri, rec.backUri).filter { it.isNotBlank() }.forEach { raw ->
                try {
                    Uri.parse(raw).path?.let { protectedPaths.add(File(it).canonicalPath) }
                } catch (_: Exception) {
                }
            }
        }
        val cutoff = System.currentTimeMillis() - maxAgeMs
        dir.listFiles()?.forEach { file ->
            try {
                if (file.isFile && file.lastModified() < cutoff && file.canonicalPath !in protectedPaths) {
                    file.delete()
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun extractUris(source: PrintSource): List<Uri> = when (source) {
        is PrintSource.TestPage -> emptyList()
        is PrintSource.PdfUri -> listOf(source.uri)
        is PrintSource.ImageUri -> listOf(source.uri)
        is PrintSource.IdCardSheet -> listOfNotNull(source.frontUri, source.backUri)
    }

    private fun copyUriStrict(
        context: Context,
        dir: File,
        uri: Uri,
        prefix: String,
        ext: String,
        createdFiles: MutableList<File>,
    ): Uri {
        if (uri.scheme == ContentResolver.SCHEME_FILE) {
            val path = uri.path
            val existing = path?.let(::File)
            if (existing == null || !existing.exists() || !existing.isFile || existing.length() <= 0L) {
                throw SpoolException("ไม่สามารถอ่านหรือคัดลอกไฟล์เข้าคิวพิมพ์ได้ กรุณาเลือกไฟล์ใหม่อีกครั้ง")
            }
            return uri
        }
        if (uri.scheme != ContentResolver.SCHEME_CONTENT) {
            throw SpoolException("ไม่สามารถอ่านหรือคัดลอกไฟล์เข้าคิวพิมพ์ได้ กรุณาเลือกไฟล์ใหม่อีกครั้ง")
        }

        val outFile = File(dir, "$prefix${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}$ext")
        createdFiles.add(outFile)
        try {
            inFlightPaths.add(outFile.canonicalPath)
        } catch (_: Exception) {
        }

        val copiedBytes = try {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw SpoolException("ไม่สามารถอ่านหรือคัดลอกไฟล์เข้าคิวพิมพ์ได้ กรุณาเลือกไฟล์ใหม่อีกครั้ง")
            input.use { stream ->
                FileOutputStream(outFile).use { out ->
                    stream.copyTo(out, bufferSize = 32768)
                }
            }
        } catch (se: SpoolException) {
            throw se
        } catch (e: Exception) {
            throw SpoolException("ไม่สามารถอ่านหรือคัดลอกไฟล์เข้าคิวพิมพ์ได้ กรุณาเลือกไฟล์ใหม่อีกครั้ง", e)
        }

        if (copiedBytes <= 0L || !outFile.exists() || outFile.length() <= 0L) {
            throw SpoolException("ไม่สามารถอ่านหรือคัดลอกไฟล์เข้าคิวพิมพ์ได้ กรุณาเลือกไฟล์ใหม่อีกครั้ง")
        }
        return Uri.fromFile(outFile)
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
