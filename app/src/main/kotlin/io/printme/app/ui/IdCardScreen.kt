// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import io.printme.app.render.DocumentPrintPipeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun IdCardScreen(
    frontUri: Uri?,
    backUri: Uri?,
    onFrontUriChange: (Uri?) -> Unit,
    onBackUriChange: (Uri?) -> Unit,
    onOpenPreview: (frontUri: Uri, backUri: Uri?, scalePercent: Int, highContrastMono: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var scalePercent by remember { mutableIntStateOf(100) }
    var highContrastMono by remember { mutableStateOf(false) }
    var pendingFrontCameraUri by remember { mutableStateOf<Uri?>(null) }
    var pendingBackCameraUri by remember { mutableStateOf<Uri?>(null) }
    var cameraErrorText by remember { mutableStateOf<String?>(null) }

    val frontGalleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            cameraErrorText = null
            onFrontUriChange(uri)
        }
    }
    val backGalleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            cameraErrorText = null
            onBackUriChange(uri)
        }
    }
    val frontCameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) {
            pendingFrontCameraUri?.let {
                cameraErrorText = null
                onFrontUriChange(it)
            }
        }
        pendingFrontCameraUri = null
    }
    val backCameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        if (success) {
            pendingBackCameraUri?.let {
                cameraErrorText = null
                onBackUriChange(it)
            }
        }
        pendingBackCameraUri = null
    }

    val launchFrontCamera: () -> Unit = {
        try {
            val uri = PrintMeCameraFileProvider.createTempCaptureUri(context, "id_front")
            pendingFrontCameraUri = uri
            frontCameraLauncher.launch(uri)
        } catch (_: ActivityNotFoundException) {
            pendingFrontCameraUri = null
            cameraErrorText = "ไม่พบแอปกล้องบนเครื่องนี้ กรุณาใช้ปุ่ม 'เลือกรูป' แทน"
        } catch (e: Exception) {
            pendingFrontCameraUri = null
            cameraErrorText = "เปิดกล้องไม่สำเร็จ: ${e.message ?: "กรุณาใช้ปุ่ม 'เลือกรูป'"}"
        }
    }

    val launchBackCamera: () -> Unit = {
        try {
            val uri = PrintMeCameraFileProvider.createTempCaptureUri(context, "id_back")
            pendingBackCameraUri = uri
            backCameraLauncher.launch(uri)
        } catch (_: ActivityNotFoundException) {
            pendingBackCameraUri = null
            cameraErrorText = "ไม่พบแอปกล้องบนเครื่องนี้ กรุณาใช้ปุ่ม 'เลือกรูป' แทน"
        } catch (e: Exception) {
            pendingBackCameraUri = null
            cameraErrorText = "เปิดกล้องไม่สำเร็จ: ${e.message ?: "กรุณาใช้ปุ่ม 'เลือกรูป'"}"
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "กลับ")
                    }
                },
                title = {
                    Column {
                        Text("ถ่ายเอกสารบัตรประชาชน", fontWeight = FontWeight.Bold)
                        Text(
                            "จัดวางหน้า–หลังอัตโนมัติลง A4 พร้อมมุมตัด",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(16.dp),
                ) {
                    if (frontUri == null) {
                        FilledTonalButton(
                            onClick = {
                                frontGalleryPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 54.dp),
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("เลือกรูปด้านหน้าบัตรก่อน")
                        }
                    } else {
                        Button(
                            onClick = {
                                onOpenPreview(frontUri, backUri, scalePercent, highContrastMono)
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 54.dp),
                        ) {
                            Icon(Icons.Default.Badge, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("ดูตัวอย่างจัดหน้า A4")
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (cameraErrorText != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                        Text(
                            cameraErrorText.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { cameraErrorText = null }) {
                            Text("ปิด")
                        }
                    }
                }
            }

            // Front Image Card
            IdCardSlotCard(
                context = context,
                title = "ด้านหน้าบัตร (จำเป็น)",
                emptyHint = "ถ่ายรูปหรือเลือกรูปด้านหน้าบัตร",
                uri = frontUri,
                onTakePhoto = launchFrontCamera,
                onPickGallery = {
                    frontGalleryPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onClear = if (frontUri != null) ({ onFrontUriChange(null) }) else null,
            )

            // Back Image Card
            IdCardSlotCard(
                context = context,
                title = "ด้านหลังบัตร (ไม่บังคับ)",
                emptyHint = "เว้นว่างได้หากพิมพ์เฉพาะด้านหน้า",
                uri = backUri,
                onTakePhoto = launchBackCamera,
                onPickGallery = {
                    backGalleryPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onClear = if (backUri != null) ({ onBackUriChange(null) }) else null,
            )

            // Scale Selection
            Text("ขนาดบัตรบนกระดาษ", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = scalePercent == 100,
                    onClick = { scalePercent = 100 },
                    label = { Text("100% ขนาดจริง (85.6 × 54 มม.)") },
                )
                FilterChip(
                    selected = scalePercent == 120,
                    onClick = { scalePercent = 120 },
                    label = { Text("120% ขยายอ่านง่าย") },
                )
            }

            // High-Contrast Mono Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                ) {
                    Text(
                        "โหมดถ่ายเอกสารขาวดำคมชัด",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "ปรับภาพถ่ายให้คมชัดและลดพื้นหลังเทาเหมือนถ่ายเอกสาร",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = highContrastMono,
                    onCheckedChange = { highContrastMono = it },
                )
            }
        }
    }
}

@Composable
private fun IdCardSlotCard(
    context: Context,
    title: String,
    emptyHint: String,
    uri: Uri?,
    onTakePhoto: () -> Unit,
    onPickGallery: () -> Unit,
    onClear: (() -> Unit)?,
) {
    var displayName by remember(uri) { mutableStateOf("") }
    var thumb by remember(uri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(uri) {
        if (uri == null) {
            displayName = ""
            thumb = null
        } else {
            val loaded = withContext(Dispatchers.IO) {
                val name = DocumentPrintPipeline.queryDisplayName(context, uri, "card.jpg")
                val bmp = decodeCardThumbnail(context, uri, maxDim = 640)
                name to bmp
            }
            displayName = loaded.first
            thumb = loaded.second
        }
    }

    ElevatedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                if (onClear != null) {
                    IconButton(onClick = onClear) {
                        Icon(Icons.Default.Close, contentDescription = "ล้างรูปที่เลือก")
                    }
                }
            }

            if (uri != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(136.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFFE9EDF2))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = thumb
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = title,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(Icons.Default.Image, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(
                    displayName.ifBlank { uri.lastPathSegment ?: "รูปภาพที่เลือก" },
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text(
                    emptyHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(
                    onClick = onTakePhoto,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 46.dp),
                ) {
                    Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("ถ่ายรูป")
                }
                OutlinedButton(
                    onClick = onPickGallery,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 46.dp),
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("เลือกรูป")
                }
            }
        }
    }
}

private fun decodeCardThumbnail(context: Context, uri: Uri, maxDim: Int): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: return null

        var sample = 1
        while (bounds.outWidth / sample > maxDim * 2 || bounds.outHeight / sample > maxDim * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null

        val orientation = try {
            context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Exception) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            else -> return raw
        }
        val rotated = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        if (rotated !== raw) raw.recycle()
        rotated
    } catch (_: Exception) {
        null
    }
}
