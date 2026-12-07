// SPDX-License-Identifier: GPL-3.0-or-later
package io.printme.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.printme.app.render.IdCardImageProcessor
import io.printme.app.render.IdCardPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun IdCardScreen(
    front: IdCardPhoto?,
    back: IdCardPhoto?,
    onFrontChange: (IdCardPhoto?) -> Unit,
    onBackChange: (IdCardPhoto?) -> Unit,
    onOpenPreview: (scalePercent: Int, highContrastMono: Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var scalePercent by rememberSaveable { mutableIntStateOf(100) }
    var highContrastMono by rememberSaveable { mutableStateOf(false) }
    var pendingCameraUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var pendingCameraIsFront by rememberSaveable { mutableStateOf(true) }
    var scanUri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var scanIsFront by rememberSaveable { mutableStateOf(true) }
    var scanIsNewCapture by rememberSaveable { mutableStateOf(false) }
    var cameraErrorText by rememberSaveable { mutableStateOf<String?>(null) }

    fun editPhoto(uri: Uri, isFront: Boolean, isNewCapture: Boolean = false) {
        cameraErrorText = null
        scanIsFront = isFront
        scanIsNewCapture = isNewCapture
        scanUri = uri
    }

    fun discardCapture(uri: Uri) {
        scope.launch(Dispatchers.IO) { PrintMeCameraFileProvider.deleteTempCapture(context, uri) }
    }

    val frontGalleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) editPhoto(uri, isFront = true)
    }
    val backGalleryPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) editPhoto(uri, isFront = false)
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        pendingCameraUri?.let { uri ->
            if (success) {
                editPhoto(uri, isFront = pendingCameraIsFront, isNewCapture = true)
            } else {
                discardCapture(uri)
            }
        }
        pendingCameraUri = null
    }

    fun launchCamera(isFront: Boolean) {
        if (pendingCameraUri != null) return
        try {
            val uri = PrintMeCameraFileProvider.createTempCaptureUri(context, "id_card")
            pendingCameraUri = uri
            pendingCameraIsFront = isFront
            cameraLauncher.launch(uri)
        } catch (_: ActivityNotFoundException) {
            pendingCameraUri?.let(::discardCapture)
            pendingCameraUri = null
            cameraErrorText = "ไม่พบแอปกล้องบนเครื่องนี้ กรุณาใช้ปุ่ม 'เลือกรูป' แทน"
        } catch (_: Exception) {
            pendingCameraUri?.let(::discardCapture)
            pendingCameraUri = null
            cameraErrorText = "เปิดกล้องไม่ได้ ลองถ่ายรูปอีกครั้งหรือใช้ปุ่มเลือกรูป"
        }
    }

    scanUri?.let { uri ->
        val previous = if (scanIsFront) front else back
        key(uri, scanIsFront) {
            IdCardScanDialog(
                originalUri = uri,
                title = if (scanIsFront) "ปรับภาพด้านหน้าบัตร" else "ปรับภาพด้านหลังบัตร",
                previousPhoto = previous?.takeIf { it.originalUri == uri },
                onConfirm = { photo ->
                    if (scanIsFront) onFrontChange(photo) else onBackChange(photo)
                    scanUri = null
                },
                onCancel = {
                    if (scanIsNewCapture) discardCapture(uri)
                    scanUri = null
                },
            )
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
                title = { Text("ถ่ายเอกสารบัตร", maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        },
        bottomBar = {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Button(
                        onClick = { onOpenPreview(scalePercent, highContrastMono) },
                        enabled = front != null,
                        modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth().heightIn(min = 52.dp),
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (front == null) "เพิ่มรูปด้านหน้าเพื่อดูตัวอย่าง" else "ดูตัวอย่างบนกระดาษ A4")
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState()),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier.widthIn(max = 672.dp).fillMaxWidth().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Default.Badge, contentDescription = null, modifier = Modifier.size(28.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                "จัดบัตรประชาชนลง A4",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.semantics { heading() },
                            )
                            Text(
                                "ปรับขอบและลดเงาของบัตรแต่ละด้านก่อนจัดลงกระดาษแผ่นเดียว",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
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

                IdCardSlotCard(
                    context = context,
                    title = "ด้านหน้าบัตร",
                    emptyHint = "จำเป็นสำหรับจัดหน้ากระดาษ",
                    photo = front,
                    onTakePhoto = { launchCamera(isFront = true) },
                    onPickGallery = {
                        frontGalleryPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onEdit = { front?.let { editPhoto(it.originalUri, isFront = true) } },
                    onClear = { onFrontChange(null) },
                )

                IdCardSlotCard(
                    context = context,
                    title = "ด้านหลังบัตร",
                    emptyHint = "เว้นว่างได้หากพิมพ์เฉพาะด้านหน้า",
                    photo = back,
                    onTakePhoto = { launchCamera(isFront = false) },
                    onPickGallery = {
                        backGalleryPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                        )
                    },
                    onEdit = { back?.let { editPhoto(it.originalUri, isFront = false) } },
                    onClear = { onBackChange(null) },
                )

                OutlinedCard(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "ขนาดบัตรบนกระดาษ",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.semantics { heading() },
                        )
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

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.small)
                                .toggleable(
                                    value = highContrastMono,
                                    role = Role.Switch,
                                    onValueChange = { highContrastMono = it },
                                )
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp),
                            ) {
                                Text(
                                    "เพิ่มความคมชัดแบบขาวดำ",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "ลดพื้นหลังเทาและเน้นข้อความบนบัตร",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = highContrastMono,
                                onCheckedChange = null,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IdCardSlotCard(
    context: Context,
    title: String,
    emptyHint: String,
    photo: IdCardPhoto?,
    onTakePhoto: () -> Unit,
    onPickGallery: () -> Unit,
    onEdit: () -> Unit,
    onClear: () -> Unit,
) {
    val uri = photo?.printUri
    var thumb by remember(uri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(uri) {
        if (uri != null) {
            thumb = withContext(Dispatchers.IO) {
                runCatching { IdCardImageProcessor.decode(context, uri, maxDimension = 640) }.getOrNull()
            }
        }
    }

    OutlinedCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = if (uri == null) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Icon(
                        if (uri == null) Icons.Default.Badge else Icons.Default.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.padding(10.dp).size(20.dp),
                    )
                }
                Column(
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.semantics { heading() })
                    Text(
                        when {
                            photo == null -> emptyHint
                            photo.corners != null -> "ปรับขอบแล้ว"
                            else -> "ใช้รูปต้นฉบับ"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (photo != null) {
                    IconButton(onClick = onClear) {
                        Icon(Icons.Default.Close, contentDescription = "นำรูป$title ออก")
                    }
                }
            }

            if (uri != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(136.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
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
                TextButton(onClick = onEdit) {
                    Icon(Icons.Default.Crop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("ปรับขอบและแสง")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(
                    onClick = onTakePhoto,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.PhotoCamera, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("ถ่ายรูป")
                }
                OutlinedButton(
                    onClick = onPickGallery,
                    contentPadding = PaddingValues(horizontal = 8.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("เลือกรูป")
                }
            }
        }
    }
}
