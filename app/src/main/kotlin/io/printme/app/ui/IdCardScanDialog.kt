// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import io.printme.app.render.CardPoint
import io.printme.app.render.IdCardImageProcessor
import io.printme.app.render.IdCardPhoto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun IdCardScanDialog(
    originalUri: Uri,
    title: String,
    previousPhoto: IdCardPhoto?,
    onConfirm: (IdCardPhoto) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var scan by remember { mutableStateOf<CardScan?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saveError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(originalUri) {
        try {
            val image = withContext(Dispatchers.IO) { IdCardImageProcessor.decode(context, originalUri) }
            val corners = withContext(Dispatchers.Default) { IdCardImageProcessor.detectCorners(image) }
            scan = CardScan(image, corners)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            loadFailed = true
        }
    }

    val source = scan
    if (source == null) {
        AlertDialog(
            onDismissRequest = onCancel,
            title = { Text(if (loadFailed) "เปิดรูปไม่ได้" else "กำลังตรวจหาขอบบัตร") },
            text = {
                if (loadFailed) {
                    Text("ลองถ่ายใหม่หรือเลือกรูปอื่น")
                } else {
                    LinearProgressIndicator()
                }
            },
            confirmButton = { TextButton(onClick = onCancel) { Text(if (loadFailed) "ปิด" else "ยกเลิก") } },
        )
        return
    }

    IdCardCropEditor(
        title = title,
        bitmap = source.bitmap,
        detectedCorners = source.corners,
        initialCorners = previousPhoto?.corners,
        initialReduceShadow = previousPhoto?.reduceShadow ?: true,
        processing = saving,
        errorMessage = saveError,
        onUseOriginal = { onConfirm(IdCardPhoto(originalUri)) },
        onCancel = onCancel,
        onApply = { corners, reduceShadow ->
            if (!saving) {
                saving = true
                saveError = null
                scope.launch {
                    var output: Uri? = null
                    var accepted = false
                    try {
                        val result = withContext(Dispatchers.Default) {
                            IdCardImageProcessor.render(source.bitmap, corners, reduceShadow)
                        }
                        val saved = withContext(Dispatchers.IO) {
                            val uri = PrintMeCameraFileProvider.createTempCaptureUri(context, "id_scan")
                            output = uri
                            context.contentResolver.openOutputStream(uri)?.use { stream ->
                                check(result.compress(Bitmap.CompressFormat.JPEG, 97, stream))
                            } ?: error("Cannot open scan output")
                            uri
                        }
                        onConfirm(IdCardPhoto(originalUri, saved, corners, reduceShadow))
                        accepted = true
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        saveError = "บันทึกภาพที่ปรับแล้วไม่ได้ ลองอีกครั้งหรือเลือกใช้ภาพเดิม"
                    } finally {
                        output?.takeUnless { accepted }?.let { uri ->
                            withContext(NonCancellable + Dispatchers.IO) {
                                PrintMeCameraFileProvider.deleteTempCapture(context, uri)
                            }
                        }
                        saving = false
                    }
                }
            }
        },
    )
}

private data class CardScan(val bitmap: Bitmap, val corners: List<CardPoint>?)
